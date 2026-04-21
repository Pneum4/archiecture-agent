# 계획서: 아키텍처도 기반 Graph RAG 시스템 구축

- 작성일: 2026-04-21
- 작성자: Claude (code-plan 역할)
- 상태: REVISED (adversarial-review BLOCKER 6건 반영)
- 참고 스펙: `docs/specs/product-specs/graphRAG구축.md`
- 참고 리뷰: `docs/plans/2026-04-21-graphrag-system.review.md`

---

## 1. 요구사항 분석 (Requirements Analysis)

### 핵심 목표
- 아키텍처도(그룹 / 노드 / 엣지로 구성된 JSON 그래프)를 Neo4j에 적재하고, 사용자의 자연어 질의에 대해 **Graph + Vector 하이브리드 검색**으로 컨텍스트를 구성하여 LLM 답변을 생성하는 Graph RAG 시스템을 구축한다.

### 입력 / 출력 정의
| 항목 | 내용 |
|------|------|
| 적재 입력 | `{ username, repo, attempt, graph: { groups[], nodes[], edges[], rawText } }` 형태의 JSON |
| 질의 입력 | 자연어 질문 (한국어 포함) + 선택적 `diagramId` (username/repo/attempt) |
| 출력 | `{ answer: string, sources: [{type, id, label, snippet}] }` 형태의 JSON |
| LLM | LM Studio(OpenAI 호환) `google/gemma-4-e4b` @ `http://localhost:1234/v1` |
| 임베딩 | LangChain4j `OpenAiEmbeddingModel` (LM Studio의 임베딩 엔드포인트 사용, 차원은 모델 로드 시 확인) |

### 지원할 질의 유형 (스펙 §"가능한 질의 예시" 전체 커버)
1. **그룹 기반 질의**
   - 그룹 역할/설명: "Client Presentation Layer 그룹의 역할"
   - 그룹 구성 집계: "Client Presentation Layer 그룹에 포함된 노드 개수"
2. **설명 및 구조 질의**
   - 단일 노드 설명: "Next.js Frontend UI를 설명해줘"
   - 양자 관계 설명: "A와 B의 관계 설명"
   - 주제 기반 구조 탐색: "diagram visualization 관련 구조"
   - 주제 기반 구현 방법: "diagram visualization 구현 방법"
3. **관계 기반 질의**
   - 엣지 레이블/설명 기반 노드 탐색: "Verifies user permissions 행위와 관련된 노드"
   - 주변 노드 기반 행위 설명: "관련 노드 기반으로 Verifies user permissions 설명"

### 제약 조건 및 가정
- 기술 스택: Spring Boot 4.0.5, Java 17, LangChain4j 1.13.0 + `langchain4j-community-neo4j` 1.13.0-beta23, Neo4j (Spring Data Neo4j 4.0.5), Gradle 9.x.
- 루트 패키지: `com.example.graphrag`.
- 로컬 Neo4j 인스턴스가 기동 중이며 bolt URI 접근 가능 (기본 `bolt://localhost:7687`).
- LM Studio가 기동 중이며 OpenAI 호환 API 노출.
- 초기 버전은 **단일 테넌트 / 단일 프로젝트** 사용자 기준으로 구현한다(다중 username×repo×attempt 동시 적재는 스키마는 지원하되, 라우팅은 최소 구현).
- `rawText` 필드는 **초기 버전 검색 대상에서 제외**한다. Architecture 노드 속성으로만 보존하고, 임베딩/검색은 group/node/edge 세그먼트로만 수행한다(크기·신호대잡음비 문제). 포함 필요 시 Phase 5 이후 청킹 전략(400 토큰 창 · 80 토큰 overlap)과 함께 재도입한다.
- Docker 실행 환경이 전제다(Testcontainers 통합 테스트용). 없으면 통합 테스트는 스킵 프로파일로 전환한다.

### 예상 엣지 케이스
- `nodes[].groupId`에 공백/오탈자가 포함된 경우(예시 JSON의 `"clien t_presentation"`처럼): 매칭 실패 시 orphan 노드로 저장하고 경고 로그 남김.
- 같은 `id`가 노드와 그룹에 동시에 존재할 가능성: 라벨로 분리하여 충돌 회피.
- 엣지의 `from`/`to`가 존재하지 않는 노드를 참조: MERGE로 placeholder 노드 생성 후 플래그(`missingRef=true`) 부여.
- 동일 `(username, repo, attempt)`로 재적재 시: 기존 데이터 **트랜잭션 내 삭제 후 재적재** (idempotent ingestion).
- 한국어 질의에서 영문 고유명사(노드 label) 부분 매칭: 벡터 검색 + label full-text 인덱스 병용.
- LLM 응답 길이 초과(Max Tokens 2048 초과): 컨텍스트를 top-K로 제한하고 description만 요약.

---

## 2. 설계 개요 (Design Overview)

### 전체 아키텍처

```
                  ┌─────────────────────────────────────────┐
                  │         REST API (Spring MVC)           │
                  │  /ingest  /query  /diagrams/{id}       │
                  └───────┬───────────────────┬─────────────┘
                          │                   │
          ┌───────────────▼───────┐   ┌───────▼─────────────┐
          │  IngestionService     │   │   QueryService       │
          │  - JSON 파싱          │   │   - Intent 분류       │
          │  - Neo4j 적재(MERGE)  │   │   - 검색 전략 라우팅  │
          │  - 임베딩 생성/저장   │   │   - Context 조립      │
          └───────┬───────────────┘   └───────┬──────────────┘
                  │                           │
     ┌────────────▼──────────────┐   ┌────────▼──────────────┐
     │  Spring Data Neo4j Repos  │   │  GraphRetriever       │
     │  + EmbeddingStore         │   │  VectorRetriever      │
     │  (Neo4jEmbeddingStore)    │   │  HybridRetriever      │
     └────────────┬──────────────┘   └────────┬──────────────┘
                  │                           │
          ┌───────▼──────┐             ┌──────▼──────────┐
          │    Neo4j     │             │  LangChain4j    │
          │ (Graph+Vec)  │             │  AiServices     │
          └──────────────┘             │  ChatModel      │
                                       │  EmbeddingModel │
                                       └──────┬──────────┘
                                              │
                                        LM Studio (gemma)
```

