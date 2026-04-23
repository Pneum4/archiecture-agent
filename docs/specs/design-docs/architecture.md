> 최종 갱신: 2026-04-23 | 관리: spec-updater 에이전트 자동 갱신

# 시스템 아키텍처

## 기술 스택

| 계층 | 기술 | 버전 |
|------|------|------|
| 런타임 | Java | 21 |
| 프레임워크 | Spring Boot | 3.5.13 |
| 그래프 DB | Neo4j (Spring Data Neo4j) | Spring Boot BOM 관리 |
| 관계형 DB + 벡터 | PostgreSQL + pgvector | Spring Boot BOM 관리 |
| AI 프레임워크 | LangChain4j | 1.13.0 |
| LLM (추론) | gpt-5.2 via GMS API (OpenAI 호환) | - |
| 임베딩 모델 | OpenAI text-embedding-3-large | - |
| 빌드 도구 | Gradle | wrapper 관리 |

---

## 레이어 구조

```
┌─────────────────────────────────────────┐
│              Presentation Layer          │
│   @RestController / @Controller         │
└───────────────────┬─────────────────────┘
                    │
┌───────────────────▼─────────────────────┐
│               Service Layer              │
│   @Service / AiServices                 │
└──────────┬──────────────────────────────┘
           │                   │
┌──────────▼──────┐   ┌────────▼────────┐
│  Data Access    │   │   LLM / RAG     │
│  @Repository    │   │  EmbeddingStore  │
│  Neo4j / JPA    │   │  (JpaAdapter)   │
└──────┬────┬─────┘   └────────┬────────┘
       │    │                   │
┌──────▼──┐ │         ┌────────▼────────┐
│  Neo4j  │ │         │  GMS API        │
│ (Graph) │ │         │  gpt-5.2        │
└─────────┘ │         └─────────────────┘
            │
┌───────────▼─────┐
│   PostgreSQL    │
│  + pgvector     │
│ (Embeddings)    │
└─────────────────┘
```

---

## 패키지 구조

```
com.example.graphrag/
├── GraphragApplication.java        # 진입점 (@SpringBootApplication)
├── controller/                     # Presentation Layer
│   ├── IngestionController.java
│   ├── QueryController.java
│   └── DiagramController.java
├── service/                        # Business Logic Layer
│   ├── IngestionService.java
│   ├── QueryService.java
│   ├── IngestionLockRegistry.java
│   ├── classify/
│   │   ├── QueryIntent.java
│   │   └── RuleBasedQueryClassifier.java
│   └── retrieve/
│       ├── GraphRetriever.java
│       ├── VectorRetriever.java
│       ├── HybridRetriever.java
│       └── LuceneQuerySanitizer.java
├── repository/                     # Data Access Layer (Neo4j)
│   ├── ArchitectureRepository.java
│   ├── GroupRepository.java
│   ├── NodeRepository.java
│   └── GraphQueryRepository.java
├── domain/                         # Neo4j @Node 도메인 모델
│   ├── Architecture.java
│   ├── Group.java
│   ├── NodeEntity.java
│   ├── EdgeText.java
│   └── ConnectsTo.java
├── dto/                            # Request/Response DTO
│   ├── IngestRequest.java
│   ├── GraphPayload.java
│   ├── QueryRequest.java
│   ├── QueryResponse.java
│   ├── SourceRef.java
│   ├── DiagramSummary.java
│   ├── DiagramDetail.java
│   └── PagedResponse.java
├── ai/                             # LangChain4j AI 통합
│   ├── GraphRagAssistant.java      # AiServices 인터페이스
│   ├── prompt/
│   │   └── SystemPrompts.java
│   └── config/
│       ├── LangChain4jConfig.java
│       ├── AssistantConfig.java
│       └── EmbeddingStoreConfig.java
├── config/                         # Spring @Configuration
│   ├── Neo4jIndexInitializer.java
│   ├── TransactionConfig.java
│   ├── ObjectMapperConfig.java
│   └── RepositoriesConfig.java
└── exception/                      # 예외 처리
    ├── GlobalExceptionHandler.java
    └── IngestionException.java
```

---

## 데이터 흐름 (GraphRAG)

```
사용자 질의
    │
    ▼
Query Embedding (EmbeddingModel)
    │
    ▼
PostgreSQL PgVector Search (JpaEmbeddingStoreAdapter)
    │  → 유사 노드 + 그래프 관계 탐색 (Neo4j)
    ▼
Context 구성 (관련 문서 + 그래프 경로)
    │
    ▼
LLM 추론 (gpt-5.2 via GMS API)
    │
    ▼
응답 반환
```

---

## @Configuration 클래스 목록

| 클래스 | 역할 |
|--------|------|
| `LangChain4jConfig` | `ChatModel`(`OpenAiChatModel`), `EmbeddingModel` Bean (OpenAI 호환) |
| `AssistantConfig` | GraphRagAssistant AiServices Bean (`ChatModel` 주입) |
| `EmbeddingStoreConfig` | `JpaEmbeddingStoreAdapter` Bean (PostgreSQL PgVector) |
| `TransactionConfig` | TransactionTemplate Bean |
| `ObjectMapperConfig` | Jackson ObjectMapper (JavaTimeModule) Bean |
| `Neo4jIndexInitializer` | 앱 시작 시 Neo4j 제약조건·풀텍스트 인덱스 자동 생성 |
| `RepositoriesConfig` | Neo4j + JPA 저장소 패키지 분리 및 트랜잭션 매니저 연결 |

---

## 외부 의존성

| 시스템 | 주소 | 용도 |
|--------|------|------|
| Neo4j | `bolt://localhost:7687` | 그래프 데이터 + 풀텍스트 인덱스 |
| PostgreSQL + pgvector | `${PGVECTOR_URL}` | 임베딩 벡터 저장·검색 (`graphrag_embeddings` 테이블) |
| GMS API | `https://gms.ssafy.io/gmsapi/api.openai.com/v1` | LLM 추론 — gpt-5.2 (OpenAI 호환 API) |
| OpenAI API | `${OPENAI_BASE_URL}` | 임베딩 생성 — text-embedding-3-large |
