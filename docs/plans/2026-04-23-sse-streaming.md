# 구현 계획: POST /api/v1/query SSE 스트리밍 전환 (Flux 방식)

- 작성일: 2026-04-23
- 작성자: code-plan-architect (Flux 방식으로 수정)
- 상태: REVISED

---

## 1. 요구사항 분석

### 핵심 목표

`POST /api/v1/query` 엔드포인트를 **Spring WebFlux `Flux<ServerSentEvent<String>>`** 기반 SSE로 전환하여, LLM이 생성하는 토큰을 실시간으로 클라이언트에 전송한다.

### 입력 / 출력

| 항목 | 현재 | 변경 후 |
|---|---|---|
| 요청 | `POST /api/v1/query` + JSON body (`question`, `archId`) | 동일 |
| 응답 Content-Type | `application/json` | `text/event-stream` |
| 응답 형식 | `QueryResponse` (단일 JSON) | `Flux<ServerSentEvent<String>>` |

### SSE 이벤트 스펙

```
// 토큰 이벤트 (LLM 생성 중, N회)
data: {"type":"token","content":"안녕"}

// 완료 이벤트 (LLM 생성 종료 후, 1회)
data: {"type":"done","intent":"NODE_DESCRIBE","sources":[...],"truncated":false}

// 에러 이벤트 (예외 발생 시, 1회)
data: {"type":"error","message":"서버 오류가 발생했습니다"}
```

### 제약 조건

- Spring Boot 3.5.x (spring-boot-starter-web 유지, spring-boot-starter-webflux 추가)
- Java 21
- LangChain4j 1.13.0
- `/api/v1/query/test` 엔드포인트는 변경하지 않음 (동기 방식 유지)
- 기존 `QueryResponse` DTO, `GraphRagAssistant`, `QueryService.answer()` 유지

---

## 2. 설계 개요

### 전체 접근 방식

```
Client
  → POST /api/v1/query
  ← HTTP 200 text/event-stream
      ← data: {"type":"token","content":"..."}  (반복)
      ← data: {"type":"done","intent":"...","sources":[...],"truncated":false}
```

1. `QueryController`에서 `Flux<ServerSentEvent<String>>` 반환 → Spring MVC가 SSE로 처리
2. `QueryService.answerFlux()`에서 동기 컨텍스트 빌드 후 `Flux.create()` 반환
3. `Flux.subscribeOn(Schedulers.boundedElastic())`으로 블로킹 `TokenStream.start()` 격리
4. 클라이언트 취소(cancel) 시 `sink.isCancelled()` 체크로 불필요한 emit 방지

### Flux.create() 기반 설계

```
Flux.create(sink -> {
    streamingAssistant.askStream(context, question)
        .onNext(token -> sink.next(tokenEvent(token)))
        .onComplete(response -> { sink.next(doneEvent(...)); sink.complete(); })
        .onError(sink::error)
        .start();  // 블로킹 — boundedElastic 스레드에서 실행
}).subscribeOn(Schedulers.boundedElastic())
```

### 아키텍처 선택 이유

- **`Flux` 선택**: `AsyncConfig`, `StreamRunner` 등 추가 컴포넌트 없이 리액티브 파이프라인으로 비동기 처리. Spring MVC + WebFlux 공존 가능(Servlet 모드 유지).
- **`subscribeOn(Schedulers.boundedElastic())`**: `TokenStream.start()`는 블로킹 호출이므로 Reactor I/O 스레드가 아닌 boundedElastic 스레드에서 실행. LLM 대기(최대 300초) 동안 Reactor 스레드 블로킹 방지.
- **`spring-boot-starter-webflux` 추가**: `reactor-core`, `ServerSentEvent`, `Schedulers` 등 필요 타입 제공. Spring Boot는 두 스타터가 공존 시 Servlet 모드로 실행됨.

---

## 3. 컴포넌트/모듈 구조

### 변경/신규 파일 목록

