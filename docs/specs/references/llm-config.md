> 최종 갱신: 2026-04-20 | 관리: spec-updater 에이전트 자동 갱신

# LLM / AI 통합 명세

## LLM 설정

| 항목 | 값 |
|------|-----|
| 모델 | `google/gemma-4-e4b` |
| 서버 | LM Studio (OpenAI 호환 API) |
| 엔드포인트 | `http://localhost:1234/v1` |
| API Key | `lm-studio` (더미값, 로컬 서버용) |
| Temperature | 0.7 |
| Max Tokens | 2048 |
| Timeout | 60초 |
| 프레임워크 | LangChain4j `langchain4j-open-ai-spring-boot-starter` 1.13.0 |

---

## AI 서비스 인터페이스 (@AiServices)

> 현재 정의된 AiServices 인터페이스 없음. 코드 작성 후 자동 갱신됩니다.

<!-- spec-updater: @AiServices 또는 AiServices.builder() 감지 시 추가 -->
<!--
### ServiceInterfaceName

- **인터페이스**: `com.example.graphrag.ai.service.ServiceInterfaceName`
- **ChatMemory**: 활성화 여부 및 크기
- **메서드**:

| 메서드 | 설명 | SystemMessage 요약 |
|--------|------|-------------------|
| `method(String input): String` | 설명 | 프롬프트 요약 |
-->

---

## 임베딩 설정

| 항목 | 값 |
|------|-----|
| EmbeddingStore 구현체 | `Neo4jEmbeddingStore` (langchain4j-neo4j) |
| EmbeddingModel | *(설정 후 기재)* |

---

## RAG 파이프라인

> 현재 정의된 RAG 파이프라인 없음. 구현 후 자동 갱신됩니다.

```
Query
  └─ EmbeddingModel.embed(query)
       └─ Neo4jEmbeddingStore.search(embedding, maxResults)
            └─ 관련 노드 + 그래프 이웃 탐색
                 └─ Context 구성
                      └─ ChatLanguageModel.generate(systemPrompt + context + query)
                           └─ 응답
```

---

## ChatMemory

| 항목 | 값 |
|------|-----|
| 구현체 | *(설정 후 기재)* |
| 메모리 크기 | *(설정 후 기재)* |
| 저장 전략 | *(설정 후 기재)* |
