# 계획서: 임베딩 스토어를 Neo4j 벡터 인덱스에서 PostgreSQL pgvector(JPA) 로 전환

- 작성일: 2026-04-22
- 작성자: Claude (code-plan-architect 역할)
- 상태: DRAFT (adversarial-review 재검토 대기, 3차 개정)
- 변경 이력
  - v1 (2026-04-22): `langchain4j-pgvector:1.13.0-beta23` 기반 `PgVectorEmbeddingStore` 빌더 설계
  - v2 (2026-04-22): Spring Data JPA + Hibernate 6 + `com.pgvector:pgvector` 기반 네이티브 구현으로 전환, 스키마 명시
  - **v3 (2026-04-22, 본 문서): Adversarial Review(v2) BLOCKER 3건 + WARNING 9건 반영.**
    - B1: Spring Data 멀티모듈 충돌 해소 — Repository 패키지 `repository/graph`·`repository/embedding` 으로 분리 + `@EnableJpaRepositories`·`@EnableNeo4jRepositories` 명시 (§D10, §P6-3a).
    - B2: `schema.sql` + `ddl-auto=validate` 순서 오류 해소 — `ddl-auto=none` + `spring.jpa.defer-datasource-initialization=true` + 스키마 일치 통합 테스트로 전환 (§D8, §P6-2).
    - B3: 두 TransactionManager 네이밍 충돌 해소 — `Neo4jTransactionManager` 를 수동 `@Primary` 등록, `JpaTransactionManager` 이름 빈 명시, `@EnableJpaRepositories(transactionManagerRef="jpaTransactionManager")` (§D5, §P6-3a).
    - W4~W12: `@Modifying(clearAutomatically,flushAutomatically)`, `Persistable<UUID>` 채택, pgvector 파라미터 바인딩(PGobject), Filter 파서 단위 테스트, Maven 아티팩트 실존 검증, topK 하한 방어, R5 delete 시나리오 추가, NEO4J_PASSWORD fail-fast, `@Index` vs schema.sql 중복 정리 등 반영.
- 참고 계획서: `docs/plans/2026-04-21-graphrag-system.md` (Phase 0~5 완료)
- 참고 인수인계: `docs/handover/current.md`
- Phase 번호: **Phase 6**

---

## 1. 요구사항 분석 (Requirements Analysis)

### 핵심 목표
- Neo4j 자체 벡터 인덱스(`:Embedding` 노드 + `graphrag_embeddings` 벡터 인덱스) → **PostgreSQL 18 + pgvector 0.8.2** 로 이관.
- Neo4j 는 **그래프 전용**, pgvector 는 **임베딩 전용**.
- 임베딩 영속화는 **Spring Data JPA + Hibernate 6** 으로, 벡터 컬럼은 `com.pgvector` Hibernate 타입 매핑(또는 프로젝트 내 `UserType<float[]>` fallback) 사용.
- `EmbeddingStore<TextSegment>` 추상화 보존. 구현체는 커스텀 `JpaEmbeddingStoreAdapter`. `VectorRetriever`/`HybridRetriever` 는 코드 변경 0줄.

### 입력 / 출력 정의
| 항목 | 변경 전 | 변경 후 |
|------|---------|---------|
| 임베딩 쓰기 | `Neo4jEmbeddingStore.addAll` → `:Embedding` 노드 MERGE | `JpaEmbeddingStoreAdapter.addAll` → `EmbeddingRepository.saveAll(EmbeddingEntity...)` (pgvector `vector(3072)` INSERT, `Persistable.isNew()=true` 로 SELECT 회피) |
| 임베딩 검색 | Neo4j `db.index.vector.queryNodes` | `JpaEmbeddingStoreAdapter.search` → native query `embedding <=> :queryVec` (PGobject 바인딩) |
| 임베딩 삭제 | Cypher `MATCH (e:Embedding) ... DETACH DELETE` | `JpaEmbeddingStoreAdapter.removeAll(Filter)` → `deleteByArchId(archId)` (`@Modifying(clearAutomatically=true, flushAutomatically=true)`) |
| 검색 인터페이스 | `EmbeddingStore<TextSegment>` | `EmbeddingStore<TextSegment>` (동일) — VectorRetriever 무변경 |
| 스키마 관리 | Cypher `CREATE VECTOR INDEX` | `schema.sql` + `ddl-auto=none` + `defer-datasource-initialization=true` + 통합 테스트의 `information_schema` 일치 검증 |

### 제약 조건 및 가정
- **기술 스택**: Spring Boot 3.5.13, Java 21, Hibernate 6.6 (Boot BOM), LangChain4j 1.13.0.
- **신규 의존성**:
  - `org.springframework.boot:spring-boot-starter-data-jpa`
  - `org.postgresql:postgresql`
  - `com.pgvector:pgvector:0.1.6` (Hibernate 타입 미제공 시 프로젝트 내 `UserType<float[]>` fallback)
  - `org.testcontainers:postgresql:1.20.4`
- **제거 의존성**: `dev.langchain4j:langchain4j-community-neo4j:1.13.0-beta23`.
- **도입하지 않는 의존성**: `dev.langchain4j:langchain4j-pgvector`.
- **pgvector 컨테이너**: `pgvector/pgvector:0.8.2-pg18-trixie`.
- **임베딩 차원**: 3,072. 컬럼 타입 `vector(3072)`. `halfvec`/`bit` 미사용.
- **유사도**: cosine, `<=>` (cosine distance), `score = 1 - distance`.
- **DDL 정책 (v2 에서 변경)**: `ddl-auto=none` + `spring.sql.init.mode=always` + `spring.jpa.defer-datasource-initialization=true`. Hibernate validate 는 기동 순서 문제로 사용하지 않고, 대신 P6-8 통합 테스트가 `information_schema` 비교로 엔티티-스키마 일치를 검증.
- **`CREATE EXTENSION vector`**: SUPERUSER 권한 필요. Testcontainer 기본 사용자는 SUPERUSER. 운영은 DBA 사전 실행(애플리케이션 계정은 권한 불필요 — `IF NOT EXISTS` 멱등).
- **운영 단계**: `docs/handover/current.md` 기준 실운영 전. 기존 `:Embedding` 노드는 1회성 드롭.

### 예상 엣지 케이스 (v3 에서 해소 전략 포함)
| 엣지 케이스 | 해소 위치 |
|-------------|-----------|
| Hibernate 6 + com.pgvector 타입 매핑 비표준 | §R2 Plan A/B/C |
| 3,072차원 + HNSW/IVFFlat 2,000 상한 | §R4 플랫 스캔 유지, 향후 halfvec 전환 |
| Spring Data 멀티모듈 리포지토리 claim 충돌 | **§D10 + §P6-3a 패키지 분리** |
| 두 TransactionManager 네이밍 충돌 (`transactionManager` 빈 이름) | **§D5 + §P6-3a 빈 수동 재등록** |
| `schema.sql` 과 Hibernate validate 의 순서 역전 | **§D8 `ddl-auto=none` + `defer-datasource-initialization=true`** |
| DataSource 자동설정 실패(환경변수 미설정) | §R3 `${PGVECTOR_PASSWORD:?}` fail-fast |
| 차원 불일치 | 드롭-재생성 runbook (§R1) |
| `@Modifying` 벌크 DELETE 후 1차 캐시 오염 | **§D3 `clearAutomatically=true, flushAutomatically=true`** |
| UUID 수동 `@Id` + saveAll 의 숨은 SELECT N+1 | **§D2 `EmbeddingEntity implements Persistable<UUID>`** |
| 벡터 리터럴 바인딩의 30KB 문자열 오버헤드 | **§D4 PGobject(`type="vector"`) 파라미터 바인딩 우선** |
| `Filter` 가 `And(IsEqualTo, IsEqualTo)` 중첩 | **§D4 재귀 파서 + §P6-5 단위 테스트** |
| `topK` 0/음수 | §W9 `Math.max(1, req.maxResults())` 방어 |
| `delete()` 경로 Neo4j TX 실패 | **§R5 시나리오 ④ 추가** |

