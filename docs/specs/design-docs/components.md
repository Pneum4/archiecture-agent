> 최종 갱신: 2026-04-23 | 관리: spec-updater 에이전트 자동 갱신

# 컴포넌트 명세

---

## 진입점

### GraphragApplication
- **유형**: `@SpringBootApplication`
- **패키지**: `com.example.graphrag`
- **역할**: 애플리케이션 부트스트랩

---

## Controllers

### IngestionController
- **패키지**: `com.example.graphrag.controller`
- **의존성**: `IngestionService`, `ResourceLoader`, `ObjectMapper`
- **책임**: 다이어그램 그래프 적재 요청 수신

| 메서드 | 매핑 | 설명 |
|--------|------|------|
| `ingest(IngestRequest): Map` | `POST /api/v1/ingest` | 그래프 적재 및 임베딩 생성 |
| `ingest(): Map` | `POST /api/v1/ingest/test` | `test-data/test_diagram.json` 파일로 테스트 적재 |

### QueryController
- **패키지**: `com.example.graphrag.controller`
- **의존성**: `QueryService`
- **책임**: 자연어 질의 처리

| 메서드 | 매핑 | 설명 |
|--------|------|------|
| `query(QueryRequest): QueryResponse` | `POST /api/v1/query` | GraphRAG 질의 응답 |

### DiagramController
- **패키지**: `com.example.graphrag.controller`
- **의존성**: `GraphQueryRepository`, `ArchitectureRepository`, `IngestionService`
- **책임**: 적재된 아키텍처 목록/상세/삭제 관리

| 메서드 | 매핑 | 설명 |
|--------|------|------|
| `list(page, size): PagedResponse` | `GET /api/v1/diagrams` | 페이징 목록 조회 |
| `detail(archId): DiagramDetail` | `GET /api/v1/diagrams/{archId}` | 상세 조회 |
| `delete(archId): void` | `DELETE /api/v1/diagrams/{archId}` | 삭제 |

---

## Services

### IngestionService
- **패키지**: `com.example.graphrag.service`
- **의존성**: `Driver`, `EmbeddingModel`, `EmbeddingStore`, `IngestionLockRegistry`, `TransactionTemplate`
- **책임**: 그래프 데이터 정제·적재·임베딩 생성 전 과정 조율

| 메서드 | 설명 |
|--------|------|
| `ingest(IngestRequest): Map` | purge → 그래프 저장 → degree 계산 → 임베딩 적재 |
| `delete(archId): void` | archId에 속한 모든 데이터 삭제 |
| `buildArchId(username, repo): String` | `username__repo` 형식 생성 (static) |

### QueryService
- **패키지**: `com.example.graphrag.service`
- **의존성**: `RuleBasedQueryClassifier`, `GraphRetriever`, `VectorRetriever`, `HybridRetriever`, `GraphRagAssistant`, `ArchitectureRepository`
- **책임**: 의도 분류 → 컨텍스트 검색 → LLM 응답 생성

| 메서드 | 설명 |
|--------|------|
| `answer(question, archId): QueryResponse` | 전체 RAG 파이프라인 실행 |
| `resolveArchId(archId): String` | archId 생략 시 단일 아키텍처 자동 채택 |

---

## Components (Retrieve)

### GraphRetriever
- **패키지**: `com.example.graphrag.service.retrieve`
- **의존성**: `Driver`, `LuceneQuerySanitizer`
- **책임**: Cypher + 풀텍스트 인덱스 기반 그래프 직접 조회

| 메서드 | 설명 |
|--------|------|
| `groupRole(archId, groupLabel): String` | 그룹 설명 조회 |
| `countNodesInGroup(archId, groupLabel): String` | 그룹 내 노드 수 조회 |
| `describeNode(archId, nodeLabel): String` | 노드 상세 설명 (이웃 포함) |
| `relationBetween(archId, labelA, labelB): String` | 두 노드 간 최단 경로 |
| `findHubNodes(archId, topK): String` | degree 기준 상위 허브 노드 |
| `traceFlow(archId, startHint): String` | 엣지 힌트로 흐름 경로 추적 (최대 6 hops) |
| `fullArchitectureSnapshot(archId): String` | 전체 그래프 스냅샷 텍스트 |

### VectorRetriever
- **패키지**: `com.example.graphrag.service.retrieve`
- **의존성**: `EmbeddingModel`, `EmbeddingStore`, `Driver`
- **책임**: 벡터 유사도 검색 후 Neo4j hydration

| 메서드 | 설명 |
|--------|------|
| `findSimilarNodes(archId, query): List<ScoredResult>` | 노드 벡터 검색 |
| `findSimilarEdges(archId, query): List<ScoredResult>` | 엣지 벡터 검색 |

### HybridRetriever
- **패키지**: `com.example.graphrag.service.retrieve`
- **의존성**: `Driver`, `LuceneQuerySanitizer`, `VectorRetriever`
- **책임**: 풀텍스트(가중치 0.65) + 벡터(가중치 0.35) 결합 검색

| 메서드 | 설명 |
|--------|------|
| `retrieve(archId, query): List<ScoredResult>` | 하이브리드 점수 계산 후 topK 반환 |