### 설계 결정
- **그래프 + 벡터 하이브리드**: 정형 질의(그룹 집계, 명시적 관계)는 Cypher로, 의미 기반 질의(주제 탐색, 유사도)는 벡터 검색으로 해결. 두 결과를 `HybridRetriever`에서 병합.
- **Intent Classifier**: 규칙 기반 1차(키워드·패턴: "개수", "관계", "설명") + LLM 보조(애매할 때만 호출). 초기 버전은 규칙 기반만 사용하고, LLM 분류는 추후 확장.
- **AiServices 도입**: `GraphRagAssistant` 인터페이스를 `AiServices.builder()`로 만들어 `@SystemMessage` 프롬프트 관리와 `ChatMemory`(선택, 기본 비활성화) 훅을 준비.
- **Embedding 적재 범위**: 노드의 `label + type + description`, 그룹의 `label + description`, 엣지의 `label + description` 각각을 개별 `TextSegment`로 저장(엣지는 "행위" 질의 지원에 필수).
- **스키마 격리**: Architecture(다이어그램 메타) ←CONTAINS_GROUP/CONTAINS_NODE→ Group/Node. Node ←BELONGS_TO→ Group. Node 간 동적 관계는 단일 관계타입 `CONNECTS_TO`로 저장하고 `label` 속성을 사용(관계 타입 폭발 방지).

### 사용 패턴
- Repository + Service + Controller 3계층
- Spring Data Neo4j `@Node`, `@Relationship` 엔티티 매핑
- LangChain4j `AiServices`, `EmbeddingStoreContentRetriever`, 커스텀 `ContentRetriever` (그래프용)
- Strategy Pattern: `QueryHandler`(Group/Description/Relation) 구현체를 `QueryClassifier`가 라우팅

---

## 3. Neo4j 그래프 스키마

### 라벨과 속성

| 라벨 | 속성 | 비고 |
|------|------|------|
| `Architecture` | `id`(=username_repo_attempt), `username`, `repo`, `attempt`, `rawText`, `ingestedAt` | 적재 단위 루트 |
| `Group` | `compositeId`(=archId:groupId), `groupId`, `label`, `description`, `labelEmbedding?` | `labelEmbedding`은 보조 인덱스 용도(선택) |
| `Node` | `compositeId`(=archId:nodeId), `nodeId`, `label`, `type`, `description`, `path`, `shape`, `missingRef`(bool) | |
| `EdgeText` | `compositeId`, `fromNodeId`, `toNodeId`, `label`, `description`, `style` | 벡터 검색 대상화를 위한 보조 라벨. 실제 그래프 이동은 `CONNECTS_TO`로 수행 |

> `compositeId`를 두는 이유: 동일한 `nodeId`가 다른 `Architecture`에서 재사용될 수 있어 전역 유일성이 필요.

> Spring Data Neo4j 엔티티는 클래스명에서 라벨을 파생하므로, 다음처럼 **라벨을 명시적으로 고정**한다 (클래스명과 Neo4j 라벨 불일치 방지):
> - `@Node("Architecture") class Architecture`
> - `@Node("Group") class Group`
> - `@Node("Node") class NodeEntity` — 클래스명 충돌 회피용으로만 `NodeEntity`를 쓰고 라벨은 반드시 `"Node"`.
> - `@Node("EdgeText") class EdgeText`

### 관계 타입

| 타입 | 시작 → 끝 | 속성 | 비고 |
|------|-----------|------|------|
| `CONTAINS_GROUP` | Architecture → Group | - | |
| `CONTAINS_NODE` | Architecture → Node | - | |
| `BELONGS_TO` | Node → Group | - | `groupId` 공백/오탈자 시 생성 안 함(orphan 허용) |
| `CONNECTS_TO` | Node → Node | `label`, `description`, `style`, `edgeId` | `edgeId = sha1(archId + from + to + label)`로 고정하여 MERGE 유니크 키로 사용 (부분 갱신 대비) |
| `DESCRIBES_EDGE` | EdgeText → (Node from), EdgeText → (Node to) | - | 벡터 검색 후 양 끝 노드로 펼치기 위한 지름길 |

> `@RelationshipProperties` 사용 시 `ConnectsTo` 속성 엔티티는 `@Relationship(type="CONNECTS_TO", direction=OUTGOING)`으로 **방향을 명시적으로 고정**한다(incoming/outgoing 비대칭 버그 방지).

### 제약 조건 / 인덱스 (구현 시 Cypher)
- `CREATE CONSTRAINT arch_id IF NOT EXISTS FOR (a:Architecture) REQUIRE a.id IS UNIQUE`
- `CREATE CONSTRAINT group_cid IF NOT EXISTS FOR (g:Group) REQUIRE g.compositeId IS UNIQUE`
- `CREATE CONSTRAINT node_cid IF NOT EXISTS FOR (n:Node) REQUIRE n.compositeId IS UNIQUE`
- `CREATE CONSTRAINT edge_cid IF NOT EXISTS FOR (e:EdgeText) REQUIRE e.compositeId IS UNIQUE`
- `CREATE FULLTEXT INDEX nodeLabelFulltext FOR (n:Node) ON EACH [n.label, n.type, n.description]`
- `CREATE FULLTEXT INDEX groupLabelFulltext FOR (g:Group) ON EACH [g.label, g.description]`
- `CREATE FULLTEXT INDEX edgeLabelFulltext FOR (e:EdgeText) ON EACH [e.label, e.description]`
- `CREATE VECTOR INDEX graphrag_embeddings ... (차원은 모델 확인 후 고정)` — `Neo4jEmbeddingStore`가 자동 생성

### 임베딩 저장 방식
- `Neo4jEmbeddingStore` 사용. 별도 라벨 `:Embedding`에 벡터 저장되며, `Metadata`에 아래를 기록:
  - `kind` ∈ {`group`, `node`, `edge`}
  - `archId`, `refId` (원본 compositeId), `label`

---

## 4. 컴포넌트 / 모듈 구조

### 패키지 구조 (신규)