---

## 2. 설계 개요 (Design Overview)

### 전체 아키텍처 (변경 후)

```
                  ┌─────────────────────────────────────────┐
                  │         REST API (Spring MVC)           │
                  │  /ingest  /query  /diagrams/{id}        │
                  └───────┬───────────────────┬─────────────┘
                          │                   │
          ┌───────────────▼───────┐   ┌───────▼─────────────┐
          │  IngestionService     │   │   QueryService       │
          │  (Neo4j TM via        │   │                      │
          │   TransactionTemplate)│   │                      │
          └───────┬───────┬───────┘   └───────┬──────────────┘
                  │       │                   │
      ┌───────────▼──┐   ┌▼─────────────────────────────────┐
      │  Neo4j       │   │  EmbeddingStore<TextSegment>     │
      │  Driver      │   │   = JpaEmbeddingStoreAdapter     │
      │ (graph Repo) │   │    @Transactional(jpaTx)         │
      └──────────────┘   │         │                        │
                         │  ┌──────▼────────────────┐       │
                         │  │ EmbeddingRepository    │      │
                         │  │ (@EnableJpaRepos,      │      │
                         │  │  basePackages=         │      │
                         │  │   repository.embedding)│      │
                         │  └──────┬─────────────────┘      │
                         │         │                         │
                         │  ┌──────▼────────────────┐       │
                         │  │ pgvector (PG 18)       │      │
                         │  │ graphrag_embeddings    │      │
                         │  │ vector(3072)           │      │
                         │  └────────────────────────┘      │
                         └──────────────────────────────────┘
```

### 설계 결정

- **D1. DataSource·JPA 자동설정 활성화**
  - `spring.datasource.*` 설정 → Boot 가 HikariCP `DataSource` 자동 생성.
  - JPA AutoConfiguration 활성화.
  - 기존 `spring.autoconfigure.exclude` 주석 블록 제거.
  - `PGVECTOR_PASSWORD` 는 `${PGVECTOR_PASSWORD:?...}` 로 fail-fast.

- **D2. JPA Entity — `EmbeddingEntity`** *(W5 반영)*
  - 테이블 `graphrag_embeddings` (§3.3).
  - 필드: `id(UUID)`, `archId`, `kind`, `refId`, `label`, `content`, `embedding(float[])`, `createdAt`.
  - archId/kind/refId 를 **1급 컬럼**으로 승격(B-Tree 인덱스 적중, JSONB 경로 함수 회피).
  - **`implements Persistable<UUID>`** — `isNew()` 로 `@Transient boolean newEntity = true` 반환 → `saveAll` 이 `persist` 로 분기, 존재 여부 확인용 SELECT 제거.
  - `embedding` 매핑은 §R2 의 Plan A(`@Type(com.pgvector.hibernate.PGvectorType.class)`) 우선, 미호환 시 Plan B(`UserType<float[]>`).
  - **`@Index` 어노테이션은 생성하지 않는다**(W12). 인덱스 단일 정답 소스는 `schema.sql`. Entity 파일에는 "인덱스는 schema.sql 참조" 주석만.

- **D3. Repository — `EmbeddingRepository`** *(W4 반영)*
  - 위치: `com.example.graphrag.repository.embedding.EmbeddingRepository` *(D10, B1)*.
  - `JpaRepository<EmbeddingEntity, UUID>` 확장.
  - `deleteByArchId(String archId)`:
    ```java
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from EmbeddingEntity e where e.archId = :archId")
    int deleteByArchId(@Param("archId") String archId);
    ```
  - `searchByCosine(archId, kind, queryVec, topK)`: `@Query(nativeQuery=true)`. 파라미터 `queryVec` 는 **`PGobject(type="vector")` 로 바인딩**(D4/W6). 반환은 인터페이스 프로젝션 `EmbeddingSearchRow`.

- **D4. 커스텀 어댑터 — `JpaEmbeddingStoreAdapter`** *(W6, W7, W9 반영)*
  - 위치: `com.example.graphrag.ai.embedding.JpaEmbeddingStoreAdapter`.
  - `addAll(List<Embedding>, List<TextSegment>)`: metadata 에서 archId/kind/refId/label 추출 후 `EmbeddingEntity` 변환 → `repo.saveAll`. `@Transactional(transactionManager = "jpaTransactionManager")`.
  - `search(EmbeddingSearchRequest)`: **`parseEqualFilters(Filter)`** 로 `archId`·`kind` 추출. 필터 파서는 다음 구조를 재귀로 수용:
    - `IsEqualTo("archId", ...)`
    - `IsEqualTo("kind", ...)`
    - `And(IsEqualTo, IsEqualTo)` (및 중첩 `And`)
    - 그 외 타입(`Or`, `Not`, `IsIn`, ...) → `UnsupportedOperationException`.
  - `topK = Math.max(1, Math.min(req.maxResults(), 1000))` — 0/음수 방어 + 상한 설정(W9).
  - `queryVec` 파라미터: `PGvectorParameter` 유틸이 `float[]` → `PGobject(type="vector", value="[...]")` 로 변환. 30KB 문자열 바인딩 대비 파싱 오버헤드 측정 후 Plan B 로 `CAST(?::text AS vector)` fallback 유지(W6).
  - `removeAll(Filter)`: archId 추출 후 `repo.deleteByArchId`. archId 없음 → 예외.
  - 나머지 `EmbeddingStore` 메서드는 `UnsupportedOperationException`.

- **D5. TransactionManager 명시 재등록** *(B3 반영)*
  - **이름 충돌 방지를 위해 두 TM 빈을 직접 정의**한다. 현 `src/main/java/com/example/graphrag/config/TransactionConfig.java` 를 수정:
    ```java
    @Configuration
    public class TransactionConfig {

        @Bean
        @Primary
        public Neo4jTransactionManager neo4jTransactionManager(Driver driver,
                                                               DatabaseSelectionProvider dbProvider) {
            return new Neo4jTransactionManager(driver, dbProvider);
        }

        @Bean
        public JpaTransactionManager jpaTransactionManager(EntityManagerFactory emf) {
            return new JpaTransactionManager(emf);
        }

        @Bean
        public TransactionTemplate transactionTemplate(
                @Qualifier("neo4jTransactionManager") PlatformTransactionManager tm) {
            return new TransactionTemplate(tm);
        }
    }
    ```
  - `neo4jTransactionManager` 가 `@Primary` — 기존 `TransactionTemplate`(Cypher 경로) 의 기본 TM 로 유지.
  - `JpaEmbeddingStoreAdapter` 의 `@Transactional(transactionManager = "jpaTransactionManager")` 로 JPA 경로 격리.
  - Spring Boot 자동설정의 `@ConditionalOnMissingBean` 덕에 수동 빈이 우선 적용되어 `transactionManager` 이름 중복 등록이 발생하지 않는다.

