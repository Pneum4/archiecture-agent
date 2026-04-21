> 최종 갱신: 2026-04-20 | 관리: spec-updater 에이전트 자동 갱신

# 시스템 아키텍처

## 기술 스택

| 계층 | 기술 | 버전 |
|------|------|------|
| 런타임 | Java | 17 |
| 프레임워크 | Spring Boot | 4.0.5 |
| 그래프 DB | Neo4j (Spring Data Neo4j) | Spring Boot 관리 |
| 관계형 DB | PostgreSQL | - |
| AI 프레임워크 | LangChain4j | 1.13.0 |
| LLM | google/gemma-4-e4b (LM Studio) | - |
| 빌드 도구 | Gradle | 9.x |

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
│  Neo4j / JPA    │   │  ChatMemory      │
└──────────┬──────┘   └────────┬────────┘
           │                   │
┌──────────▼──────┐   ┌────────▼────────┐
│    Neo4j        │   │  LM Studio      │
│  (Graph DB)     │   │  localhost:1234  │
└─────────────────┘   └─────────────────┘
           │
┌──────────▼──────┐
│   PostgreSQL    │
│  (Relational)   │
└─────────────────┘
```

---

## 패키지 구조

```
com.example.graphrag/
├── GraphragApplication.java        # 진입점 (@SpringBootApplication)
├── controller/                     # Presentation Layer
├── service/                        # Business Logic Layer
├── repository/                     # Data Access Layer
│   ├── neo4j/                      # Neo4j 그래프 저장소
│   └── jpa/                        # PostgreSQL JPA 저장소
├── domain/                         # 도메인 모델
│   ├── node/                       # Neo4j @Node 엔티티
│   └── entity/                     # JPA @Entity
├── ai/                             # LangChain4j AI 통합
│   ├── service/                    # AiServices 인터페이스
│   └── config/                     # LLM 설정
└── config/                         # Spring @Configuration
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
Neo4j Vector Search (EmbeddingStore)
    │  → 유사 노드 + 그래프 관계 탐색
    ▼
Context 구성 (관련 문서 + 그래프 경로)
    │
    ▼
LLM 추론 (google/gemma-4-e4b via LM Studio)
    │
    ▼
응답 반환
```

---

## @Configuration 클래스 목록

| 클래스 | 역할 |
|--------|------|
| *(미구현)* | - |

---

## 외부 의존성

| 시스템 | 주소 | 용도 |
|--------|------|------|
| Neo4j | bolt://localhost:7687 | 그래프 데이터 + 벡터 인덱스 |
| PostgreSQL | localhost:5432/graphrag | 관계형 데이터 |
| LM Studio | http://localhost:1234/v1 | LLM 추론 (OpenAI 호환 API) |
