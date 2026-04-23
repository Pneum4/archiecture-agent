# 🚀 Streaming RAG 구현 변경 사항 정리

코드가 정확하게 반영되었습니다. 주요 변경 사항 및 설계 포인트는 다음과 같습니다.

## 📂 파일별 변경 내역

| 파일 경로 | 주요 변경 내용 |
| :--- | :--- |
| `build.gradle` | `spring-boot-starter-webflux` 의존성 추가 (SSE 및 Flux 지원) |
| `ai/config/LangChain4jConfig.java` | 스트리밍 지원을 위한 `OpenAiStreamingChatModel` 빈 추가 |
| `ai/StreamingGraphRagAssistant.java` | `TokenStream askStream()` 신규 인터페이스 정의 |
| `ai/config/AssistantConfig.java` | `StreamingGraphRagAssistant` 빈 등록 및 설정 |
| `service/QueryService.java` | `answerFlux()` 메서드 및 SSE 변환 헬퍼 메서드 추가 |
| `controller/QueryController.java` | `/query` 엔드포인트를 `Flux<ServerSentEvent<String>>` 반환형으로 변경 |
| `static/query-test.html` | TCP 청크 버퍼링 처리가 포함된 **SSE 전용 테스트 페이지** 신규 생성 |

-----

## 💡 핵심 설계 포인트

### 1\. 리액티브 스레드 격리

* **`Flux.create()` + `subscribeOn(Schedulers.boundedElastic())`**
* LangChain4j의 블로킹 방식인 `TokenStream.start()` 호출을 `boundedElastic` 스레드 풀에서 실행하여 메인 루프의 차단을 방지했습니다.

### 2\. 자원 최적화 및 안정성

* **`sink.isCancelled()` 체크:** 클라이언트가 응답 도중 연결을 끊을 경우, 불필요한 데이터 발행(emit)을 즉시 중단합니다.
* **에러 핸들링:** `onError` 발생 시 시스템 내부 예외 메시지를 노출하지 않고, 일반화된 에러 메시지만 클라이언트에 전송하여 보안을 강화했습니다.

### 3\. 클라이언트 측 안정적 수신

* **TCP 청크 버퍼링 처리:** `buffer = lines.pop()` 패턴을 적용했습니다.
* 네트워크 상황에 따라 SSE 라인이 중간에 잘려 들어오더라도, 다음 청크가 올 때까지 데이터를 보존하여 데이터 유실 없이 완전한 메시지를 복원합니다.

-----

## 🛠 테스트 방법

서버 기동 후 브라우저에서 아래 주소로 접속하면 즉시 스트리밍 응답을 테스트할 수 있습니다.

> 🔗 **테스트 URL:** [http://localhost:8080/query-test.html](https://www.google.com/search?q=http://localhost:8080/query-test.html)

* `POST /query`: 스트리밍 방식 (SSE)
* `POST /query/test`: 기존 JSON 응답 방식 유지 (하위 호환성 확보)