```
com.example.graphrag
├── GraphragApplication.java
├── controller/
│   ├── TestController.java                    (기존)
│   ├── IngestionController.java               (신규)
│   └── QueryController.java                   (신규)
├── service/
│   ├── IngestionService.java                  (신규)
│   ├── QueryService.java                      (신규)
│   ├── classify/
│   │   ├── QueryIntent.java                   (enum)
│   │   └── RuleBasedQueryClassifier.java
│   └── retrieve/
│       ├── GraphRetriever.java                (Cypher 기반)
│       ├── VectorRetriever.java               (EmbeddingStore 기반)
│       └── HybridRetriever.java               (병합/재랭킹)
├── repository/
│   ├── ArchitectureRepository.java
│   ├── GroupRepository.java
│   ├── NodeRepository.java
│   └── GraphQueryRepository.java              (수동 Cypher)
├── domain/
│   ├── Architecture.java                      (@Node)
│   ├── Group.java                             (@Node)
│   ├── NodeEntity.java                        (@Node, 클래스명 충돌 회피)
│   ├── EdgeText.java                          (@Node)
│   └── ConnectsTo.java                        (@RelationshipProperties)
├── dto/
│   ├── IngestRequest.java                     (입력 JSON 바인딩)
│   ├── QueryRequest.java
│   ├── QueryResponse.java
│   └── SourceRef.java
├── ai/
│   ├── GraphRagAssistant.java                 (AiServices 인터페이스)
│   ├── prompt/SystemPrompts.java
│   └── config/
│       ├── LangChain4jConfig.java             (ChatModel, EmbeddingModel Bean)
│       ├── EmbeddingStoreConfig.java          (Neo4jEmbeddingStore Bean)
│       └── AssistantConfig.java               (AiServices 빌더)
├── config/
│   ├── Neo4jIndexInitializer.java             (ApplicationRunner: 인덱스/제약 생성)
│   └── ObjectMapperConfig.java
└── exception/
    ├── IngestionException.java
    └── GlobalExceptionHandler.java
```

### 주요 클래스 책임

#### controller/IngestionController
- `POST /api/v1/ingest` → `IngestRequest` 수신 → `IngestionService.ingest()` 호출 → `202 Accepted` + archId 반환.
- 동기 처리(초기 버전), 추후 큐 전환 여지.

#### controller/QueryController
- `POST /api/v1/query` → `QueryRequest{ question, archId? }` 수신 → `QueryService.answer()` 호출 → `QueryResponse` 반환.
- `GET /api/v1/diagrams` / `GET /api/v1/diagrams/{id}` → 메타 조회(선택).

#### service/IngestionService
- 동시성 규약: **archId 단위 직렬화**. `ConcurrentHashMap<String, ReentrantLock>` 기반 `IngestionLockRegistry`에서 `archId` 락을 획득한 후에만 본 처리를 수행한다. 동일 archId 재요청이 병행되면 나중 요청은 블록 또는 즉시 409 반환(정책은 `graphrag.ingestion.lock-policy=block|reject`로 설정).
- 트랜잭션 규약 (B1 수정 — AOP self-invocation 해소): **락 획득·해제를 트랜잭션 외부**에 두되, 같은 클래스 내 `this.` 직접 호출은 Spring AOP 프록시를 우회하여 `@Transactional`이 무시된다. 이를 방지하기 위해 **`TransactionTemplate`** 명시적 사용을 공식 경로로 채택한다:
  ```java
  // IngestionService: @Transactional 어노테이션 사용 안 함
  public String ingest(IngestRequest req) {
      String archId = buildArchId(req);
      lock.acquire(archId);
      try {
          return transactionTemplate.execute(status -> {
              purgeExisting(archId);          // Step 4-i~iii
              persistGraph(archId, req);      // Step 4-iv~v
              persistEmbeddings(archId, req); // Step 4-vi
              return archId;
          });
      } finally {
          lock.release(archId); // TX 커밋 완료 후 실행됨
      }
  }
  ```
  `TransactionTemplate` 빈은 `Neo4jTransactionManager`를 주입받아 `config/` 또는 `IngestionService` 생성자에서 초기화한다. self-invocation 문제가 없으며 락·트랜잭션 경계가 코드에 명시적으로 드러난다.
- 단계:
  1. 입력 검증 (Bean Validation, group/node 중복 id 체크, 필수 필드 확인).
  2. `archId = "%s__%s__%d".formatted(username, repo, attempt)`.
  3. `ingestionLockRegistry.acquire(archId)` — 공개 `ingest()` 메서드에서 호출(트랜잭션 시작 전).
  4. `transactionTemplate.execute()` 람다 안에서 **아래 순서 고정**:
     1. **EdgeText 정리**: `MATCH (a:Architecture {id:$archId})-[:CONTAINS_NODE]->(n)<-[:DESCRIBES_EDGE]-(et:EdgeText) DETACH DELETE et`
     2. **그래프 정리**: `MATCH (a:Architecture {id:$archId}) OPTIONAL MATCH (a)-[:CONTAINS_NODE|CONTAINS_GROUP]->(x) DETACH DELETE a, x`
     3. **임베딩 정리** (B1 핵심): `embeddingStore.removeAll(metadataKey("archId").isEqualTo(archId))`. `Neo4jEmbeddingStore`가 `removeAll(Filter)`를 지원하지 않는 릴리스라면 fallback 쿼리 `MATCH (e:Embedding) WHERE e.archId = $archId DETACH DELETE e` 실행. Phase 1 PoC에서 동작하는 경로를 확정해 구현.
     4. `Architecture` / `Group` / `NodeEntity` MERGE.
     5. 엣지 루프: `edgeId` 계산 → `MERGE (from)-[r:CONNECTS_TO {edgeId}]->(to) SET r.label=..., r.description=..., r.style=...` → `MERGE (et:EdgeText {compositeId})` + `DESCRIBES_EDGE` 링크.
     6. 세그먼트 빌드 및 `embeddingStore.addAll(embeddings, segments)` (각 세그먼트 Metadata에 `archId`, `kind`, `refId` 필수 포함).
  5. 커밋 성공 후 `ingestionLockRegistry.release(archId)` (try-finally).
- 메서드 (개요):
  - `String ingest(IngestRequest request)` — 락 + `TransactionTemplate` 경계
  - `private void purgeExisting(String archId)` — EdgeText/그래프/임베딩 3단 정리
  - `private void persistGraph(Architecture arch, GraphPayload g)`
  - `private void persistEmbeddings(String archId, GraphPayload g)`
- 장애 시: 트랜잭션 롤백 → Neo4j 그래프는 원상 복귀. 단, `EmbeddingStore.addAll`이 별 트랜잭션을 쓰는 구현이면 롤백되지 않을 수 있으므로 **임베딩 적재를 그래프 커밋 후 마지막 단계**로 두고, 임베딩 실패 시 "스텔스 정리" 보상 쿼리(`MATCH (e:Embedding) WHERE e.archId=$archId DETACH DELETE e` + 그래프 삭제)를 실행해 일관성을 복구한다.

