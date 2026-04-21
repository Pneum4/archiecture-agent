# 계획서: GET /api/v1/test Hello 컨트롤러 구현

- 작성일: 2026-04-20
- 작성자: code-plan-architect
- 상태: DRAFT

---

## 1. 요구사항 분석 (Requirements Analysis)

### 핵심 목표 및 기능 요약
- HTTP GET 요청 `GET /api/v1/test`에 대해 문자열 `"Hello!"`를 응답하는 Spring Boot REST 컨트롤러를 구현한다.

### 입력값과 출력값 정의
| 항목 | 내용 |
|------|------|
| HTTP 메서드 | GET |
| 요청 경로 | /api/v1/test |
| 요청 파라미터/바디 | 없음 |
| 응답 바디 | `Hello!` (평문 문자열) |
| 응답 Content-Type | `text/plain;charset=UTF-8` |
| 정상 응답 상태코드 | 200 OK |

### 제약 조건 및 가정 사항
- 프로젝트: Spring Boot 4.0.5, Java 17, Gradle
- 루트 패키지: `com.example.graphrag`
- 기존 컨트롤러 디렉토리 없음 → 신규 `controller` 패키지 생성
- Lombok 사용 가능 (`compileOnly 'org.projectlombok:lombok'`)
- 별도 인증/인가 설정 없음 (public 엔드포인트)
- 응답 형식은 JSON 래퍼 없이 순수 문자열

### 예상되는 엣지 케이스
- POST/PUT/DELETE 등 잘못된 HTTP 메서드 요청 → Spring MVC가 자동으로 405 Method Not Allowed 반환
- 경로 오탈자(/api/v1/test 외 변형) → 404 Not Found (별도 처리 불필요)
- 동시 다중 요청 → Stateless 응답이므로 동시성 이슈 없음

---

## 2. 설계 개요 (Design Overview)

### 전체적인 접근 방식
Spring MVC의 표준 `@RestController` + `@GetMapping` 어노테이션 방식을 사용한다.
응답 타입을 `ResponseEntity<String>`으로 선언하여 HTTP 상태코드와 Content-Type을 명시적으로 제어한다.

### 아키텍처 선택 이유
- `@RestController`: `@Controller` + `@ResponseBody` 조합으로, 메서드 반환값이 직접 응답 바디로 직렬화됨
- `ResponseEntity<String>`: 추후 상태코드나 헤더 변경이 필요할 때 확장이 용이
- 별도 서비스 레이어 없음: 로직이 단순 문자열 반환이므로 컨트롤러 단에서 완결

### 사용할 주요 패턴
- Spring MVC Controller 패턴
- URL 버저닝: `/api/v1/` prefix (향후 v2 확장 고려)

### 외부 라이브러리/의존성
- 추가 의존성 없음 (`spring-boot-starter-webmvc` 이미 포함)

---

## 3. 컴포넌트/모듈 구조 (Component/Module Structure)

### 신규 생성 파일
```
src/
└── main/
    └── java/
        └── com/example/graphrag/
            └── controller/                         (신규 패키지)
                └── TestController.java             (신규 파일)
```

### TestController 역할과 책임
- `GET /api/v1/test` 요청을 수신한다.
- 문자열 `"Hello!"`를 HTTP 200 OK 응답으로 반환한다.
- 다른 컴포넌트(Service, Repository)에 의존하지 않는다.

### 인터페이스 및 데이터 흐름
```
HTTP Client
   │  GET /api/v1/test
   ▼
DispatcherServlet (Spring MVC)
   │
   ▼
TestController.hello()
   │  return ResponseEntity.ok("Hello!")
   ▼
HTTP Response: 200 OK, body="Hello!"
```

---

## 4. 단계별 구현 계획 (Step-by-Step Implementation Plan)

### Step 1. `controller` 패키지 디렉토리 생성
- 경로: `src/main/java/com/example/graphrag/controller/`
- 목적: 계층형 패키지 구조 확립 (controller / service / repository 분리)
- 산출물: 빈 디렉토리