### LuceneQuerySanitizer
- **패키지**: `com.example.graphrag.service.retrieve`
- **책임**: Lucene 특수문자 이스케이프로 풀텍스트 쿼리 안전화

### RuleBasedQueryClassifier
- **패키지**: `com.example.graphrag.service.classify`
- **책임**: 정규식 패턴 매칭으로 `QueryIntent` 분류

| QueryIntent | 분류 조건 요약 |
|------------|--------------|
| `HUB_NODES` | 허브/중심/hub + 노드/역할 |
| `FLOW_TRACE` | 거쳐/흐름/flow |
| `GROUP_COUNT` | 개수/몇 개 + 그룹 |
| `GROUP_ROLE` | 그룹 + 역할/설명 |
| `EDGE_BEHAVIOR_EXPLAIN` | 관련 노드 기반 설명/행위 설명 |
| `EDGE_BEHAVIOR_NODES` | 관련된 노드/관련 노드 (설명 제외) |
| `IMPLEMENTATION_TOPIC` | 구현 방법/어떻게 구현 |
| `STRUCTURE_TOPIC` | 관련 구조 |
| `NODE_PAIR_RELATION` | A와 B의 관계 |
| `NODE_DESCRIBE` | 설명 |
| `FALLBACK` | 미분류 |

### IngestionLockRegistry
- **패키지**: `com.example.graphrag.service`
- **책임**: archId 단위 `ReentrantLock`으로 동시 적재 직렬화

### Neo4jIndexInitializer
- **패키지**: `com.example.graphrag.config`
- **유형**: `@Component` + `ApplicationRunner`
- **책임**: 앱 시작 시 Neo4j 제약조건·풀텍스트·벡터 인덱스 자동 생성

---

## AI 컴포넌트

### GraphRagAssistant
- **패키지**: `com.example.graphrag.ai`
- **유형**: LangChain4j `AiServices` 인터페이스
- **책임**: 시스템 프롬프트(`prompts/graphrag-system.txt`) + 컨텍스트 + 질문으로 LLM 호출

| 메서드 | 설명 |
|--------|------|
| `ask(@V("context") String, @UserMessage String): String` | 컨텍스트 주입 후 LLM 답변 생성 |

### JpaEmbeddingStoreAdapter
- **패키지**: `com.example.graphrag.ai.embedding`
- **유형**: `EmbeddingStore<TextSegment>` 구현체
- **의존성**: `EmbeddingRepository`
- **책임**: PostgreSQL PgVector 기반 임베딩 저장·검색. `addAll`, `search(archId+kind 필터)`, `removeAll(archId 필터)` 지원

---

## Repositories

| 클래스 | 패키지 | 역할 |
|--------|--------|------|
| `ArchitectureRepository` | `repository.graph` | `Architecture` CRUD (Spring Data Neo4j) |
| `GroupRepository` | `repository.graph` | `Group` CRUD |
| `NodeRepository` | `repository.graph` | `NodeEntity` CRUD |
| `GraphQueryRepository` | `repository.graph` | 커스텀 Cypher 쿼리 (목록·카운트) |
| `EmbeddingRepository` | `repository.embedding` | `EmbeddingEntity` JPA CRUD + PgVector cosine 검색 (Spring Data JPA) |

---

## @Configuration 클래스

| 클래스 | 패키지 | 역할 |
|--------|--------|------|
| `LangChain4jConfig` | `ai.config` | `ChatModel`(`OpenAiChatModel`), `EmbeddingModel` Bean 등록 |
| `AssistantConfig` | `ai.config` | `GraphRagAssistant` AiServices Bean 등록 (`ChatModel` 주입) |
| `EmbeddingStoreConfig` | `ai.config` | `JpaEmbeddingStoreAdapter` Bean 등록 (`EmbeddingRepository` 주입) |
| `TransactionConfig` | `config` | `TransactionTemplate` Bean 등록 |
| `ObjectMapperConfig` | `config` | Jackson `ObjectMapper` (JavaTimeModule) 등록 |
| `RepositoriesConfig` | `config` | Neo4j(`repository.graph`) + JPA(`repository.embedding`) 저장소 분리 설정 |

---

## 컴포넌트 의존 관계 다이어그램

```
QueryController ──→ QueryService
                        ├──→ RuleBasedQueryClassifier
                        ├──→ GraphRetriever ──→ LuceneQuerySanitizer
                        ├──→ VectorRetriever ──→ EmbeddingModel
                        │                    └──→ EmbeddingStore (JpaEmbeddingStoreAdapter)
                        ├──→ HybridRetriever ──→ VectorRetriever
                        │                    └──→ LuceneQuerySanitizer
                        └──→ GraphRagAssistant (AiServices → ChatModel)

IngestionController ──→ IngestionService
                             ├──→ IngestionLockRegistry
                             ├──→ EmbeddingModel
                             ├──→ EmbeddingStore (JpaEmbeddingStoreAdapter → EmbeddingRepository)
                             └──→ TransactionTemplate → Neo4jTransactionManager

DiagramController ──→ GraphQueryRepository
                  └──→ ArchitectureRepository
                  └──→ IngestionService
```