#### service/QueryService
- 메서드: `QueryResponse answer(String question, String archId)`
- 흐름:
  1. `RuleBasedQueryClassifier.classify(question)` → `QueryIntent`.
  2. Intent별 Retriever 선택:
     - `GROUP_ROLE`, `GROUP_COUNT` → `GraphRetriever.forGroup(...)` (Cypher + fulltext label 매칭)
     - `NODE_DESCRIBE`, `NODE_PAIR_RELATION` → `HybridRetriever` (label 매칭 + 1-hop 확장)
     - `STRUCTURE_TOPIC`, `IMPLEMENTATION_TOPIC` → `VectorRetriever` → 매칭 노드 → 1~2-hop 확장
     - `EDGE_BEHAVIOR_NODES`, `EDGE_BEHAVIOR_EXPLAIN` → `EdgeText` 벡터 검색 → 양 끝 노드 + 그룹 컨텍스트
  3. 검색 결과를 `SourceRef` 리스트로 만들고 프롬프트에 삽입.
  4. `GraphRagAssistant.ask(context, question)` 호출.
  5. 응답 + sources 반환.

#### ai/GraphRagAssistant (LangChain4j `AiServices` 인터페이스)

```
public interface GraphRagAssistant {
    @SystemMessage(fromResource = "prompts/graphrag-system.txt")
    String ask(@V("context") String context, @UserMessage String question);
}
```

- `AssistantConfig`에서 `AiServices.builder(GraphRagAssistant.class).chatModel(chatModel).build()`.
- ChatMemory는 초기 비활성화(단건 Q&A).

#### ai/config/LangChain4jConfig
- `ChatLanguageModel openAiChatModel()` — OpenAI 호환 빌더, `baseUrl=http://localhost:1234/v1`, `apiKey=lm-studio`.
- `EmbeddingModel openAiEmbeddingModel()` — 동일 base URL의 임베딩 엔드포인트 사용. LM Studio에서 지원되는 임베딩 모델명을 `application.properties`에서 주입.

#### ai/config/EmbeddingStoreConfig
- `EmbeddingStore<TextSegment> neo4jEmbeddingStore(Driver driver, @Value dimension)` — `Neo4jEmbeddingStore.builder().driver(driver).dimension(d).label("Embedding").build()`.

#### config/Neo4jIndexInitializer
- `ApplicationRunner` 구현 — 앱 기동 시 제약/풀텍스트 인덱스 생성(IF NOT EXISTS).

---

## 5. 데이터 적재 파이프라인 상세

```
IngestRequest (JSON)
   │
   ▼ (Bean Validation)
Normalization: groupId trim / lowercase 매칭
   │
   ▼
IngestionLockRegistry.acquire(archId)   ← archId 단위 직렬화 (외부 메서드, TX 시작 전)
   │
   ▼  transactionTemplate.execute() 시작
Step 4-i  EdgeText 정리:
  MATCH (a:Architecture {id:$archId})-[:CONTAINS_NODE]->(n)
        <-[:DESCRIBES_EDGE]-(et:EdgeText)
  DETACH DELETE et
Step 4-ii 그래프 정리:
  MATCH (a:Architecture {id:$archId})
  OPTIONAL MATCH (a)-[:CONTAINS_NODE|CONTAINS_GROUP]->(x)
  DETACH DELETE a, x
Step 4-iii 임베딩 정리 (B1):
  embeddingStore.removeAll(metadataKey("archId").isEqualTo(archId))
  // fallback: MATCH (e:Embedding) WHERE e.archId=$archId DETACH DELETE e
Step 4-iv 그래프 MERGE:
  MERGE (a:Architecture {id})
  MERGE (g:Group {compositeId}) ← Architecture
  MERGE (n:Node {compositeId}) ← Architecture, BELONGS_TO Group
Step 4-v  엣지 MERGE:
  edgeId = sha1(archId + from + to + label)
  MERGE (from)-[r:CONNECTS_TO {edgeId:$edgeId}]->(to)
  SET r.label=..., r.description=..., r.style=...
  MERGE (et:EdgeText {compositeId})-[:DESCRIBES_EDGE]->(from)
  MERGE (et)-[:DESCRIBES_EDGE]->(to)
Step 4-vi 임베딩 적재:
  segments =
    group → TextSegment("[GROUP] label\ndescription",
                         meta{archId, kind=group, refId, label})
    node  → TextSegment("[NODE] label (type)\npath\ndescription",
                         meta{archId, kind=node, refId, label})
    edge  → TextSegment("[EDGE] fromLabel -- label --> toLabel\ndescription",
                         meta{archId, kind=edge, refId, label})
  embeddings = embeddingModel.embedAll(segments)
  embeddingStore.addAll(embeddings, segments)
   │
   ▼  transactionTemplate.execute() 커밋 (람다 종료)
IngestionLockRegistry.release(archId)   (외부 ingest()의 try-finally — 커밋 완료 후 실행)
```

**엣지 케이스 처리**
- `groupId`가 존재하지 않거나 공백 포함: `BELONGS_TO` 생략 + `missingRef=true` 설정.
- 중복된 edge(같은 from/to/label): `CONNECTS_TO`는 MERGE의 관계 매칭 키로 `label` 포함. 중복 edge는 하나로 수렴.
- 빈 description: 임베딩 대상에 포함하되 label만으로 세그먼트 구성.

---

## 6. 질의 처리 파이프라인 상세

### 6.1 Intent 분류 규칙 (초기 버전)

> 규칙은 **아래 표 순서대로 Top-down 매칭**한다. 첫 매칭 intent를 채택하며, 복수 힌트 충돌 시 상위 행이 이긴다. (예: "행위 설명"은 `EDGE_BEHAVIOR_EXPLAIN` 먼저, 그다음 `NODE_DESCRIBE`.) 모든 규칙 미매칭 시 `FALLBACK`.