- **D6. Neo4j 벡터 인덱스 제거**
  - `Neo4jIndexInitializer.createVectorIndex()` 및 호출 삭제. 제약·풀텍스트 3종 유지. `:Embedding` 잔존 노드는 운영 첫 배포 직전 수동 정리(§R1).

- **D7. 일관성 — 실행 순서와 보상**
  - `ingest(archId, ...)`: lock → `embeddingStore.removeAll` → Neo4j TX(`purgeGraphOnly + persistGraph + precomputeDegrees`) → `persistEmbeddings`(`embeddingStore.addAll`) → catch 보상 removeAll (`addSuppressed`) → finally release.
  - `delete(archId)`: `embeddingStore.removeAll` → Neo4j TX(`purgeGraphOnly`) → 실패 시 §R5 시나리오 ④ 참조.

- **D8. 스키마 관리 — `ddl-auto=none` + deferred init** *(B2 반영)*
  - 운영/개발/테스트 전 환경: `spring.jpa.hibernate.ddl-auto=none`.
  - `spring.sql.init.mode=always`, `spring.jpa.defer-datasource-initialization=true` 조합 — JPA `EntityManagerFactory` 초기화 **후** `schema.sql` 이 실행되어 기동 순서 문제 회피.
  - **Hibernate `validate` 는 사용하지 않는다**. 대신 통합 테스트 `schemaMatchesEntity()` 가 `information_schema.columns` 와 Entity 를 비교(P6-8).
  - Flyway/Liquibase 는 별도 Phase.
  - Testcontainer 도 동일 조합. `@BeforeAll` 의 `CREATE EXTENSION IF NOT EXISTS vector` 는 Testcontainer 기동 직후 1회(스키마 sql 전에) 실행.

- **D9. Spring 표준 프로퍼티 사용**
  - `spring.datasource.*` + `spring.jpa.*` 채택. `graphrag.pgvector.*` 커스텀 네임스페이스 미도입.

- **D10. Spring Data 멀티모듈 패키지 격리** *(B1 신규)*
  - `com.example.graphrag.repository` 아래에 Neo4j 와 JPA 리포지토리가 혼재하면 Spring Data 가 strict module assignment 진입 시 claim 충돌 가능.
  - **패키지 재배치**:
    - Neo4j 리포지토리 4종 → `com.example.graphrag.repository.graph.{ArchitectureRepository, GroupRepository, NodeRepository, GraphQueryRepository}`
    - JPA 리포지토리 1종(신규) → `com.example.graphrag.repository.embedding.EmbeddingRepository`
  - **구성 파일 신규**: `com.example.graphrag.config.RepositoriesConfig`
    ```java
    @Configuration
    @EnableNeo4jRepositories(basePackages = "com.example.graphrag.repository.graph")
    @EnableJpaRepositories(
        basePackages = "com.example.graphrag.repository.embedding",
        transactionManagerRef = "jpaTransactionManager",
        entityManagerFactoryRef = "entityManagerFactory"
    )
    public class RepositoriesConfig { }
    ```
  - `GraphragApplication` 의 `@SpringBootApplication` 은 그대로 둔다(루트 스캔 유지). `RepositoriesConfig` 가 Repository 스캔 범위를 각 모듈에 **명시적으로** 할당.
  - 리포지토리 이동으로 영향 받는 import 경로: `IngestionService`, `QueryService`, `GraphRetriever` 및 테스트 — P6-3a 에 전부 포함.

### 사용 패턴 / 라이브러리
- `org.springframework.boot:spring-boot-starter-data-jpa` — Hibernate 6.6, JPA 3.1, HikariCP
- `com.pgvector:pgvector:0.1.6` — PGvector 타입 (+ Hibernate 통합, R2 에서 실존 검증)
- `org.postgresql:postgresql` — JDBC 드라이버, `PGobject` 바인딩 경로
- `org.testcontainers:postgresql:1.20.4`
- 기존 유지: `spring-boot-starter-data-neo4j`, `langchain4j`, `langchain4j-open-ai`, `resilience4j-spring-boot3`

---

## 3. 컴포넌트 / 모듈 구조

### 3.1 변경 대상 파일 매트릭스

| 파일 경로 | 변경 유형 | 요약 |
|-----------|-----------|------|
| `build.gradle` | 수정 | `langchain4j-community-neo4j` 제거; `starter-data-jpa`, `postgresql`, `com.pgvector:pgvector:0.1.6`, `testcontainers-postgresql` 추가 |
| `src/main/resources/application.properties` | 수정 | `spring.datasource.*`, `spring.jpa.*`, `spring.sql.init.*`, `spring.jpa.defer-datasource-initialization=true` 추가. `ddl-auto=none`. `NEO4J_PASSWORD` 도 `${NEO4J_PASSWORD:?...}` 로 fail-fast (W11) |
| `src/main/resources/schema.sql` | **신규** | pgvector 확장 + `graphrag_embeddings` 테이블 + 인덱스 (§3.3) |
| `src/main/java/com/example/graphrag/domain/embedding/EmbeddingEntity.java` | **신규** | JPA Entity, `vector(3072)`, `Persistable<UUID>` 구현 |
| `src/main/java/com/example/graphrag/repository/embedding/EmbeddingRepository.java` | **신규** | `JpaRepository` + native vector search + `@Modifying(clearAutomatically, flushAutomatically)` bulk delete |
| `src/main/java/com/example/graphrag/repository/graph/ArchitectureRepository.java` | 이동 (구: `repository/`) | D10 패키지 재배치 |
| `src/main/java/com/example/graphrag/repository/graph/GroupRepository.java` | 이동 | D10 |
| `src/main/java/com/example/graphrag/repository/graph/NodeRepository.java` | 이동 | D10 |
| `src/main/java/com/example/graphrag/repository/graph/GraphQueryRepository.java` | 이동 | D10 |
| `src/main/java/com/example/graphrag/config/RepositoriesConfig.java` | **신규** | `@EnableJpaRepositories` + `@EnableNeo4jRepositories` 패키지 분리 |
| `src/main/java/com/example/graphrag/config/TransactionConfig.java` | 수정 | `Neo4jTransactionManager @Primary` + `JpaTransactionManager` 명시 빈 + `TransactionTemplate` 재연결 |
| `src/main/java/com/example/graphrag/ai/embedding/JpaEmbeddingStoreAdapter.java` | **신규** | `EmbeddingStore<TextSegment>` 구현. PGobject 바인딩. Filter 파서. topK 방어 |
| `src/main/java/com/example/graphrag/ai/config/EmbeddingStoreConfig.java` | 전면 재작성 | 어댑터를 빈으로 노출 |
| `src/main/java/com/example/graphrag/config/Neo4jIndexInitializer.java` | 축소 | `createVectorIndex` 제거 |
| `src/main/java/com/example/graphrag/service/IngestionService.java` | 수정 | `purgeExisting` Step iii 제거, TX 경계 재설계, 보상 로직 (`addSuppressed`), import 경로 갱신(`repository.graph.*`) |
| `src/main/java/com/example/graphrag/service/QueryService.java` | import 수정 | `repository.graph.*` 이동 반영 |
| `src/main/java/com/example/graphrag/service/retrieve/GraphRetriever.java` | import 수정 | 동일 |
| `src/main/java/com/example/graphrag/service/retrieve/VectorRetriever.java` | **변경 없음** | `EmbeddingStore<TextSegment>` 타입 주입만 확인 |
| `src/test/java/com/example/graphrag/service/IngestionServiceIntegrationTest.java` | 수정 | pgvector Testcontainer, `@DynamicPropertySource`, `information_schema` 스키마 일치 assert, 보상 테스트, import 갱신 |
| `src/test/java/com/example/graphrag/ai/embedding/JpaEmbeddingStoreAdapterTest.java` | **신규** | Filter 파서 단위 테스트(W7) |
| `src/test/java/com/example/graphrag/support/AbstractGraphRagIntegrationTest.java` | **신규** | Neo4j + pgvector Testcontainer 공통 베이스 |