### Step 2. `TestController.java` 파일 생성
- 경로: `src/main/java/com/example/graphrag/controller/TestController.java`
- 패키지 선언: `package com.example.graphrag.controller;`
- 클래스 어노테이션: `@RestController`, `@RequestMapping("/api/v1")`
- 메서드 구성:
  ```
  @GetMapping("/test")
  public ResponseEntity<String> hello() {
      return ResponseEntity.ok("Hello!");
  }
  ```
- 산출물: 컴파일 가능한 컨트롤러 소스 파일

### Step 3. 단위 테스트 작성 (선택적, 권장)
- 경로: `src/test/java/com/example/graphrag/controller/TestControllerTest.java`
- 테스트 방식: `@WebMvcTest(TestController.class)` + `MockMvc`
- 검증 항목:
  - 상태코드 200
  - 응답 바디 = `"Hello!"`
  - 허용되지 않는 메서드(POST) 요청 시 405
- 산출물: 통과하는 단위 테스트

### Step 4. 애플리케이션 기동 및 수동 검증
- `./gradlew bootRun` 으로 애플리케이션 실행
- `curl http://localhost:8080/api/v1/test` 또는 브라우저로 접근
- 응답 `Hello!` 확인
- 산출물: 동작 확인 완료

---

## 5. 리스크 및 고려사항 (Risks & Considerations)

### 잠재적 기술적 도전 과제
- **Neo4j 연결 실패로 인한 기동 불가**: `spring-boot-starter-data-neo4j`가 포함되어 있어, Neo4j 연결 설정(`application.properties`)이 없으면 기동 시 ConnectionRefused 오류가 발생할 수 있다.
  - 대응: `application.properties`에 `spring.neo4j.uri`, `spring.neo4j.authentication.username/password` 설정이 있는지 확인. 없으면 개발 환경에서는 `@SpringBootApplication(exclude = {Neo4jAutoConfiguration.class})`를 임시 적용하거나 로컬 Neo4j 인스턴스를 기동한다.
- **포트 충돌**: 기본 포트 8080이 사용 중일 경우 `application.properties`에 `server.port=<other>` 설정 필요

### 성능/보안 고려사항
- 응답이 완전히 정적이므로 성능 이슈 없음
- 엔드포인트가 민감 정보를 노출하지 않으므로 인증 불필요
- 추후 프로덕션 배포 시에는 `/actuator` 노출 범위와 함께 API 경로 보호 정책 수립 권장

### 대안 접근법
- `@RequestMapping(value="/api/v1/test", method=RequestMethod.GET)`: `@GetMapping`의 장황한 대안, 불필요
- 응답 타입을 단순 `String`으로 반환: 동작은 동일하나 상태코드 제어가 불투명해지므로 비권장

---

## 6. 완료 기준 (Definition of Done)

### 구현 완료 기준
- [ ] `TestController.java` 파일이 올바른 패키지 경로에 존재한다.
- [ ] `GET /api/v1/test` 호출 시 HTTP 200, 바디 `Hello!`를 반환한다.
- [ ] `POST /api/v1/test` 호출 시 HTTP 405를 반환한다.
- [ ] 기존 `GraphragApplication.java`의 변경 없이 컴포넌트 스캔으로 자동 등록된다.

### 테스트 전략
| 테스트 유형 | 도구 | 검증 항목 |
|------------|------|-----------|
| 단위 테스트 | `@WebMvcTest` + MockMvc | 상태코드, 응답 바디, 잘못된 메서드 |
| 통합 테스트 (선택) | `@SpringBootTest` + TestRestTemplate | 실제 서버 기동 후 엔드포인트 응답 |
| 수동 검증 | curl / 브라우저 | 로컬 기동 후 실제 응답 확인 |

### 예상 결과물 목록
1. `src/main/java/com/example/graphrag/controller/TestController.java`
2. `src/test/java/com/example/graphrag/controller/TestControllerTest.java` (권장)