| 우선순위 | Intent | 매칭 힌트 (AND/OR 명시) |
|----------|--------|--------------------------|
| 1 | `GROUP_COUNT` | ("개수" OR "몇 개" OR "count") AND "그룹" |
| 2 | `GROUP_ROLE` | "그룹" AND ("역할" OR "설명") |
| 3 | `EDGE_BEHAVIOR_EXPLAIN` | ("관련 노드 기반" AND "설명") OR ("행위 설명") |
| 4 | `EDGE_BEHAVIOR_NODES` | ("관련된 노드" OR "관련 노드") AND NOT "설명" |
| 5 | `IMPLEMENTATION_TOPIC` | "구현 방법" OR "어떻게 구현" |
| 6 | `STRUCTURE_TOPIC` | "관련된 구조" OR "관련 구조" OR ("구조" AND NOT 특정 노드 label 1개 명시) |
| 7 | `NODE_PAIR_RELATION` | "A와 B" 패턴 OR 두 개 이상 label 매칭 AND "관계" |
| 8 | `NODE_DESCRIBE` | "설명" AND 단일 label 매칭 |
| 99 | `FALLBACK` | 위 전부 미매칭 → Hybrid 검색 |

> 엔티티명 추출: 사용자 질의에서 **아키텍처도에 실제 존재하는 label**을 풀텍스트 인덱스로 식별(Lucene 이스케이프는 §6.2 참조). 매칭 label 개수가 `NODE_PAIR_RELATION`·`NODE_DESCRIBE` 판정의 결정 요소이기도 하다.

### 6.2 Retriever 전략

**Lucene 이스케이프 규약 (B4)**

풀텍스트 인덱스 호출은 Lucene 문법을 해석한다. 모든 사용자 입력은 다음 단계를 거쳐야 한다:
1. 특수문자(`+ - && || ! ( ) { } [ ] ^ " ~ * ? : \ /`) 앞에 `\\` 삽입 — Lucene `QueryParser.escape` 동등 로직. 헬퍼 유틸 `LuceneQuerySanitizer.escape(String)` 을 `service/retrieve/`에 두고 모든 풀텍스트 호출에서 **단일 경로로 통과**한다.
2. 토큰 단위 분리 후 각 토큰에 `~1` (edit distance 1) 또는 접미 `*` 붙여 fuzzy 매칭. 단, 와일드카드는 이스케이프 이후에만 덧붙인다.
3. 쿼리 파라미터는 Cypher 파라미터 바인딩(`$lucene`)으로 전달. 문자열 보간 금지.

**GraphRetriever (Cypher 중심, 풀텍스트 인덱스 사용)**
- `countNodesInGroup(archId, groupLabel)`:
  ```
  CALL db.index.fulltext.queryNodes('groupLabelFulltext', $lucene) YIELD node, score
  WITH node AS g, score                                          // score 명시 유지 (B2)
  WHERE (g)<-[:CONTAINS_GROUP]-(:Architecture {id:$archId})
  ORDER BY score DESC LIMIT 1                                    // 집계 전 단계에서 LIMIT
  MATCH (g)<-[:BELONGS_TO]-(n:Node)
  RETURN g, count(n) AS cnt
  ```
  > §3의 풀텍스트 인덱스 집합을 `groupLabelFulltext`(Group.label, Group.description), `nodeLabelFulltext`(Node.label, Node.type, Node.description), `edgeLabelFulltext`(EdgeText.label, EdgeText.description)로 확정한다.
- `groupRole(archId, groupLabel)` → 위 쿼리의 단일 `g.description` 반환.
- `describeNode(archId, nodeLabel)`:
  ```
  // Step 1: fulltext로 archId 내 가장 유사한 노드 1개 식별
  CALL db.index.fulltext.queryNodes('nodeLabelFulltext', $lucene) YIELD node, score
  WITH node AS n, score                                          // score 명시 유지 (B2)
  WHERE (n)<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
  ORDER BY score DESC LIMIT 1                                    // 집계 전 단계에서 LIMIT

  // Step 2: 단일 노드에서 관계 확장
  OPTIONAL MATCH (n)-[:BELONGS_TO]->(g:Group)
  OPTIONAL MATCH (n)-[out:CONNECTS_TO]->(m:Node)
  OPTIONAL MATCH (n)<-[in:CONNECTS_TO]-(p:Node)
  RETURN n, g, collect(DISTINCT {rel:out,to:m}) AS outgoing,
         collect(DISTINCT {rel:in, from:p}) AS incoming
  ```
- `relationBetween(archId, a, b)` → 두 label 각각을 풀텍스트로 해석 후 `shortestPath((a)-[:CONNECTS_TO*..4]-(b))` 탐색, 경로의 엣지·노드 hydrate.

**VectorRetriever**
- `findSimilarNodes(query, k)`, `findSimilarEdges(query, k)` — `EmbeddingStore.search(EmbeddingSearchRequest)`에서 `Metadata` 필터로 `archId = currentArchId AND kind = 'node'|'edge'`.
- 결과의 `refId` 목록을 **단일 배치 쿼리**로 hydrate (B4 — N+1 방지):
  ```
  MATCH (n:Node) WHERE n.compositeId IN $ids
  OPTIONAL MATCH (n)-[:BELONGS_TO]->(g:Group)
  RETURN n, g
  ```
  EdgeText 배치도 동일 패턴. refId별 개별 조회(`N+1` 왕복)는 사용하지 않는다.

**HybridRetriever**
- (1) 풀텍스트 매칭 결과 (2) 벡터 검색 결과를 score 기준 재랭킹(가중치: fulltext 0.6, vector 0.4, `graphrag.retriever.*Weight`로 튜닝).
- 중복 제거(`refId` 기준) 후 상위 K(기본 6)개 반환.

> `toLower(...) CONTAINS toLower(...)` 류의 전체 스캔 쿼리는 **사용하지 않는다** (B5). 풀텍스트 인덱스 경로만 공식 경로로 둔다.

### 6.3 Context 조립
- 검색된 엔티티를 **계층적 텍스트 블록**으로 직렬화:
  ```
  ## Architecture: ahmedkhaleel2004/gitdiagram (attempt 2)
  ### Groups
  - [G:client_presentation] Client Presentation Layer — <desc>
  ### Nodes
  - [N:nextjs_frontend] Next.js Frontend UI (Client Application, path: src/app)
      desc: ...
      groupId: client_presentation
      incoming: [api_routes_client --User Request--> nextjs_frontend]
      outgoing: [nextjs_frontend --Generation Call--> api_routes_client]
  ### Edges (behaviors)
  - [E] fastapi_backend --Check Quota/State--> state_manager
      desc: Verifies user permissions and usage limits.
  ```