### 3.2 인터페이스 정의 (의사코드)

#### 3.2.1 `EmbeddingEntity`
```java
package com.example.graphrag.domain.embedding;

@Entity
@Table(name = "graphrag_embeddings")
// @Index 는 생성하지 않는다. 인덱스 정답 소스는 src/main/resources/schema.sql.
@Getter @Setter @NoArgsConstructor
public class EmbeddingEntity implements Persistable<UUID> {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "arch_id", nullable = false, length = 255)
    private String archId;

    @Column(nullable = false, length = 32)
    private String kind;  // group | node | edge

    @Column(name = "ref_id", nullable = false, length = 512)
    private String refId;

    @Column(length = 512)
    private String label;

    @Column(columnDefinition = "text", nullable = false)
    private String content;

    // Plan A: com.pgvector:pgvector:0.1.6 제공 타입.
    // Plan B: 라이브러리 타입 미제공 시 프로젝트 내 PgVectorUserType 으로 교체(§R2).
    @Type(com.pgvector.hibernate.PGvectorType.class)
    @Column(columnDefinition = "vector(3072)", nullable = false)
    private float[] embedding;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Transient
    private boolean newEntity = true;

    @Override public UUID getId() { return id; }
    @Override public boolean isNew() { return newEntity; }

    @PostLoad @PostPersist
    void markNotNew() { this.newEntity = false; }
}
```

#### 3.2.2 `EmbeddingRepository`
```java
package com.example.graphrag.repository.embedding;

public interface EmbeddingRepository extends JpaRepository<EmbeddingEntity, UUID> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from EmbeddingEntity e where e.archId = :archId")
    int deleteByArchId(@Param("archId") String archId);

    @Query(value = """
        SELECT id           AS id,
               arch_id      AS archId,
               kind         AS kind,
               ref_id       AS refId,
               label        AS label,
               content      AS content,
               1 - (embedding <=> :queryVec) AS score
          FROM graphrag_embeddings
         WHERE arch_id = :archId
           AND kind    = :kind
         ORDER BY embedding <=> :queryVec
         LIMIT :topK
        """, nativeQuery = true)
    List<EmbeddingSearchRow> searchByCosine(@Param("archId") String archId,
                                            @Param("kind") String kind,
                                            @Param("queryVec") Object queryVec,   // PGobject("vector")
                                            @Param("topK") int topK);

    interface EmbeddingSearchRow {
        UUID getId();
        String getArchId();
        String getKind();
        String getRefId();
        String getLabel();
        String getContent();
        double getScore();
    }
}
```
- `queryVec` 은 `Object` 로 받아 `PGobject(type="vector", value="[…]")` 를 직접 바인딩(W6). PG JDBC 가 서버 측에서 vector 로 해석.
- Plan B(텍스트 캐스팅) 는 주석으로만 유지: `1 - (embedding <=> CAST(:queryVec AS vector))`.

#### 3.2.3 `JpaEmbeddingStoreAdapter`
```java
package com.example.graphrag.ai.embedding;

@Component
@RequiredArgsConstructor
public class JpaEmbeddingStoreAdapter implements EmbeddingStore<TextSegment> {

    private final EmbeddingRepository repo;

    @Override
    @Transactional(transactionManager = "jpaTransactionManager")
    public List<String> addAll(List<Embedding> embeddings, List<TextSegment> segments) {
        if (embeddings.size() != segments.size()) {
            throw new IllegalArgumentException("embeddings/segments size mismatch");
        }
        Instant now = Instant.now();
        List<EmbeddingEntity> entities = new ArrayList<>(segments.size());
        for (int i = 0; i < segments.size(); i++) {
            TextSegment seg = segments.get(i);
            Metadata md = seg.metadata();
            EmbeddingEntity e = new EmbeddingEntity();
            e.setId(UUID.randomUUID());
            e.setArchId(md.getString("archId"));
            e.setKind(md.getString("kind"));
            e.setRefId(md.getString("refId"));
            e.setLabel(md.getString("label"));
            e.setContent(seg.text());
            e.setEmbedding(embeddings.get(i).vector());
            e.setCreatedAt(now);
            entities.add(e);
        }
        repo.saveAll(entities);  // isNew()=true → persist (SELECT 회피)
        return entities.stream().map(x -> x.getId().toString()).toList();
    }

    @Override
    public EmbeddingSearchResult<TextSegment> search(EmbeddingSearchRequest req) {
        FilterKeys keys = parseEqualFilters(req.filter());
        if (keys.archId() == null || keys.kind() == null) {
            throw new UnsupportedOperationException("search requires And(archId, kind) IsEqualTo filters");
        }
        int topK = Math.max(1, Math.min(req.maxResults(), 1000));
        Object queryVec = toPgVector(req.queryEmbedding().vector());
        List<EmbeddingSearchRow> rows = repo.searchByCosine(keys.archId(), keys.kind(), queryVec, topK);
        List<EmbeddingMatch<TextSegment>> matches = rows.stream()
            .map(r -> new EmbeddingMatch<>(
                r.getScore(),
                r.getId().toString(),
                null,
                TextSegment.from(r.getContent(), Metadata.from(Map.of(
                    "archId", r.getArchId(),
                    "kind",   r.getKind(),
                    "refId",  r.getRefId(),
                    "label",  r.getLabel() == null ? "" : r.getLabel()
                )))
            )).toList();
        return new EmbeddingSearchResult<>(matches);
    }

    @Override
    @Transactional(transactionManager = "jpaTransactionManager")
    public void removeAll(Filter filter) {
        FilterKeys keys = parseEqualFilters(filter);
        if (keys.archId() == null) {
            throw new UnsupportedOperationException("removeAll requires IsEqualTo(\"archId\", ...)");
        }
        repo.deleteByArchId(keys.archId());
    }

    /** Filter 파서: IsEqualTo("archId")·IsEqualTo("kind") 및 그 And 조합만 수용. */
    static FilterKeys parseEqualFilters(Filter filter) {
        String archId = null, kind = null;
        Deque<Filter> stack = new ArrayDeque<>();
        if (filter != null) stack.push(filter);
        while (!stack.isEmpty()) {
            Filter f = stack.pop();
            if (f instanceof And and) {
                stack.push(and.left()); stack.push(and.right());
            } else if (f instanceof IsEqualTo eq) {
                switch (eq.key()) {
                    case "archId" -> archId = String.valueOf(eq.comparisonValue());
                    case "kind"   -> kind   = String.valueOf(eq.comparisonValue());
                    default -> throw new UnsupportedOperationException("unsupported key: " + eq.key());
                }
            } else {
                throw new UnsupportedOperationException("unsupported filter: " + f.getClass().getSimpleName());
            }
        }
        return new FilterKeys(archId, kind);
    }

    /** float[] → org.postgresql.util.PGobject(type="vector"). */
    static Object toPgVector(float[] vec) {
        StringBuilder sb = new StringBuilder(vec.length * 8).append('[');
        for (int i = 0; i < vec.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(vec[i]);
        }
        sb.append(']');
        try {
            PGobject o = new PGobject();
            o.setType("vector");
            o.setValue(sb.toString());
            return o;
        } catch (SQLException ex) {
            throw new IllegalStateException("PGobject setValue failed", ex);
        }
    }

    // add/addMany/remove(id)/removeAll(Collection<String>) — 현 호출부 미사용: UnsupportedOperationException

    record FilterKeys(String archId, String kind) {}
}
```

