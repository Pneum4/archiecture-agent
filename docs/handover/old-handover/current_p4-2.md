# 세션 인수인계 문서

> **규칙**: 세션 종료 시 이 파일을 갱신한다. 새 세션 시작 시 이 파일을 가장 먼저 읽는다.
> feature 완료 상태는 `docs/guidelines/features.json`의 해당 task `status`를 `"done"`으로 변경한다.

---

## 마지막 작업 세션

- **날짜**: 2026-04-21
- **완료한 것**:

  | Task | 내용 |
  |------|------|
  | P4-1 | `DiagramController` — GET /api/v1/diagrams(페이지네이션), GET /api/v1/diagrams/{archId}, DELETE /api/v1/diagrams/{archId}(→ IngestionService.delete() 재사용) |
  | P4-1 | 응답 DTO 3종 추가 — `DiagramSummary`, `DiagramDetail`, `PagedResponse<T>` |
  | P4-1 | `GraphQueryRepository`에 `countEdges(archId)` 쿼리 추가 |
  | P4-2 | `GlobalExceptionHandler` — IngestionException(500), ValidationError(400), ResponseStatusException(pass-through), Timeout(503), 일반 Exception(500) |
  | P4-2 | `ObjectMapperConfig` — JavaTimeModule 등록, 타임스탬프 직렬화 비활성화 |

- **현재 상태**: Phase 4 전체 완료. Phase 5 미착수.

---

## 다음 세션에서 해야 할 것

### Phase 5 — 검증 & 튜닝 (수동 작업 포함)

| Task | 내용 | 타입 |
|------|------|------|
| P5-1 | E2E 수동 검증 — curl/Postman으로 11개 질의(스펙 9개 + HUB_NODES + FLOW_TRACE) 각 intent 라우팅·sources 확인. 재적재 idempotency 확인 | manual-verification |
| P5-2 | 프롬프트 & 파라미터 튜닝 — 응답 일관성 개선, topK·fulltextWeight·vectorWeight 조정, FLOW_TRACE maxHops 튜닝 | tuning |
| P5-3 | 로그 정리 — INFO: 적재 요약(archId·노드수·임베딩수), 질의 intent, 검색 히트 수. DEBUG: Cypher 파라미터 | code |

> **P5-1 실행 전 준비**: Neo4j 5.11+, LM Studio(gemma-4-e4b), OPENAI_API_KEY 환경변수 설정 필요.
> text-embedding-3-large 모델이 사용 가능해진 경우에만 실제 임베딩 포함 E2E 검증 가능.

---

## 중요 결정 사항 (구현 시 참고)

| 항목 | 결정 내용 |
|------|-----------|
| archId | `username__repo` (attempt 제외, lastAttempt 속성으로만 보존) |
| 임베딩 | OpenAI `text-embedding-3-large` 3072차원 — **현재 모델 사용 불가 → 코드만 작성, 테스트 미수행** |
| LLM | LM Studio `google/gemma-4-e4b` `http://localhost:1234/v1` |
| Neo4j | 5.11+ 필수 (3072차원 벡터 인덱스 지원) |
| TX 경계 | `TransactionTemplate` 명시 사용 (`@Transactional` 금지) |
| 동시성 | `IngestionLockRegistry` (ConcurrentHashMap archId 단위 락) |
| 임베딩 정리 | Cypher fallback(`MATCH (e:Embedding) WHERE e.archId=$archId DETACH DELETE e`) 사용 |
| resolveArchId | 아키텍처 1개이면 자동 채택, 0개/복수이면 HTTP 400 |
| 토큰 카운팅 | 단순 문자 수 근사(4문자 ≈ 1토큰) 사용 |
| 페이지네이션 | page/size 파라미터, size 최대 100 제한, 기본 page=0 size=20 |

---

## 전체 생성 파일 목록 (누적)

```
build.gradle
src/main/resources/application.properties
src/main/resources/prompts/graphrag-system.txt

src/main/java/com/example/graphrag/
├── config/
│   ├── Neo4jIndexInitializer.java
│   ├── TransactionConfig.java
│   └── ObjectMapperConfig.java          ← P4-2 신규
├── domain/
│   ├── Architecture.java
│   ├── Group.java
│   ├── NodeEntity.java
│   ├── EdgeText.java
│   └── ConnectsTo.java
├── repository/
│   ├── ArchitectureRepository.java
│   ├── GroupRepository.java
│   ├── NodeRepository.java
│   └── GraphQueryRepository.java        ← countEdges() 추가
├── dto/
│   ├── IngestRequest.java
│   ├── GraphPayload.java
│   ├── QueryRequest.java
│   ├── QueryResponse.java
│   ├── SourceRef.java
│   ├── DiagramSummary.java              ← P4-1 신규
│   ├── DiagramDetail.java               ← P4-1 신규
│   └── PagedResponse.java              ← P4-1 신규
├── service/
│   ├── IngestionService.java
│   ├── IngestionLockRegistry.java
│   ├── QueryService.java
│   ├── classify/
│   │   ├── QueryIntent.java
│   │   └── RuleBasedQueryClassifier.java
│   └── retrieve/
│       ├── LuceneQuerySanitizer.java
│       ├── GraphRetriever.java
│       ├── VectorRetriever.java
│       └── HybridRetriever.java
├── controller/
│   ├── IngestionController.java
│   ├── QueryController.java
│   └── DiagramController.java           ← P4-1 신규
├── ai/
│   ├── GraphRagAssistant.java
│   ├── prompt/SystemPrompts.java
│   └── config/
│       ├── LangChain4jConfig.java
│       ├── EmbeddingStoreConfig.java
│       └── AssistantConfig.java
└── exception/
    ├── IngestionException.java
    └── GlobalExceptionHandler.java      ← P4-2 신규

src/test/java/com/example/graphrag/
├── service/
│   ├── IngestionServiceIntegrationTest.java
│   └── classify/
│       └── RuleBasedQueryClassifierTest.java
└── controller/
    └── QueryControllerTest.java
```

---

## 미해결 / 확인 필요

- [ ] `Neo4jEmbeddingStore.removeAll(Filter)` 지원 여부 → Cypher fallback 사용 중
- [ ] 통합 테스트(`IngestionServiceIntegrationTest`) 실제 실행 — Docker 환경 필요
- [ ] P5-1 E2E 검증 — text-embedding-3-large 모델 가용 여부 확인 후 진행
- [ ] `DiagramDetail` 응답에 Architecture 엔티티 전체 노출 → 필요 시 DTO 분리 검토

---

## 참조 파일

| 파일 | 용도 |
|------|------|
| `docs/plans/2026-04-21-graphrag-system.md` | 전체 구현 계획서 |
| `docs/plans/2026-04-21-graphrag-system.review.md` | Adversarial Review 이력 (6차 APPROVED) |
| `docs/guidelines/features.json` | 작업 단위별 완료 현황 |
| `docs/guidelines/code-guidelines.md` | 코드 작성 2단계 절차 |