- 최대 ~1200 토큰으로 제한(프롬프트 + 답변 여유 확보).

### 6.4 시스템 프롬프트 골자 (`prompts/graphrag-system.txt`)
- 역할: "너는 아키텍처 다이어그램 해설 전문가다."
- 제약: "제공된 컨텍스트에 없는 내용은 추측하지 말고 '정보 없음'이라 답한다."
- 형식: "핵심 답변 → 관련 노드/엣지 bullet → 필요 시 주의사항."
- 인용: sources의 `[N:xxx]`, `[G:xxx]`, `[E]` 태그를 그대로 답변에 인용.

---

## 7. REST API 설계

| 메서드 | 경로 | 요청 | 응답 |
|--------|------|------|------|
| POST | `/api/v1/ingest` | `IngestRequest` (스펙 JSON) | `202` `{archId, groupCount, nodeCount, edgeCount}` |
| POST | `/api/v1/query` | `{question, archId}` (archId 정책은 아래) | `200` `{answer, intent, sources[]}` |
| GET | `/api/v1/diagrams?page=&size=` | (기본 `page=0, size=20`, 최대 `size=100`) | `{ content:[{archId, username, repo, attempt, ingestedAt}], page, size, totalElements, totalPages }` |
| GET | `/api/v1/diagrams/{archId}` | - | `{architecture, groupCount, nodeCount, edgeCount}` |
| DELETE | `/api/v1/diagrams/{archId}` | - | `204` (EdgeText + 그래프 + `:Embedding` 전부 정리 후 응답 — `purgeExisting(archId)` 재사용) |

**`archId` 정책 (B6 — 단일화)**
- `QueryRequest.archId`는 **값이 생략(null/blank) 가능**하다. 생략 시 서버는 다음 규칙을 적용한다:
  1. 적재된 Architecture가 **정확히 1개**이면 그 archId를 자동 채택하고 응답에 `resolvedArchId` 필드를 포함.
  2. 그 외(0개 또는 2개 이상)에는 **HTTP 400**을 반환하고 `error.code = "ARCHID_REQUIRED"`, `error.availableArchIds`에 후보 목록을 돌려준다.
- 이 규칙은 `QueryService.resolveArchId()` 단일 지점에 구현하고, Controller 레벨에서 별도 분기하지 않는다.
- §14의 "초기엔 요청에 명시 필수" 결론은 위 정책으로 대체되었다.

### DTO 예시
- `QueryResponse`:
  ```
  {
    "answer": "...",
    "intent": "GROUP_COUNT",
    "sources": [
      {"type":"group","id":"client_presentation","label":"Client Presentation Layer","snippet":"..."},
      {"type":"node","id":"nextjs_frontend","label":"Next.js Frontend UI","snippet":"..."}
    ]
  }
  ```

---

## 8. 설정 (application.properties)

```
# 자동설정 배제 (B3 — PostgreSQL/JPA 잔존으로 인한 DataSource 자동설정 실패 방지)
spring.autoconfigure.exclude=\
  org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,\
  org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,\
  org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration

# Neo4j
spring.neo4j.uri=bolt://localhost:7687
spring.neo4j.authentication.username=neo4j
spring.neo4j.authentication.password=${NEO4J_PASSWORD:password}
spring.data.neo4j.database=neo4j

# LangChain4j / LM Studio (OpenAI 호환)
langchain4j.open-ai.chat-model.base-url=http://localhost:1234/v1
langchain4j.open-ai.chat-model.api-key=lm-studio
langchain4j.open-ai.chat-model.model-name=google/gemma-4-e4b
langchain4j.open-ai.chat-model.temperature=0.2
langchain4j.open-ai.chat-model.max-tokens=1024
langchain4j.open-ai.chat-model.timeout=60s
langchain4j.open-ai.embedding-model.base-url=http://localhost:1234/v1
langchain4j.open-ai.embedding-model.api-key=lm-studio
langchain4j.open-ai.embedding-model.model-name=${EMBEDDING_MODEL:text-embedding-nomic-embed-text-v1.5}

# App
graphrag.embedding.dimension=${EMBEDDING_DIM:768}
graphrag.retriever.topK=6
graphrag.retriever.fulltextWeight=0.6
graphrag.retriever.vectorWeight=0.4
graphrag.ingestion.lock-policy=block
graphrag.ingestion.tx-timeout=120s
graphrag.query.timeout=45s
graphrag.resilience.llm.maxRetries=2
graphrag.resilience.llm.retryBackoff=500ms
```

> Temperature를 0.2로 낮춤 (사실 기반 Q&A). 스펙 참고치(0.7)보다 보수적.

---

## 9. 의존성 (build.gradle 추가 필요)

현재 `build.gradle`에 이미 포함:
- `spring-boot-starter-webmvc`, `spring-boot-starter-data-neo4j:4.0.5`
- `langchain4j-open-ai:1.13.0`, `langchain4j-community-neo4j:1.13.0-beta23`

**추가 필요**
```
implementation 'dev.langchain4j:langchain4j:1.13.0'                       // 코어(AiServices, EmbeddingStoreContentRetriever 등)
implementation 'org.springframework.boot:spring-boot-starter-validation'
// TODO(Phase 0c): resilience4j-spring-boot3:2.2.0 은 Spring Boot 3.x 기반.
// Spring Boot 4.0.5(SF7) 호환 확인 후 추가. 비호환 시 아래 대안 사용:
//   implementation 'org.springframework.retry:spring-retry:2.0.+'
//   implementation 'org.springframework.boot:spring-boot-starter-aop'
testImplementation 'org.testcontainers:neo4j:1.20.4'
testImplementation 'org.testcontainers:junit-jupiter:1.20.4'
```

**제거 / 보류 결정**
- `runtimeOnly 'org.postgresql:postgresql'` → **제거**. 본 기능은 Neo4j 단독. 제거 불가 환경에서는 §8의 `spring.autoconfigure.exclude` 설정으로 대체한다(둘 중 하나는 반드시 적용).
- `testImplementation 'org.springframework.boot:spring-boot-starter-data-jpa-test'` → **제거**. 통합 테스트는 Testcontainers Neo4j 기반 `@SpringBootTest`로 수행한다.
- `dev.langchain4j:langchain4j-spring-boot-starter:1.13.0` → **초기 버전 사용 안 함**. Spring Boot 4.0.5(Spring Framework 7) 호환성이 스타터 측에서 검증되지 않았을 가능성이 있어, `LangChain4jConfig`에서 **수동 Bean 정의**를 공식 경로로 채택한다 (W5). Phase 1 PoC에서 호환 확인 후 Phase 5에서 재검토.