#### 3.2.4 `EmbeddingStoreConfig`
```java
@Configuration
public class EmbeddingStoreConfig {

    @Bean
    public EmbeddingStore<TextSegment> embeddingStore(JpaEmbeddingStoreAdapter adapter) {
        return adapter;
    }
}
```
- `neo4jEmbeddingStore` 빈 이름은 폐기. grep 결과 0건 확인 필수.

#### 3.2.5 `TransactionConfig` (수정 후, 요약)
§D5 스니펫 참조. `Neo4jTransactionManager @Primary` + `JpaTransactionManager` + `TransactionTemplate(@Qualifier Neo4j)` 3빈.

#### 3.2.6 `RepositoriesConfig` (신규)
§D10 스니펫 참조. `@EnableJpaRepositories(basePackages="...embedding", transactionManagerRef="jpaTransactionManager")` + `@EnableNeo4jRepositories(basePackages="...graph")`.

#### 3.2.7 `IngestionService.ingest()` 의사흐름
```
lock.acquire(archId)
try {
    embeddingStore.removeAll(isEqualTo("archId", archId));                    // JPA TX
    transactionTemplate.execute(status -> {                                   // Neo4j TX
        purgeGraphOnly(archId);
        persistGraph(archId, req);
        precomputeDegrees(archId);
        return null;
    });
    persistEmbeddings(archId, req);                                           // embeddingStore.addAll (JPA TX)
} catch (Exception e) {
    try { embeddingStore.removeAll(isEqualTo("archId", archId)); }
    catch (Exception ce) { e.addSuppressed(ce); }
    throw new IngestionException("Ingestion failed for archId=" + archId, e);
} finally {
    lock.release(archId);
}
```

### 3.3 pgvector 스키마 (`src/main/resources/schema.sql`)

```sql
-- =====================================================================
-- GraphRAG pgvector schema (Phase 6)
-- - PostgreSQL 18 + pgvector 0.8.2
-- - 애플리케이션: ddl-auto=none + spring.sql.init.mode=always
--                + spring.jpa.defer-datasource-initialization=true
-- - 인덱스/컬럼의 단일 정답 소스. EmbeddingEntity 는 @Index 미선언.
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS graphrag_embeddings (
    id           uuid          PRIMARY KEY,
    arch_id      varchar(255)  NOT NULL,
    kind         varchar(32)   NOT NULL,     -- 'group' | 'node' | 'edge'
    ref_id       varchar(512)  NOT NULL,
    label        varchar(512),
    content      text          NOT NULL,
    embedding    vector(3072)  NOT NULL,
    created_at   timestamptz   NOT NULL DEFAULT now()
);

-- archId + kind: 검색·삭제 경로 모두의 첫 필터.
CREATE INDEX IF NOT EXISTS idx_embedding_arch_kind
    ON graphrag_embeddings (arch_id, kind);

-- refId: 디버그·하이드레이션 역방향 조회.
CREATE INDEX IF NOT EXISTS idx_embedding_ref_id
    ON graphrag_embeddings (ref_id);

-- 참고: vector 컬럼의 HNSW/IVFFlat 은 vector(2000) 상한 때문에 3072차원에서
-- 직접 생성 불가. 초기에는 archId 필터로 후보를 축소 후 플랫 스캔(<=>) 으로 Top-K.
-- 향후 halfvec(3072) + HNSW 전환은 별도 Phase.
```

---

## 4. 단계별 구현 계획 (Phase 6)

> Task ID 규약: `P6-*`. 각 Task `files` / `dependencies` / `status(pending)` 포함. **v3 에서 P6-2a, P6-3a 신설.**

### Phase 6. JPA + pgvector 임베딩 스토어 전환 — 예상 1.5~2일

- [ ] **P6-1. `build.gradle` 의존성 교체**
  - files: `build.gradle`
  - dependencies: 없음
  - 작업:
    - 제거: `implementation 'dev.langchain4j:langchain4j-community-neo4j:1.13.0-beta23'`
    - 추가: `spring-boot-starter-data-jpa`, `org.postgresql:postgresql`, `com.pgvector:pgvector:0.1.6`, `testImplementation 'org.testcontainers:postgresql:1.20.4'`
  - **완료 기준 (W8 반영)**:
    - `./gradlew dependencies --configuration compileClasspath` 에서 Hibernate 6.x·pgvector 0.1.6·postgresql 드라이버 확인.
    - Maven Central 아티팩트 실존 검증: `com.pgvector:pgvector:0.1.6` 가 다운로드되며, JAR 내부에 `com/pgvector/hibernate/PGvectorType.class` 가 존재하는지 `jar tf ~/.gradle/caches/.../pgvector-0.1.6.jar | grep hibernate` 로 확인. 부재 시 §R2 Plan B 로 전환하고 본 계획의 §D2·§3.2.1 에 "PgVectorUserType" 적용 후 P6-3 에 관련 파일 추가.

- [ ] **P6-2. `application.properties` 재구성** *(B2 반영)*
  - files: `src/main/resources/application.properties`
  - dependencies: `P6-1`
  - 작업:
    - `spring.autoconfigure.exclude` 주석 블록 제거.
    - 추가 키:
      ```
      spring.datasource.url=${PGVECTOR_URL:jdbc:postgresql://localhost:5432/graphrag}
      spring.datasource.username=${PGVECTOR_USER:graphrag}
      spring.datasource.password=${PGVECTOR_PASSWORD:?PGVECTOR_PASSWORD must be set}
      spring.datasource.hikari.maximum-pool-size=8
      spring.datasource.hikari.minimum-idle=1
      spring.datasource.hikari.connection-timeout=10000

      spring.jpa.hibernate.ddl-auto=none
      spring.jpa.defer-datasource-initialization=true
      spring.jpa.open-in-view=false
      spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect
      spring.jpa.properties.hibernate.jdbc.batch_size=50
      spring.jpa.properties.hibernate.order_inserts=true

      spring.sql.init.mode=always
      spring.sql.init.continue-on-error=false
      ```
    - **W11**: `spring.neo4j.authentication.password=${NEO4J_PASSWORD:?NEO4J_PASSWORD must be set}` 로 fail-fast 강화.
    - `graphrag.embedding.dimension=3072`·`graphrag.embedding.similarity=cosine` 유지.
    - 테스트 오버라이드는 `@DynamicPropertySource` (P6-8).
  - 완료 기준: 스키마 파일 도입(P6-4) 이전에도 `./gradlew compileJava` 통과. 실제 기동 검증은 P6-4 이후.

