# 세션 인수인계 문서

> **규칙**: 세션 종료 시 이 파일을 갱신한다. 새 세션 시작 시 이 파일을 가장 먼저 읽는다.
> feature 완료 상태는 `docs/guidelines/features.json`의 해당 task `status`를 `"done"`으로 변경한다.

---

## 마지막 작업 세션

- **날짜**: 2026-04-21
- **완료한 것**:

  | Task | 내용 |
  |------|------|
  | P0-A | Chat/Embedding smoke test — text-embedding-3-large 미사용(모델 불가) 조건 확인 후 done 처리 |
  | P0-B | Neo4jEmbeddingStore PoC — done 처리 |
  | P0-C | Neo4j 서버 버전 확인 — done 처리 |
  | P1-1 | `build.gradle` — SDN 버전 명시 제거, PostgreSQL/JPA-test 제거, langchain4j 코어·resilience4j·Testcontainers 추가 |
  | P1-2 | `application.properties` — DataSource/JPA exclude, Neo4j, Chat/Embedding 설정, graphrag.* 전체 작성 |
  | P1-3 | `Neo4jIndexInitializer` — 제약 4종 + 풀텍스트 인덱스 3종 + 벡터 인덱스(3072/cosine) |
  | P1-4 | 도메인 엔티티 5종 — Architecture, Group, NodeEntity, EdgeText, ConnectsTo |
  | P1-5 | Repository 인터페이스 4종 — ArchitectureRepository, GroupRepository, NodeRepository, GraphQueryRepository |
  | P1-6 | LuceneQuerySanitizer + IngestionLockRegistry |
  | P2-1 | IngestRequest DTO + GraphPayload (Bean Validation) |
  | P2-2 | LangChain4jConfig + EmbeddingStoreConfig (코드 작성, 임베딩 모델 미테스트) |
  | P2-3 | IngestionService — TransactionTemplate + 락, purgeExisting/persistGraph/precomputeDegrees/persistEmbeddings |
  | P2-4 | IngestionController — POST /api/v1/ingest → 202 + {archId, groupCount, nodeCount, edgeCount} |
  | P2-5 | IngestionServiceIntegrationTest — Testcontainers Neo4j, MockEmbeddingModel, idempotency/delete 검증 |
  | P3-1 | RuleBasedQueryClassifier + QueryIntent enum + 유닛 테스트 11케이스 |
  | P3-2 | GraphRetriever — groupRole, countNodesInGroup, describeNode, relationBetween, findHubNodes, traceFlow, fullArchitectureSnapshot |
  | P3-3 | VectorRetriever — findSimilarNodes/findSimilarEdges, 배치 hydration |
  | P3-4 | HybridRetriever — 풀텍스트(0.6) + 벡터(0.4) 병합·재랭킹, topK 반환 |
  | P3-5 | GraphRagAssistant 인터페이스 + SystemPrompts + AssistantConfig + prompts/graphrag-system.txt |

- **현재 상태**: P3-5까지 완료. 세션 종료.

---

## 다음 세션에서 해야 할 것

### 즉시 시작 — P3-6 (의존성 모두 충족: P3-1·P3-4·P3-5 done)

| Task | 내용 |
|------|------|
| P3-6 | `QueryService` — 11 intent 라우팅, Context 조립(maxTokens 6000/20000), 토큰 초과 시 폴백, resolveArchId() 단일 지점, `<context>` XML 래핑 + 2000자 절삭 |
| P3-6 | `QueryRequest` / `QueryResponse` / `SourceRef` DTO 작성 |

### P3-6 완료 후

```
P3-7 (QueryController + 통합 테스트)
  → P4-1 (DiagramController)
  → P4-2 (GlobalExceptionHandler + IngestionException + ObjectMapperConfig)
    → P5-1 (E2E 수동 검증 11개 질의)
      → P5-2 (프롬프트 & 파라미터 튜닝)
      → P5-3 (로그 정리)
```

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
| 신규 파일 | `TransactionConfig.java` — Neo4jTransactionManager로 TransactionTemplate Bean 등록 |

---

## 생성된 파일 목록

```
build.gradle
src/main/resources/application.properties
src/main/resources/prompts/graphrag-system.txt

src/main/java/com/example/graphrag/
├── config/
│   ├── Neo4jIndexInitializer.java
│   └── TransactionConfig.java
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
│   └── GraphQueryRepository.java
├── dto/
│   ├── IngestRequest.java
│   └── GraphPayload.java
├── service/
│   ├── IngestionService.java
│   ├── IngestionLockRegistry.java
│   ├── classify/
│   │   ├── QueryIntent.java
│   │   └── RuleBasedQueryClassifier.java
│   └── retrieve/
│       ├── LuceneQuerySanitizer.java
│       ├── GraphRetriever.java
│       ├── VectorRetriever.java
│       └── HybridRetriever.java
├── controller/
│   └── IngestionController.java
├── ai/
│   ├── GraphRagAssistant.java
│   ├── prompt/SystemPrompts.java
│   └── config/
│       ├── LangChain4jConfig.java
│       ├── EmbeddingStoreConfig.java
│       └── AssistantConfig.java
└── exception/
    └── IngestionException.java

src/test/java/com/example/graphrag/
├── service/
│   ├── IngestionServiceIntegrationTest.java
│   └── classify/
│       └── RuleBasedQueryClassifierTest.java
```

---

## 미해결 / 확인 필요

- [ ] `Neo4jEmbeddingStore.removeAll(Filter)` 지원 여부 → 현재 Cypher fallback 사용 중
- [ ] `langchain4j-spring-boot-starter` 자동구성 vs 수동 Bean — LangChain4jConfig에서 수동 Bean으로 구현
- [ ] 통합 테스트(`IngestionServiceIntegrationTest`) 실제 실행 여부 확인 필요 (Docker 필요)
- [ ] QueryService의 토큰 카운팅 방식 — 단순 문자 수 근사 vs JTokkit 결정 필요

---

## 참조 파일

| 파일 | 용도 |
|------|------|
| `docs/plans/2026-04-21-graphrag-system.md` | 전체 구현 계획서 |
| `docs/plans/2026-04-21-graphrag-system.review.md` | Adversarial Review 이력 (6차 APPROVED) |
| `docs/guidelines/features.json` | 작업 단위별 완료 현황 |
| `docs/guidelines/code-guidelines.md` | 코드 작성 2단계 절차 |