> `langchain4j-community-neo4j` 버전이 `beta23`이므로, `Neo4jEmbeddingStore`의 `removeAll(Filter)` 및 메타데이터 컬럼 이름(`e.archId` vs `e.metadata_archId` 등)은 Phase 1 PoC에서 확정한다.

---

## 10. 단계별 구현 계획 (Step-by-Step)

### Phase 0 — PoC & 환경 검증 (0.5일, 선결 조건)
0a. **LM Studio smoke test**: `/v1/models`, `/v1/chat/completions`, `/v1/embeddings`의 응답 및 임베딩 차원 확인. `graphrag.embedding.dimension` 값 확정. 엔드포인트가 없거나 차원이 예상과 다르면 즉시 블로커로 보고.
0b. **Neo4jEmbeddingStore PoC**: `langchain4j-community-neo4j:1.13.0-beta23`에서 (1) `addAll` 동작, (2) `removeAll(Filter)` 지원 여부, (3) 메타데이터 키 네이밍(`archId` vs `metadata_archId`) 확인. 결과에 따라 §5 Step 4-iii의 공식 경로를 확정.
0c. **Spring Boot 4.0.5 × LangChain4j 호환성**: 수동 Bean 정의 경로만으로 `ChatLanguageModel`/`EmbeddingModel`이 기동 가능한지 확인. 실패 시 대체안(버전 하향 또는 수정)을 Phase 1 착수 전 결정.

### Phase 1 — 인프라 & 스키마 (0.5일)
1. `build.gradle` 의존성 정리: PostgreSQL/JPA-test **제거**, `langchain4j` 코어 + `resilience4j-spring-boot3` 추가.
2. `application.properties` 작성 (프로파일: dev / test). `spring.autoconfigure.exclude`로 DataSource/JPA 자동설정 배제(B3).
3. `Neo4jIndexInitializer` 구현 — 제약 + `nodeLabelFulltext`/`groupLabelFulltext`/`edgeLabelFulltext` 풀텍스트 인덱스 생성.
4. `Architecture`, `Group`, `NodeEntity`(`@Node("Node")`), `EdgeText`, `ConnectsTo`(방향 명시) 도메인 작성.
5. 기본 Repository 인터페이스 작성(`ArchitectureRepository` 등).
6. `LuceneQuerySanitizer` + `IngestionLockRegistry` 유틸 스켈레톤 작성.

### Phase 2 — 적재 파이프라인 (1일)
6. `IngestRequest` DTO + Bean Validation.
7. `IngestionService` 구현 (idempotent MERGE / DELETE 재적재 포함).
8. `EmbeddingStoreConfig` + `LangChain4jConfig` (ChatModel, EmbeddingModel 빈).
9. 적재 시 임베딩 생성 & `Neo4jEmbeddingStore.addAll`.
10. `IngestionController` + 통합 테스트(Testcontainers Neo4j).

### Phase 3 — 검색 & 질의 (1.5일)
11. `RuleBasedQueryClassifier` 구현 + 유닛 테스트(질의 예시 9종 매핑 검증).
12. `GraphRetriever` Cypher 메서드 구현 + 유닛 테스트.
13. `VectorRetriever` 구현.
14. `HybridRetriever` 병합/재랭킹 구현.
15. `GraphRagAssistant` 인터페이스 + `AssistantConfig` + 시스템 프롬프트 파일.
16. `QueryService` 라우팅 로직 구현.
17. `QueryController` + 통합 테스트.

### Phase 4 — 다이어그램 메타 API (0.5일)
18. `GET /diagrams`, `GET /diagrams/{id}`, `DELETE /diagrams/{id}` 구현.
19. `GlobalExceptionHandler` 및 `IngestionException` 정리.

### Phase 5 — 검증 & 튜닝 (0.5일)
20. 스펙에 나열된 9개 질의 예시 각각에 대해 수동 E2E 검증.
21. 프롬프트 튜닝(응답 일관성), topK·가중치 조정.
22. 로그(INFO/DEBUG) 정리 — 적재 요약, 질의 intent, 검색 히트 수.

---

## 11. 질의 유형별 처리 매핑 (검증 체크리스트)

| 예시 질의 | Intent | Retriever | 기대 컨텍스트 |
|----------|--------|-----------|---------------|
| Client Presentation Layer 그룹의 역할 | GROUP_ROLE | GraphRetriever.groupRole | Group 노드의 description |
| Client Presentation Layer 그룹에 포함된 노드 개수 | GROUP_COUNT | GraphRetriever.countNodesInGroup | 그룹 + `count(n)` |
| Next.js Frontend UI를 설명해줘 | NODE_DESCRIBE | Hybrid (label 직접 매칭 우선) | Node + 1-hop |
| A와 B의 관계 설명 | NODE_PAIR_RELATION | GraphRetriever.relationBetween | shortestPath edges |
| diagram visualization 관련 구조 | STRUCTURE_TOPIC | VectorRetriever → 2-hop | 관련 노드 클러스터 |
| diagram visualization 구현 방법 | IMPLEMENTATION_TOPIC | Vector + path 필드 강조 | 관련 노드의 path/description |
| Verifies user permissions 행위 관련 노드 | EDGE_BEHAVIOR_NODES | Vector(EdgeText) → 양 끝 노드 | 엣지 매칭 + from/to |
| 관련 노드 기반 행위 설명 | EDGE_BEHAVIOR_EXPLAIN | Vector(EdgeText) + from/to 이웃 | 엣지 + 주변 그룹 |

---

## 12. 리스크 및 고려사항