- [ ] **P6-2a. Neo4j 리포지토리 패키지 재배치 + `RepositoriesConfig` 작성** *(B1 신규)*
  - files:
    - `src/main/java/com/example/graphrag/repository/graph/ArchitectureRepository.java` *(이동)*
    - `src/main/java/com/example/graphrag/repository/graph/GroupRepository.java` *(이동)*
    - `src/main/java/com/example/graphrag/repository/graph/NodeRepository.java` *(이동)*
    - `src/main/java/com/example/graphrag/repository/graph/GraphQueryRepository.java` *(이동)*
    - `src/main/java/com/example/graphrag/config/RepositoriesConfig.java` *(신규)*
    - `src/main/java/com/example/graphrag/service/IngestionService.java` *(import 수정)*
    - `src/main/java/com/example/graphrag/service/QueryService.java` *(import 수정)*
    - `src/main/java/com/example/graphrag/service/retrieve/GraphRetriever.java` *(import 수정)*
    - 기타 Controller 및 테스트의 import 갱신
  - dependencies: `P6-1`
  - 작업:
    - 4 개의 Neo4j 리포지토리를 `com.example.graphrag.repository.graph` 패키지로 이동(파일 내용 변경 없음, `package` 선언만 수정).
    - `RepositoriesConfig` 에 `@EnableNeo4jRepositories(basePackages="com.example.graphrag.repository.graph")` + `@EnableJpaRepositories(basePackages="com.example.graphrag.repository.embedding", transactionManagerRef="jpaTransactionManager")` 선언.
    - 모든 참조부의 import 경로를 `com.example.graphrag.repository.graph.*` 로 갱신. `grep -rn "com.example.graphrag.repository\."` 로 잔존 0건 확인.
  - 완료 기준: `./gradlew compileJava testClasses` 통과. (이 시점에는 JPA 리포지토리가 아직 없어 `repository.embedding` 패키지가 빈 디렉토리여도 `@EnableJpaRepositories` 는 0개 후보로 무해).

- [ ] **P6-3. JPA Entity + `EmbeddingRepository` 작성**
  - files:
    - `src/main/java/com/example/graphrag/domain/embedding/EmbeddingEntity.java` *(신규)*
    - `src/main/java/com/example/graphrag/repository/embedding/EmbeddingRepository.java` *(신규)*
    - (조건부) `src/main/java/com/example/graphrag/domain/embedding/PgVectorUserType.java` *(P6-1 결과 Plan B 필요 시)*
  - dependencies: `P6-1`, `P6-2a`
  - 작업:
    - §3.2.1 대로 `EmbeddingEntity` 작성. `implements Persistable<UUID>` + `@Transient boolean newEntity` + `markNotNew()` 훅 포함. `@Index` 금지.
    - §3.2.2 대로 `EmbeddingRepository` 작성. `@Modifying(clearAutomatically=true, flushAutomatically=true)` 와 PGobject 바인딩 경로를 준수.
    - P6-1 에서 `com.pgvector.hibernate.PGvectorType` 부재로 확정되면 Plan B:
      - `@Type(PgVectorUserType.class)` + `UserType<float[]>` 자체 구현(`nullSafeSet` → `PGobject("vector", "[…]")`, `nullSafeGet` → PGobject.getValue 파싱).
  - 완료 기준: 컴파일 통과. `ApplicationContext` 로드는 P6-3a + P6-4 + P6-5 이후 P6-8 테스트에서 검증.

- [ ] **P6-3a. `TransactionConfig` 수정 (TM 명시 등록)** *(B3 신규)*
  - files: `src/main/java/com/example/graphrag/config/TransactionConfig.java`
  - dependencies: `P6-3`
  - 작업:
    - 기존 파일 내용을 §D5 / §3.2.5 스니펫으로 교체:
      - `@Bean @Primary public Neo4jTransactionManager neo4jTransactionManager(Driver, DatabaseSelectionProvider)`
      - `@Bean public JpaTransactionManager jpaTransactionManager(EntityManagerFactory)`
      - `@Bean public TransactionTemplate transactionTemplate(@Qualifier("neo4jTransactionManager") PlatformTransactionManager)`
    - Spring Boot 자동설정의 `@ConditionalOnMissingBean` 덕분에 수동 빈이 우선. 로그에서 "Overriding bean definition" 경고 부재 확인.
  - 검증 항목:
    - 기동 로그에 `neo4jTransactionManager`, `jpaTransactionManager`, `transactionTemplate` 세 빈 이름 확인.
    - `transactionManager` 라는 이름의 빈은 하나만 존재(Neo4j 자동설정은 `@ConditionalOnMissingBean` 로 노출 안 됨).
  - 완료 기준: 컴파일 통과. P6-5~P6-8 기동 검증 시 충돌 없음.

- [ ] **P6-4. `schema.sql` 작성**
  - files: `src/main/resources/schema.sql`
  - dependencies: `P6-1`, `P6-3`
  - 작업: §3.3 그대로 작성. 주석 유지.
  - 검증 항목:
    - 로컬 `pgvector/pgvector:0.8.2-pg18-trixie` 컨테이너에 psql 수동 실행 성공.
    - `ddl-auto=none` + `defer-datasource-initialization=true` 조합에서 `./gradlew bootRun` 기동 시 `graphrag_embeddings` 테이블이 생성되고 애플리케이션이 예외 없이 기동.
  - 완료 기준: 위 검증 2건 PASS.

- [ ] **P6-5. `JpaEmbeddingStoreAdapter` + `EmbeddingStoreConfig` 작성**
  - files:
    - `src/main/java/com/example/graphrag/ai/embedding/JpaEmbeddingStoreAdapter.java` *(신규)*
    - `src/main/java/com/example/graphrag/ai/config/EmbeddingStoreConfig.java` *(재작성)*
    - `src/test/java/com/example/graphrag/ai/embedding/JpaEmbeddingStoreAdapterTest.java` *(신규, W7)*
  - dependencies: `P6-3`, `P6-3a`, `P6-4`
  - 작업:
    - §3.2.3 대로 어댑터 구현. `parseEqualFilters` · `toPgVector` · topK 방어 포함.
    - §3.2.4 대로 `EmbeddingStoreConfig` 재작성. `Neo4jEmbeddingStore` import 제거.
    - **단위 테스트(W7)**: `JpaEmbeddingStoreAdapterTest`:
      - `parseEqualFilters(IsEqualTo("archId", "a"))` → archId 추출, kind null.
      - `parseEqualFilters(And(IsEqualTo("archId","a"), IsEqualTo("kind","node")))` → 둘 다 추출.
      - 중첩 And (`And(And(IsEqualTo, IsEqualTo), IsEqualTo)`) 재귀 처리.
      - `Or`/`Not`/`IsIn` → `UnsupportedOperationException`.
      - `toPgVector(float[])` → PGobject.getType()="vector", getValue() 포맷 `"[…]"`.
  - 검증 항목:
    - grep: `neo4jEmbeddingStore`, `Neo4jEmbeddingStore`, `langchain4j-community-neo4j` 모두 0건.
    - `VectorRetriever.embeddingStore` 필드가 어댑터 빈으로 자연 주입.
    - 단위 테스트 5개 PASS.
  - 완료 기준: `./gradlew test --tests JpaEmbeddingStoreAdapterTest` PASS + 컴파일 PASS.