| 파일 | 변경 유형 | 역할 |
|---|---|---|
| `build.gradle` | 수정 | `spring-boot-starter-webflux` 추가 |
| `LangChain4jConfig.java` | 수정 | `StreamingChatModel` 빈 추가 |
| `StreamingGraphRagAssistant.java` | 신규 | `TokenStream` 반환 인터페이스 |
| `AssistantConfig.java` | 수정 | `StreamingGraphRagAssistant` 빈 등록 |
| `QueryService.java` | 수정 | `answerFlux()` 메서드 추가 |
| `QueryController.java` | 수정 | `/query` POST → `Flux<ServerSentEvent<String>>` 반환 |
| `static/query-test.html` | 신규 | SSE 테스트용 정적 HTML (버퍼링 SSE 파서 포함) |

### 데이터 흐름

```
Client ──POST──► QueryController.query()
                    │ (동기)
                    ▼
                 QueryService.answerFlux()
                    ├─ resolveArchId()         [동기, 예외 → GlobalExceptionHandler]
                    ├─ classifier.classify()   [동기]
                    ├─ buildContext()          [동기, Neo4j/PgVector]
                    └─ Flux.create(sink -> {
                           subscribeOn(boundedElastic)
                           TokenStream.start() [블로킹]
                             onNext → sink.next(tokenSSE) ────►Client
                             onComplete → sink.next(doneSSE) → sink.complete() ──►Client
                             onError → sink.error() → errorSSE ──►Client
                       })
```

---

## 4. 단계별 구현 계획

### Step 1: `build.gradle` 수정

```groovy
implementation 'org.springframework.boot:spring-boot-starter-webflux'
```

**주의**: `spring-boot-starter-web`과 공존 시 Spring Boot가 자동으로 Servlet 모드 유지.

---

### Step 2: `LangChain4jConfig.java` 수정

```java
@Bean
StreamingChatModel streamingChatModel(/* 기존 @Value 파라미터와 동일 */) {
    return OpenAiStreamingChatModel.builder()
        .baseUrl(baseUrl).apiKey(apiKey).modelName(modelName)
        .temperature(temperature).maxCompletionTokens(maxTokens)
        .timeout(Duration.ofSeconds(timeoutSeconds))
        .build();
}
```

---

### Step 3: `StreamingGraphRagAssistant.java` 신규 생성

```java
public interface StreamingGraphRagAssistant {
    @SystemMessage(fromResource = "prompts/graphrag-system.txt")
    TokenStream askStream(@V("context") String context, @UserMessage String question);
}
```

---

### Step 4: `AssistantConfig.java` 수정

```java
@Bean
StreamingGraphRagAssistant streamingGraphRagAssistant(StreamingChatModel streamingChatModel) {
    return AiServices.builder(StreamingGraphRagAssistant.class)
        .streamingChatModel(streamingChatModel)
        .build();
}
```

---

### Step 5: `QueryService.java` 수정 — `answerFlux()` 추가

**필드 추가**: `StreamingGraphRagAssistant streamingAssistant`, `ObjectMapper objectMapper`

**메서드 구조**:
```java
public Flux<ServerSentEvent<String>> answerFlux(String question, String archId) {
    // (A) 동기 단계 — 예외 발생 시 Flux 생성 전에 throw → GlobalExceptionHandler 처리
    String resolvedArchId = resolveArchId(archId);
    QueryIntent intent = classifier.classify(question);
    ContextResult ctx = buildContext(intent, resolvedArchId, question);
    int tokenBudget = isLargeIntent(intent) ? maxTokensLarge : maxTokens;
    String wrappedContext = wrapAndTruncate(ctx.rawContext(), tokenBudget);
    boolean truncated = wrappedContext.endsWith("[TRUNCATED]");

    // (B) Flux 생성 — 블로킹 start()를 boundedElastic에서 실행
    return Flux.<ServerSentEvent<String>>create(sink -> {
        streamingAssistant.askStream(wrappedContext, question)
            .onNext(token -> {
                if (!sink.isCancelled()) {
                    sink.next(toTokenEvent(token));
                }
            })
            .onComplete(response -> {
                if (!sink.isCancelled()) {
                    sink.next(toDoneEvent(intent, ctx.sources(), truncated));
                    sink.complete();
                }
            })
            .onError(throwable -> {
                log.error("스트리밍 오류", throwable);
                if (!sink.isCancelled()) {
                    sink.next(toErrorEvent());  // 일반화된 메시지 (내부 정보 노출 방지)
                    sink.complete();
                }
            })
            .start();
    }).subscribeOn(Schedulers.boundedElastic());
}

// Jackson으로 직렬화 — 특수문자 안전하게 이스케이프
private ServerSentEvent<String> toTokenEvent(String token) { ... }
private ServerSentEvent<String> toDoneEvent(...) { ... }
private ServerSentEvent<String> toErrorEvent() { ... }
```

