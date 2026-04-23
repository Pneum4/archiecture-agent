> 최종 갱신: 2026-04-23 | 관리: spec-updater 에이전트 자동 갱신

# API 명세

Base URL: `http://localhost:8080`  
Content-Type: `application/json`

---

## 엔드포인트 목록

### POST /api/v1/ingest

- **Controller**: `IngestionController#ingest`
- **HTTP 상태**: 202 Accepted / 400 Bad Request / 500 Internal Server Error
- **설명**: 다이어그램 그래프(Architecture + Group + Node + Edge)를 Neo4j에 적재하고 임베딩을 생성한다. 동일 archId 재요청 시 기존 데이터를 전체 교체(purge & re-ingest)한다.
- **의존성**: `IngestionService`, `ResourceLoader`, `ObjectMapper`
- **Request Body**:
  | 필드 | 타입 | 필수 | 설명 |
  |------|------|------|------|
  | `username` | String | Y | GitHub 사용자명 |
  | `repo` | String | Y | 저장소명 |
  | `attempt` | String | N | 분석 시도 식별자 |
  | `graph` | GraphPayload | Y | 그래프 데이터 |
  | `graph.rawText` | String | N | 원본 다이어그램 텍스트 |
  | `graph.groups[]` | List | N | 그룹 목록 |
  | `graph.nodes[]` | List | N | 노드 목록 |
  | `graph.edges[]` | List | N | 엣지 목록 |
- **Response**:
  ```json
  {
    "archId": "username__repo",
    "groupCount": 3,
    "nodeCount": 12,
    "edgeCount": 15
  }
  ```

---

### POST /api/v1/ingest/test

- **Controller**: `IngestionController#ingest` (no-arg)
- **HTTP 상태**: 202 Accepted / 500 Internal Server Error
- **설명**: `test-data/test_diagram.json` 파일을 읽어 적재하는 개발/테스트 전용 엔드포인트. Request Body 없음.
- **Response**: `POST /api/v1/ingest`와 동일 형식

---

### POST /api/v1/query

- **Controller**: `QueryController#query`
- **HTTP 상태**: 200 OK / 400 Bad Request
- **설명**: 자연어 질의를 받아 GraphRAG 파이프라인(의도 분류 → 컨텍스트 검색 → LLM 추론)으로 답변을 반환한다.
- **Request Body**:
  | 필드 | 타입 | 필수 | 설명 |
  |------|------|------|------|
  | `question` | String | Y | 자연어 질의 |
  | `archId` | String | N | 대상 아키텍처 ID. 생략 시 단일 적재 아키텍처 자동 채택 |
- **Response**:
  ```json
  {
    "answer": "LLM이 생성한 답변",
    "intent": "NODE_DESCRIBE",
    "sources": [
      { "type": "node", "id": "nodeId", "label": "노드명", "snippet": "설명 요약" }
    ],
    "truncated": false,
    "resolvedArchId": null
  }
  ```
  - `intent`: `HUB_NODES` | `FLOW_TRACE` | `GROUP_COUNT` | `GROUP_ROLE` | `EDGE_BEHAVIOR_EXPLAIN` | `EDGE_BEHAVIOR_NODES` | `IMPLEMENTATION_TOPIC` | `STRUCTURE_TOPIC` | `NODE_PAIR_RELATION` | `NODE_DESCRIBE` | `FALLBACK`
  - `truncated`: 컨텍스트가 토큰 제한으로 잘렸을 때 `true`
  - `resolvedArchId`: archId 생략 시 자동 채택된 ID (정보 제공용)

---

### GET /api/v1/diagrams

- **Controller**: `DiagramController#list`
- **HTTP 상태**: 200 OK
- **설명**: 적재된 아키텍처 목록을 페이징 조회한다.
- **Query Params**:
  | 파라미터 | 타입 | 기본값 | 설명 |
  |---------|------|--------|------|
  | `page` | int | 0 | 페이지 번호 (0-based) |
  | `size` | int | 20 | 페이지 크기 (최대 100) |
- **Response**: `PagedResponse<DiagramSummary>`
  ```json
  {
    "content": [
      { "id": "username__repo", "username": "...", "repo": "...", "lastAttempt": "...", "ingestedAt": 1745000000000 }
    ],
    "page": 0,
    "size": 20,
    "totalElements": 5,
    "totalPages": 1
  }
  ```

---

### GET /api/v1/diagrams/{archId}

- **Controller**: `DiagramController#detail`
- **HTTP 상태**: 200 OK / 404 Not Found
- **설명**: 특정 아키텍처의 상세 정보(그룹/노드/엣지 수 포함)를 반환한다.
- **Path Variable**: `archId` — `username__repo` 형식
- **Response**: `DiagramDetail` (Architecture 전체 필드 + groupCount, nodeCount, edgeCount)

---

### DELETE /api/v1/diagrams/{archId}

- **Controller**: `DiagramController#delete`
- **HTTP 상태**: 204 No Content / 404 Not Found
- **설명**: 해당 아키텍처와 연결된 모든 노드·엣지·임베딩을 삭제한다.
- **Path Variable**: `archId` — `username__repo` 형식

---

## 에러 응답 형식

`GlobalExceptionHandler` (`@RestControllerAdvice`)가 모든 예외를 통일된 형식으로 처리한다.

```json
{
  "timestamp": "2026-04-22T00:00:00Z",
  "status": 500,
  "error": {
    "code": "INGESTION_ERROR",
    "message": "오류 메시지"
  }
}
```

| 에러 코드 | HTTP | 원인 |
|-----------|------|------|
| `INGESTION_ERROR` | 500 | 적재 처리 중 예외 |
| `VALIDATION_ERROR` | 400 | `@Valid` 검증 실패 |
| `REQUEST_ERROR` | 4xx | `ResponseStatusException` |
| `LLM_TIMEOUT` | 503 | LLM/임베딩 타임아웃 |
| `INTERNAL_ERROR` | 500 | 그 외 미처리 예외 |

---

## 인증/인가

*(미구현 — 현재 인증 없음)*