- [ ] **P6-6. `Neo4jIndexInitializer` 벡터 섹션 제거**
  - files: `src/main/java/com/example/graphrag/config/Neo4jIndexInitializer.java`
  - dependencies: `P6-5`
  - 작업: `createVectorIndex` 호출 및 메서드 제거. 로그 문구 "Initializing Neo4j constraints and fulltext indexes...".
  - 완료 기준: 컴파일 PASS + 기동 로그에 `graphrag_embeddings` 벡터 인덱스 생성 시도 없음.

- [ ] **P6-7. `IngestionService` TX 경계 재설계**
  - files: `src/main/java/com/example/graphrag/service/IngestionService.java`
  - dependencies: `P6-5`
  - 작업:
    - `purgeExisting` Step iii 제거 → `purgeGraphOnly` 로 개명 또는 주석 보강.
    - `ingest` / `delete` 흐름을 §3.2.7 의사코드대로 재작성.
    - 보상 logic 은 내부 try-catch 로 `addSuppressed`. 보상 실패는 WARN 로그 추가.
    - `persistEmbeddings` 내부 변경 없음 — `embeddingStore.addAll`.
  - 완료 기준: 기존 테스트(이동 후 import 업데이트된) 컴파일 + 실행 PASS(P6-8 이후).

- [ ] **P6-8. Testcontainer 이중화 + 통합 테스트 확장**
  - files:
    - `src/test/java/com/example/graphrag/support/AbstractGraphRagIntegrationTest.java` *(신규)*
    - `src/test/java/com/example/graphrag/service/IngestionServiceIntegrationTest.java` *(수정)*
  - dependencies: `P6-1`, `P6-5`, `P6-7`
  - 작업:
    - 공통 베이스 클래스: `@Container Neo4jContainer<?>` + `@Container PostgreSQLContainer<?>` (`pgvector/pgvector:0.8.2-pg18-trixie` + `.asCompatibleSubstituteFor("postgres")`). `@DynamicPropertySource` 에 `spring.datasource.*` + `spring.neo4j.*` 주입. `@BeforeAll` 에서 JDBC 로 `CREATE EXTENSION IF NOT EXISTS vector` 수행(스키마 sql 실행 직전).
    - `IngestionServiceIntegrationTest` 를 베이스 상속으로 전환.
    - 신규 테스트:
      - `delete_removesEmbeddingsFromPgVector`: `IngestionService.delete(archId)` 후 `embeddingRepository.count()` = 0 (EmbeddingRepository 를 테스트에서 직접 주입).
      - `persistEmbeddings_failure_compensatesPgVector`: `EmbeddingModel` mock 이 `embedAll` 에서 예외 → `ingest` 실패 후 `SELECT count(*) FROM graphrag_embeddings WHERE arch_id = ?` = 0 확인.
      - **`schemaMatchesEntity`** *(B2 반영)*: `information_schema.columns` 쿼리로 `graphrag_embeddings` 컬럼 이름/타입/nullable 이 Entity 와 일치하는지 assert. Hibernate validate 대체.
    - `MockEmbeddingConfig` 의 3072 float[] 를 **비영벡터**(`(float)Math.sin(i*0.01)`)로 교체(R7).
  - 검증 항목:
    - `./gradlew test` (Docker 필요) PASS.
    - pgvector 컨테이너 기동 로그, `graphrag_embeddings` 생성 로그 확인.
    - `removeAll` 동작 assert: `SELECT count(*) ... WHERE arch_id = 'alice__myrepo'` = 0.
    - `schemaMatchesEntity` 가 스키마 불일치 시 FAIL (음성 테스트는 생략, 양성만).
  - 완료 기준: 통합 테스트 **7개**(기존 4 + 신규 3: `delete_removesEmbeddingsFromPgVector`, `persistEmbeddings_failure_compensatesPgVector`, `schemaMatchesEntity`) PASS.

- [ ] **P6-9. 수동 E2E 재검증 + handover/features.json 갱신**
  - files: 검증 성격. 완료 후 `docs/handover/current.md`, `docs/guidelines/features.json` 업데이트(별도 세션).
  - dependencies: `P6-1` ~ `P6-8`
  - 작업:
    1. `pgvector/pgvector:0.8.2-pg18-trixie` 컨테이너 기동.
    2. Neo4j 컨테이너 기동.
    3. `OPENAI_API_KEY`, `NEO4J_PASSWORD`, `PGVECTOR_URL`, `PGVECTOR_USER`, `PGVECTOR_PASSWORD` 설정 후 `./gradlew bootRun`.
    4. 기존 Neo4j `:Embedding` 잔존 1회 정리: `MATCH (e:Embedding) DETACH DELETE e; DROP INDEX graphrag_embeddings IF EXISTS;`
    5. `POST /api/v1/ingest` 로 샘플 적재.
    6. Neo4j Browser: `MATCH (e:Embedding) RETURN count(e)` = 0.
    7. psql: `SELECT count(*) FROM graphrag_embeddings WHERE arch_id='ahmedkhaleel2004__gitdiagram'` > 0.
    8. `POST /api/v1/query` 11종 intent 라우팅 확인.
    9. `DELETE /api/v1/diagrams/{archId}` → 양쪽 0.
    10. 실패 주입 runbook 검증(pg 모두 정리됨).
    11. **`delete()` 시나리오 ④**: Neo4j 컨테이너를 임의 중단 후 `DELETE /api/v1/diagrams/{archId}` → pgvector 는 비어있고 Neo4j 는 미변경 상태 재현 → Neo4j 복구 후 재 DELETE 로 완전 정리되는지 확인(R5 시나리오 ④).
  - 완료 기준: 11개 검증 PASS. `docs/handover/current.md` 에 Phase 6 완료 + 운영 복구 runbook 기록.

### 4.1 Task 의존 그래프

```
P6-1 ─┬─ P6-2 ─────────────────────┐
      ├─ P6-2a ─ P6-3 ─ P6-3a ─ P6-4 ─ P6-5 ─ P6-6 ─ P6-7 ─ P6-8 ─ P6-9
      └─────────┘
```

---

## 5. 리스크 및 고려사항

### R1. 기존 Neo4j `:Embedding` 노드 드롭
동일(v2). 1회성 수동 드롭.

### R2. `com.pgvector:pgvector:0.1.6` Hibernate 6 호환성
- Plan A: `@Type(com.pgvector.hibernate.PGvectorType.class)`.
- Plan B: 프로젝트 내 `PgVectorUserType implements UserType<float[]>` 구현. PGobject 직접 바인딩.
- Plan C (미채택): Hibernate 6.4+ `SqlTypes.VECTOR` 는 Oracle 특화, 사용 금지.
- **P6-1 완료 기준에 JAR 내용 검사 추가(W8)**. 부재 확인 즉시 Plan B 로 스위치 후 P6-3 파일 목록 확장.

### R3. DataSource 자동설정 활성화
- 환경변수 `PGVECTOR_PASSWORD` 미설정 시 fail-fast. 운영 배포 체크리스트 필수.
- `NEO4J_PASSWORD` 도 동일 정책(W11).

### R4. 3,072차원 인덱스 부재 성능
동일(v2). archId 당 수백 세그먼트 기준 수 ms. SLO 50 ms 초과 시 halfvec + HNSW 별도 Phase 논의.

