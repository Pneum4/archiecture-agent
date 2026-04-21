> 최종 갱신: 2026-04-20 | 관리: spec-updater 에이전트 자동 갱신

# 데이터 모델

## Neo4j 그래프 모델

### 노드 (@Node)

> 현재 정의된 노드 없음. 코드 작성 후 자동 갱신됩니다.

<!-- spec-updater: @Node 클래스 감지 시 아래 템플릿으로 추가 -->
<!--
## NodeName

> 패키지: com.example.graphrag.domain.node.NodeName

| 필드 | 타입 | 필수 | 설명 |
|------|------|------|------|
| id   | Long | Y | 내부 Neo4j ID |
| ... | ... | ... | ... |

### 관계 (Relationships)

| 관계 타입 | 방향 | 대상 노드 | 설명 |
|-----------|------|-----------|------|
| `[:TYPE]` | → | TargetNode | 설명 |
-->

---

### 관계 (@Relationship)

> 현재 정의된 관계 없음. 코드 작성 후 자동 갱신됩니다.

---

### 벡터 인덱스 (EmbeddingStore)

LangChain4j Neo4j EmbeddingStore를 통해 관리됩니다.

| 항목 | 값 |
|------|-----|
| 구현체 | `Neo4jEmbeddingStore` |
| 인덱스 노드 레이블 | *(설정에 따름)* |
| 임베딩 차원 | *(모델에 따름)* |
| 유사도 함수 | cosine |

---

## PostgreSQL 관계형 모델

### 엔티티 (@Entity)

> 현재 정의된 엔티티 없음. 코드 작성 후 자동 갱신됩니다.

<!-- spec-updater: @Entity 클래스 감지 시 아래 템플릿으로 추가 -->
<!--
## TableName

> 클래스: com.example.graphrag.domain.entity.ClassName
> 테이블명: table_name

| 컬럼 | 타입 | 제약 | 설명 |
|------|------|------|------|
| id   | BIGINT | PK, AUTO | 기본키 |
| ... | ... | ... | ... |
-->

---

## 데이터 소스 설정

| 소스 | 드라이버 | URL |
|------|---------|-----|
| PostgreSQL | `org.postgresql.Driver` | `jdbc:postgresql://localhost:5432/graphrag` |
| Neo4j | Spring Data Neo4j | `bolt://localhost:7687` |
