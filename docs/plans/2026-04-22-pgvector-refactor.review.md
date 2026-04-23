# Adversarial Review — `docs/plans/2026-04-22-pgvector-refactor.md` (v3)

- 리뷰일: 2026-04-22
- 리뷰어: codex:adversarial-review (독립 비평가 역할)
- 판정: **APPROVED**
- 결과 요약: BLOCKER 0건 / WARNING 12건 / STRENGTH 10건
- 마커 파일: `docs/plans/.reviewed`

---

## 🔴 BLOCKER (치명적 결함 — 계획 수정 필요)

- **없음**

v2 에서 지적된 3개 BLOCKER 는 모두 v3 에서 구조적으로 해소됨:
1. **B1. Spring Data 멀티모듈 패키지 충돌** → `repository/graph`·`repository/embedding` 분리 + `RepositoriesConfig` 의 `@EnableJpaRepositories(basePackages=...)` / `@EnableNeo4jRepositories(basePackages=...)` 명시 (§D10, §P6-2a).
2. **B2. `schema.sql` + `ddl-auto=validate` 기동 순서 오류** → `ddl-auto=none` + `spring.jpa.defer-datasource-initialization=true` + `spring.sql.init.mode=always` 조합 + `schemaMatchesEntity` 통합 테스트로 대체 (§D8, §R10, §P6-8).
3. **B3. `transactionManager` 빈 이름 충돌** → `Neo4jTransactionManager @Primary` + `JpaTransactionManager` 이름 빈 수동 등록 + `@EnableJpaRepositories(transactionManagerRef="jpaTransactionManager")` (§D5, §R9, §P6-3a).

---

## 🟡 WARNING (개선 권고 — 선택적 반영)

### W1. `EmbeddingStore<TextSegment>` 빈 중복 가능성 (§3.2.3 + §3.2.4)
`JpaEmbeddingStoreAdapter` 는 `@Component` 로 등록되고, `EmbeddingStoreConfig.embeddingStore(JpaEmbeddingStoreAdapter)` 가 동일 타입의 **또 다른 빈**을 노출한다.
- `VectorRetriever` 의 필드명 `embeddingStore` 와 by-name 매칭으로 정상 동작할 가능성이 높지만, 필드명 리네이밍에 fragile.
- **권고**: Adapter 에서 `@Component` 를 제거하고 `EmbeddingStoreConfig` 에서 `@Bean` 으로만 생성, 또는 Config 의 래퍼 `@Bean` 을 제거하고 `@Component` 만 유지.

### W2. `CREATE EXTENSION` 실행 주체 중복 (§3.3 vs §P6-8)
`schema.sql` 첫 줄에 `CREATE EXTENSION IF NOT EXISTS vector` 가 이미 있음에도 §P6-8 은 `@BeforeAll` 에서 JDBC 로 **별도 수동 실행**을 명시.
- `IF NOT EXISTS` 라 멱등이지만 역할 혼란, 그리고 `@BeforeAll` 이 Spring Context 로드와 엄격히 정렬되지 않음.
- **권고**: schema.sql 에 일임하고 `@BeforeAll` 수동 실행은 제거. 더 견고한 방식은 `PostgreSQLContainer.withInitScript("init-vector.sql")` 로 컨테이너 부팅 시 선주입.

### W3. `JpaEmbeddingStoreAdapter.search()` 에 `@Transactional` 미지정 (§3.2.3)
`addAll` / `removeAll` 에만 `@Transactional(transactionManager="jpaTransactionManager")` 부여, `search` 는 부재.
- Spring Data Repository 호출 시 자동 TX 가 걸리지만, **멀티 TM 환경에서 기본 TM 선택은 `@Primary` (=Neo4j)** 로 떨어질 수 있는 구성적 엣지가 있다.
- **권고**: `@Transactional(transactionManager="jpaTransactionManager", readOnly=true)` 를 `search` 에도 명시.

### W4. `@Primary` 를 Neo4jTransactionManager 에 지정한 리스크 (§D5)
향후 추가되는 서비스가 `@Transactional` 을 기본값으로 쓰면서 JPA 연산을 호출하면 **조용히 Neo4j TM 에 바인딩**되어 잘못 동작한다.
- **권고**: `docs/guidelines/code-guidelines.md` 에 "JPA 연산은 반드시 `transactionManager="jpaTransactionManager"` 명시" 규칙 추가, 또는 `@Primary` 를 제거하고 모든 호출부에서 qualifier 명시.

### W5. `toPgVector` 의 NaN/Infinity 방어 누락 (§3.2.3)
장애·Mock 상황에서 `Float.NaN` / `Infinity` 유입 시 `Float.toString` → `"NaN"`/`"Infinity"` 가 PGobject 로 전달되어 Postgres 파싱 에러가 애매하게 발생.
- **권고**: `toPgVector` 진입 시 `Float.isFinite` 검증 + 위반 시 `IllegalArgumentException`.

### W6. `ORDER BY embedding <=> :queryVec` 중복 평가 (§3.2.2)
`SELECT 1 - (embedding <=> :queryVec) AS score ... ORDER BY embedding <=> :queryVec` — 동일 표현 2회.
- PG planner 의 common subexpression elimination 에 의존.
- **권고**: P6-9 에 `EXPLAIN ANALYZE` 수행 항목 추가, 성능 열화 확인 시 subquery 패턴으로 리팩터.

### W7. `@EnableJpaRepositories(entityManagerFactoryRef="entityManagerFactory")` 명시성 (§D10)
Boot 기본값과 동일한 빈 이름이지만, 향후 커스텀 `LocalContainerEntityManagerFactoryBean` 재등록 시 fragile. 현재는 무해.