### R5. 두 저장소 간 일관성 — 시나리오 (v3 에서 ④ 추가)
| 시점 | 장애 | 결과 | 복구 |
|------|------|------|------|
| ① `ingest` JPA removeAll | 실패 | 이전 임베딩 잔존 + Neo4j 미변경 | 재적재(멱등) |
| ② `ingest` Neo4j TX | 실패(롤백) | pgvector purge 완료 + Neo4j 이전 그래프 유지 | 재적재(`removeAll→TX→addAll` 멱등) |
| ③ `ingest` JPA addAll | 실패 | Neo4j 신규 그래프 + pgvector 빈 | catch 보상 removeAll → 사용자 재적재 |
| **④ `delete` Neo4j TX** | **실패** | **pgvector 는 removeAll 완료(빈 상태) + Neo4j 기존 그래프 유지 (부분 삭제)** | **Neo4j 복구 후 `DELETE /api/v1/diagrams/{id}` 재호출 — pgvector removeAll 은 이미 빈 상태에서 no-op 멱등, Neo4j purgeGraphOnly 는 idempotent** |
- 모든 경로가 **재시도 멱등**으로 복구 가능. runbook 에 명시.
- 보상 removeAll 예외는 `addSuppressed` 로 원 예외 보존.

### R6. `CREATE EXTENSION vector` 권한
동일(v2). 컨테이너 SUPERUSER · 운영 DBA 사전 1회.

### R7. Mock 임베딩 zero-vector → cosine NaN
동일. P6-8 에서 `Math.sin(i*0.01)` 비영벡터로 교체.

### R8. Spring Data 멀티모듈 패키지 격리 *(v3 신규)*
- `com.example.graphrag.repository.graph` (Neo4j) 와 `com.example.graphrag.repository.embedding` (JPA) 로 물리 분리.
- `RepositoriesConfig` 가 두 `@EnableXxxRepositories(basePackages=...)` 를 명시해 strict module assignment 활성화.
- Repository 누수 방지를 위해 두 상위 패키지 외 `com.example.graphrag.repository` 에는 **어떤 인터페이스도 직접 두지 않는다**(자동 스캔 claim 충돌 방지).

### R9. TransactionManager 빈 명시 등록 *(v3 신규)*
- Boot 자동설정은 Neo4j/JPA 모두 `transactionManager` 이름으로 `@ConditionalOnMissingBean` 빈을 등록.
- `TransactionConfig` 가 `neo4jTransactionManager` (`@Primary`) + `jpaTransactionManager` 두 개를 수동 등록 → 자동설정의 `@ConditionalOnMissingBean` 우회 성공.
- `TransactionTemplate` 은 `@Qualifier("neo4jTransactionManager")` 로 명시 주입. `@EnableJpaRepositories(transactionManagerRef="jpaTransactionManager")` 로 JPA Repository 기본 TM 고정.
- 검증: 기동 로그 + `ApplicationContext.getBeanNamesForType(PlatformTransactionManager.class)` 가 정확히 두 빈 이름만 반환.

### R10. `schema.sql` / JPA 초기화 순서 *(v3 신규, B2 해소)*
- `spring.jpa.defer-datasource-initialization=true` + `ddl-auto=none` + `spring.sql.init.mode=always` 조합.
- 순서: DataSource 초기화 → EntityManagerFactory init(ddl-auto=none 이므로 DDL 미실행) → **deferred** `schema.sql` 실행 → 애플리케이션 run.
- Hibernate validate 미사용. 스키마 일치 검증은 P6-8 의 `schemaMatchesEntity` 테스트로 대체.
- 단점: 운영 중 Entity 변경 시 Hibernate 의 validate 안전망 없음. Flyway 도입은 별도 Phase 에서.

### R11. Persistable + `saveAll` 성능 *(v3 신규, W5)*
- `EmbeddingEntity.isNew()=true` 반환으로 saveAll 이 `entityManager.persist` 로 분기 — 존재 확인용 SELECT 제거.
- `@PostLoad`/`@PostPersist` 훅으로 `newEntity=false` 플래그 갱신 → 재사용 시 `merge` 로 자연 분기.

### R12. `@Modifying` bulk DELETE 와 1차 캐시 *(v3 신규, W4)*
- `clearAutomatically=true` + `flushAutomatically=true` 지정 — 같은 TX 내 이전 엔티티 상태와 DB 상태 불일치 방지.
- 현 호출 경로(`JpaEmbeddingStoreAdapter.removeAll` 독립 TX)에서는 영향 낮지만 방어적 설정 유지.

---

## 6. 완료 기준 (Definition of Done)

- [ ] `./gradlew build` 성공(의존성 교체, 컴파일, 단위 테스트 PASS).
- [ ] `./gradlew test --tests JpaEmbeddingStoreAdapterTest` 5개 PASS.
- [ ] `./gradlew test` 통합 테스트 **7개**(기존 4 + 신규 `delete_removesEmbeddingsFromPgVector`, `persistEmbeddings_failure_compensatesPgVector`, `schemaMatchesEntity`) PASS.
- [ ] 애플리케이션 기동 로그:
  - Neo4j 벡터 인덱스 생성 시도 부재.
  - `neo4jTransactionManager`·`jpaTransactionManager`·`transactionTemplate` 3빈 등록 확인. 이름 `transactionManager` 빈 미등록.
  - HikariCP 풀 초기화 확인.
  - `schema.sql` 실행 로그 확인(`spring.sql.init.mode=always` + deferred init).
- [ ] `grep -rn "Neo4jEmbeddingStore\|langchain4j-community-neo4j\|:Embedding " src/` 결과 0건.
- [ ] `grep -rn "com.example.graphrag.repository\.[A-Z]" src/` 결과 0건(이동 완료 확인).
- [ ] `VectorRetriever` 코드 변경 0줄. 통합 테스트가 archId/kind/refId 메타 일치 assert.
- [ ] P6-9 수동 E2E 11개 항목 PASS.
- [ ] `docs/handover/current.md` Phase 6 완료 + 신규 환경변수(`PGVECTOR_URL/USER/PASSWORD`, `NEO4J_PASSWORD`) + 운영 복구 runbook(§R1·R5 ④·R6·R10) 기재.
- [ ] `codex:adversarial-review` **v3 검토 APPROVED** 획득.

### 산출물 요약
| 구분 | 산출물 |
|------|--------|
| 코드 변경 | `build.gradle`, `application.properties`, `EmbeddingStoreConfig.java`, `Neo4jIndexInitializer.java`, `IngestionService.java`, `QueryService.java`, `GraphRetriever.java`, `TransactionConfig.java`, `IngestionServiceIntegrationTest.java` |
| 신규 코드 | `domain/embedding/EmbeddingEntity.java`, `repository/embedding/EmbeddingRepository.java`, `ai/embedding/JpaEmbeddingStoreAdapter.java`, `config/RepositoriesConfig.java`, `resources/schema.sql`, `test/ai/embedding/JpaEmbeddingStoreAdapterTest.java`, `test/support/AbstractGraphRagIntegrationTest.java` (조건부) `domain/embedding/PgVectorUserType.java` |
| 이동 | `repository/graph/{Architecture,Group,Node,GraphQuery}Repository.java` (구 `repository/` 에서 이동) |
| 미변경 (검증만) | `VectorRetriever.java`, `HybridRetriever.java`, 도메인(Neo4j)/Controller 레이어 |
| 문서 | 본 계획서 v3, `docs/handover/current.md`(Phase 6 후 갱신), `docs/guidelines/features.json`(Phase 6 task 추가) |
| 인프라 | `pgvector/pgvector:0.8.2-pg18-trixie` 컨테이너 + `CREATE EXTENSION vector` runbook |