---

### Step 6: `QueryController.java` 수정

```java
@PostMapping(value = "/query", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public Flux<ServerSentEvent<String>> query(@Valid @RequestBody QueryRequest request) {
    return queryService.answerFlux(request.getQuestion(), request.getArchId());
}
```

---

### Step 7: `static/query-test.html` 신규 생성

**TCP 청크 분할 버퍼링 포함**:
```javascript
let buffer = '';
while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const lines = buffer.split('\n');
    buffer = lines.pop();  // 불완전한 마지막 줄 보존
    for (const line of lines) {
        if (!line.startsWith('data:')) continue;
        const data = line.slice(5).trim();
        if (!data) continue;
        try {
            const event = JSON.parse(data);
            if (event.type === 'token') appendToken(event.content);
            else if (event.type === 'done') showDone(event);
            else if (event.type === 'error') showError(event.message);
        } catch (e) { /* 파싱 실패 시 무시 */ }
    }
}
```

---

## 5. 리스크 및 고려사항

### 5-1. GMS 프록시 스트리밍 지원 여부
`gms.ssafy.io` 프록시가 `stream: true` 옵션을 지원하지 않으면 토큰이 한 번에 전달되어 UX 효과 없음 (기능 정상). 별도 확인 필요.

### 5-2. spring-boot-starter-webflux 공존 확인
`spring-boot-starter-web` + `spring-boot-starter-webflux` 공존 시 `spring.main.web-application-type=SERVLET` 설정이 자동 적용됨. 충돌 없음.

### 5-3. 에러 메시지 일반화
`onError` 콜백에서 `throwable.getMessage()` 직접 노출 금지. 서버 로그에만 기록하고 클라이언트에는 일반화된 메시지 전송.

### 5-4. `sink.isCancelled()` 체크
클라이언트 조기 disconnect 시 `sink.isCancelled() == true`. 체크 없이 `sink.next()` 호출 시 예외 발생 가능.

---

## 6. 완료 기준

- [ ] `POST /api/v1/query`가 `Content-Type: text/event-stream`으로 응답
- [ ] 토큰이 `{"type":"token","content":"..."}` 형식으로 실시간 전송
- [ ] 완료 후 `{"type":"done",...}` 이벤트 전송
- [ ] `POST /api/v1/query/test`는 기존 `QueryResponse` JSON 유지
- [ ] `GET /query-test.html` 접근 시 테스트 페이지 렌더링
- [ ] TCP 청크 분할 시에도 SSE 이벤트 파싱 정상 동작

### 예상 산출물

| 파일 | 유형 |
|---|---|
| `build.gradle` | 수정 |
| `src/main/java/.../ai/StreamingGraphRagAssistant.java` | 신규 |
| `src/main/java/.../ai/config/LangChain4jConfig.java` | 수정 |
| `src/main/java/.../ai/config/AssistantConfig.java` | 수정 |
| `src/main/java/.../service/QueryService.java` | 수정 |
| `src/main/java/.../controller/QueryController.java` | 수정 |
| `src/main/resources/static/query-test.html` | 신규 |