### W8. langchain4j `Filter` API 버전 바인딩 (§3.2.3)
`And.left()` / `And.right()` / `IsEqualTo.key()` / `IsEqualTo.comparisonValue()` 는 1.13.0-beta23 기준 맞지만 beta 라 차후 rename 가능.
- Filter 파서 단위 테스트(§P6-5) 가 이미 방어 장치지만, **업그레이드 시 Filter 파서 재검토** 를 runbook 에 추가 권장.

### W9. `saveAll` + batch insert 시 `float[]` 바인딩 메모리 (§P6-2 + §3.2.3)
`batch_size=50` × 3072 float × 4 byte ≈ 600KB 바인딩/배치 + Hibernate 엔티티 상태 관리 오버헤드.
- 한 archId 당 세그먼트 수천 개 가능성 → GC 압력.
- **권고**: Adapter 에서 500개 단위 chunk 로 끊거나, P6-9 에 최악 케이스 용량 계측 항목 추가.

### W10. `deleteByArchId` 의 쿼리 타임아웃 부재 (§P6-2)
`spring.datasource.hikari.connection-timeout=10000ms` 는 **커넥션 획득** 타임아웃이지 쿼리 실행 타임아웃이 아님.
- 대용량 archId 삭제 시 JDBC 가 무한 대기할 수 있음.
- **권고**: `EmbeddingRepository.deleteByArchId` 에 `@QueryHints({@QueryHint(name="jakarta.persistence.query.timeout", value="60000")})` 설정.

### W11. `IngestionLockRegistry` 의 `delete(archId)` 커버리지 명시 부재 (§D7)
`ingest` 는 lock 경계가 명확하지만, **`delete(archId)` 도 동일 lock 하에서 수행**된다는 점이 §D7 에 누락.
- **권고**: §D7 에 "delete(archId) 도 `IngestionLockRegistry` 의 archId-level lock 을 획득한다" 명문화.

### W12. `R5 시나리오 ④` 부분 삭제 상태에서의 조회 노출
pgvector 가 비어 있고 Neo4j 에 그래프가 남은 상태에서 `POST /query` 가 들어오면 `VectorRetriever` 0건, `GraphRetriever` 정상 응답으로 **사용자에게 부분 삭제 결과가 노출**될 수 있다.
- **권고**: §R5 에 "부분 삭제 상태에서는 `QueryService` 가 해당 archId 의 조회를 거부하거나, 사용자에게 경고" 식의 운영 리스크 명시 + 별도 Phase 항목 후속 논의.

---

## 🟢 STRENGTH (계획의 강점)

1. **v2 BLOCKER 3건 모두 구조적 해소** — 패치형 대응이 아니라 패키지 재배치(§D10)·DDL 정책 전환(§D8)·TM 수동 재등록(§D5) 이라는 아키텍처 수준 개정.
2. **`Persistable<UUID>` + `@PostLoad/@PostPersist markNotNew`** — 수동 ID 할당 JPA 의 숨은 SELECT N+1 을 사전 차단, 근거까지 명시.
3. **`@Modifying(clearAutomatically=true, flushAutomatically=true)`** — 벌크 DELETE 후 1차 캐시 일관성을 방어적으로 설정.
4. **PGobject 바인딩 + `CAST(:q AS vector)` fallback Plan B** — 드라이버/타입 호환성 엣지 케이스 이원화.
5. **Filter 파서 5개 단위 테스트** (`IsEqualTo`, `And`, 중첩 `And`, 미지원 타입, `toPgVector` 포맷) — Adapter 검색 경계 동작을 독립 검증.
6. **Maven 아티팩트 JAR 내부 검증** (`jar tf | grep hibernate/PGvectorType.class`) — Plan A 실패를 빌드 단계에서 조기 감지.
7. **R5 일관성 시나리오 4종 + `addSuppressed` 보상 패턴** — 이중 스토어 장애 경로를 구조적으로 정의.
8. **NEO4J_PASSWORD / PGVECTOR_PASSWORD 동일 fail-fast 정책** — 환경변수 기본값으로 인한 프로덕션 사고 예방.
9. **Task 의존 그래프 + P6-2a / P6-3a 신설** — 리팩터링을 원자 단위로 쪼개 중간 컴파일 실패 지점 최소화.
10. **통합 테스트 7개로 확장 + `schemaMatchesEntity`** — Hibernate validate 의 부재를 `information_schema` 비교로 실질적으로 대체.

---

## 판정: APPROVED

**사유**: v2 의 3개 BLOCKER 가 모두 구조적으로 해소되었고(패키지 분리 + `RepositoriesConfig`, `ddl-auto=none + deferred init + schemaMatchesEntity`, 수동 TM 이중 등록 + qualifier), 본 리뷰에서 도출된 12개 WARNING 은 모두 **성능·명시성·운영 안전장치 수준**으로 코드 작성을 막는 아키텍처적 결함은 없다. 특히 W1(빈 중복)과 W3(TX 명시)은 구현 단계에서 한두 줄로 흡수 가능하고, W5(NaN 방어)·W10(query timeout)·W11(lock 명문화)·W12(부분 삭제 조회)는 방어 코드/문서 보강 수준이다.

**후속**: Phase 6 코드 구현에 착수 가능. WARNING 12건 중 W1·W3·W5·W10·W11 은 가급적 구현 단계에서 반영, 나머지는 P6-9 혹은 후속 Phase 에서 처리 권장.