### 기술 리스크
- **LM Studio 임베딩 차원 불일치**: 모델 변경 시 기존 벡터 인덱스와 차원이 다르면 검색 실패. 대응: `graphrag.embedding.dimension`과 실제 모델 차원이 다를 때 기동을 **fail-fast**시키는 가드를 `EmbeddingStoreConfig`에 추가. 차원 교체 마이그레이션 절차를 별도 문서화(벡터 인덱스 DROP → 재임베딩 오프라인 배치 → 인덱스 재생성).
- **langchain4j-community-neo4j 1.13.0-beta23 API 변동**: beta이므로 릴리스 노트 확인 후 Phase 0 PoC에서 구현 경로(특히 `removeAll(Filter)` 지원 여부) 확정.
- **Cypher / Lucene 인젝션 (B4 반영)**: 질의에서 추출한 label은 `$param` 바인딩으로만 Cypher에 전달. 풀텍스트 인덱스 호출은 `LuceneQuerySanitizer.escape`를 거친 문자열을 바인딩. 풀텍스트 쿼리에 사용자 원문이 직접 들어가는 경로를 PR 리뷰에서 금지.
- **한국어 질의 + 영문 label 매칭**: 임베딩 모델이 다국어일 때는 하이브리드 유지, 단일어일 때는 풀텍스트 인덱스 비중을 1.0 가까이 올리는 config 스위치(`graphrag.retriever.vectorWeight=0.0`)로 대응. "영어로 요약" 폴백은 초기 버전에서 채택하지 않음(매 질의 지연 유발).
- **그룹 개수 질의의 label 매칭 정확도**: 풀텍스트 인덱스로 매칭하되, 동점 score 2건 이상이면 가장 긴 label을 채택하고 답변 상단에 "`OO`를 지칭한 것으로 이해했습니다" 메시지 포함.
- **예시 JSON의 `"clien t_presentation"` 오탈자**: 적재 시 정규화(trim) 적용, 원본 유지용 `originalGroupId` 별도 저장 여부 검토.
- **LLM / 임베딩 호출 회복력 (W6)**: Resilience4j `Retry`(최대 2회 · 지수 백오프) + `TimeLimiter`(45s) + `CircuitBreaker`를 `ChatLanguageModel`·`EmbeddingModel` 빈 래퍼에 적용. 실패 시 `GlobalExceptionHandler`에서 `503 Service Unavailable`로 매핑.
- **분산 인덱스 생성 경쟁 (W13)**: 다중 인스턴스로 스케일 아웃 시 `IF NOT EXISTS`도 동시성 안전하지 않을 수 있음. 초기 단일 인스턴스 전제에서는 문제 없음 — 추후 확장 시 리더 인스턴스만 초기화 실행(예: `@ConditionalOnProperty graphrag.bootstrap.enabled=true`).

### 성능
- 초기엔 동기 적재. 대용량 다이어그램(수천 노드)은 배치 임베딩 호출(`embedAll`) + 200~500 단위 chunk.
- Cypher 쿼리 전부 `archId` 제약 선행 → 다중 적재 시 카디널리티 제어.

### 보안
- LLM 응답에 그래프 실제 데이터가 포함되므로 엔드포인트 인증 정책은 추후 Phase.
- Cypher 파라미터 바인딩 필수(위 언급).

### 대안 접근
- **LLM 기반 intent 분류**: 규칙 기반이 부정확할 때 fallback으로 AiServices 하나 더 도입(추후).
- **Text2Cypher**: 복잡 질의를 LLM이 직접 Cypher로 변환(추후 확장). 초기 버전에서는 공격 표면이 커 제외.
- **GraphRAG 프리셋 사용(langchain4j-community-neo4j의 Neo4jGraphRetriever)**: 가능하면 차용, API 범위 확인 후 Phase 2에서 결정.

---

## 13. 완료 기준 (Definition of Done)

### 기능 완료
- [ ] POST `/api/v1/ingest`로 예시 JSON 적재 성공(`archId` 반환).
- [ ] Neo4j Browser에서 `(:Architecture)-[:CONTAINS_NODE]->(:Node)-[:BELONGS_TO]->(:Group)` 구조와 `CONNECTS_TO` 확인.
- [ ] `Neo4jEmbeddingStore`에 group/node/edge kind 메타의 벡터 존재.
- [ ] 스펙 §질의 예시 9개 전체에 대해 `/api/v1/query` 응답이 각 Intent로 분류되고, sources가 해당 엔티티를 포함.
- [ ] 재적재(동일 archId) 시 기존 노드가 중복되지 않음.

### 비기능 완료
- [ ] Cypher 쿼리 전부 파라미터 바인딩 사용.
- [ ] 인덱스/제약은 기동 시 1회 생성(중복 실행 안전).
- [ ] 기본 에러(IngestionException, 알 수 없는 intent, LLM 타임아웃) → `GlobalExceptionHandler`에서 4xx/5xx 매핑.

### 테스트 전략

| 유형 | 도구 | 범위 |
|------|------|------|
| 유닛 | JUnit 5 | `RuleBasedQueryClassifier` 9 케이스, `HybridRetriever` 병합 로직 |
| 레포지토리/통합 | Testcontainers Neo4j | `IngestionService` idempotency, Cypher 결과 shape |
| 웹 레이어 | `@WebMvcTest` + MockMvc | 컨트롤러 입출력 검증 |
| E2E (수동) | curl/Postman | 스펙 예시 9질의 + 한국어 질의 |

### 예상 결과물
1. 신규 14~20개 자바 소스(도메인/서비스/컨트롤러/설정/DTO/예외).
2. `src/main/resources/prompts/graphrag-system.txt` 프롬프트 리소스.
3. `src/main/resources/application.properties` 설정.
4. `build.gradle` 의존성 추가.
5. 유닛/통합 테스트 코드.
6. (이 계획서) `docs/plans/2026-04-21-graphrag-system.md`.

---

## 14. 미해결 / 후속 결정 사항

- LM Studio에 로드할 **정확한 임베딩 모델명 및 차원** → Phase 0a에서 확정.
- `langchain4j-community-neo4j` 1.13.0-beta23의 `Neo4jEmbeddingStore` 라벨/속성 이름 및 `removeAll(Filter)` 지원 여부 → Phase 0b에서 확정.
- `langchain4j-spring-boot-starter` 1.13.0 ↔ Spring Boot 4.0.5 호환성 → Phase 0c에서 확정. 초기 경로는 수동 Bean.
- **`archId` 정책은 §7에서 단일화 완료** — 생략 시 유일 Architecture 자동 채택, 그 외 400.
- ChatMemory 도입 시점(후속 Phase, 단건 Q&A에서는 비활성화).
- 다중 인스턴스 스케일 아웃 시 인덱스 초기화 리더 선출 전략(W13) — 단일 인스턴스 확정 후 재검토.
