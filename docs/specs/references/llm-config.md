> 최종 갱신: 2026-04-23 | 관리: spec-updater 에이전트 자동 갱신

# LLM / AI 통합 명세

## Chat 모델 설정 (LangChain4jConfig)

| 항목 | 값 |
|------|-----|
| 모델 | `gpt-5.2` |
| 서버 | GMS API (OpenAI 호환 API) |
| 엔드포인트 | `https://gms.ssafy.io/gmsapi/api.openai.com/v1` (`${langchain4j.open-ai.chat-model.base-url}`) |
| API Key | `${langchain4j.open-ai.chat-model.api-key}` |
| Temperature | 0.2 |
| Max Tokens | 4096 (`maxCompletionTokens`) |
| Timeout | 300초 |
| 로그 | `logRequests=true`, `logResponses=true` |
| 구현체 | `OpenAiChatModel` (LangChain4j `langchain4j-open-ai` 1.13.0) |
| Bean 타입 | `ChatModel` (구 `ChatLanguageModel`에서 변경) |

> **이전 설정**: ~~LM Studio~~ (`http://localhost:1234/v1`, `google/gemma-4-e4b`) — GMS API로 교체됨

---

## 임베딩 모델 설정 (LangChain4jConfig)

| 항목 | 값 |
|------|-----|
| 모델 | `text-embedding-3-large` |
| 서버 | OpenAI API |
| 엔드포인트 | `${OPENAI_BASE_URL}` |
| API Key | `${OPENAI_API_KEY}` |
| Timeout | 60초 |
| 차원 수 | 3072 |
| 구현체 | `OpenAiEmbeddingModel` |
| Bean 타입 | `EmbeddingModel` |

---

## AI 서비스 인터페이스 (AiServices)

### GraphRagAssistant

- **인터페이스**: `com.example.graphrag.ai.GraphRagAssistant`
- **구성**: `AiServices.builder(GraphRagAssistant.class).chatModel(chatLanguageModel).build()`
- **ChatMemory**: 미사용 (stateless)
- **SystemMessage**: `classpath:prompts/graphrag-system.txt` (파일 참조)

| 메서드 | 설명 |
|--------|------|
| `ask(@V("context") String context, @UserMessage String question): String` | 컨텍스트를 시스템 프롬프트에 주입 후 LLM 답변 생성 |

---

## EmbeddingStore 설정 (EmbeddingStoreConfig)

| 항목 | 값 |
|------|-----|
| 구현체 | `JpaEmbeddingStoreAdapter` (커스텀, `com.example.graphrag.ai.embedding`) |
| 저장소 | `EmbeddingRepository` (Spring Data JPA, `jpaTransactionManager`) |
| 백엔드 | PostgreSQL + pgvector |
| 테이블 | `graphrag_embeddings` |
| 차원 수 | 3072 (`vector(3072)` 컬럼) |
| 유사도 함수 | cosine (`<=>` 연산자) |

> **이전 설정**: ~~`Neo4jEmbeddingStore`~~ (`langchain4j-community-neo4j`) — PostgreSQL PgVector로 교체됨

---

## RAG 파이프라인

```
[질의 수신] POST /api/v1/query
    │
    ▼
RuleBasedQueryClassifier.classify(question) → QueryIntent
    │
    ├─ GROUP_ROLE / GROUP_COUNT → GraphRetriever (Cypher + 풀텍스트)
    │
    ├─ NODE_DESCRIBE / NODE_PAIR_RELATION / FALLBACK → HybridRetriever
    │       ├─ 풀텍스트 검색 (nodeLabelFulltext, edgeLabelFulltext) × 가중치 0.65
    │       └─ VectorRetriever (EmbeddingModel → EmbeddingStore) × 가중치 0.35
    │
    ├─ EDGE_BEHAVIOR_* → VectorRetriever (node + edge 혼합)
    │
    ├─ STRUCTURE_TOPIC / IMPLEMENTATION_TOPIC → GraphRetriever.fullArchitectureSnapshot
    │       └─ 토큰 초과 시 VectorRetriever 폴백
    │
    ├─ HUB_NODES → GraphRetriever.findHubNodes (degree DESC)
    │
    └─ FLOW_TRACE → GraphRetriever.traceFlow (edgeLabelFulltext → CONNECTS_TO*1..6)

[컨텍스트 조립] wrapAndTruncate(context, tokenBudget)
    │  토큰 예산: 기본 6000, 대형 intent(STRUCTURE/FLOW 등) 20000
    │  근사: 4문자 ≈ 1 토큰
    ▼
GraphRagAssistant.ask(context, question)
    │  → ChatModel (GMS API, gpt-5.2)
    ▼
QueryResponse { answer, intent, sources, truncated, resolvedArchId }
```

---

## ChatMemory

미사용 — 현재 stateless 구조. 대화 이력 없이 단일 턴 응답.
