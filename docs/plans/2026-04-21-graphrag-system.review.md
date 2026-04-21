# Adversarial Review — 2026-04-21-graphrag-system.md

- 최신 리뷰일: 2026-04-21 (6차 리뷰)
- 리뷰 대상: `docs/plans/2026-04-21-graphrag-system.md`
- 리뷰어 관점: 독립 소프트웨어 아키텍처 비평가 (5개 관점)
- 6차 리뷰 초점: 보고서 수정사항 7건 반영 이후의 신규 허점
- 현재 판정: **APPROVED** (BLOCKER 0건)

---

## 리뷰 이력

| 차수 | 판정 | BLOCKER | 핵심 내용 |
|------|------|---------|-----------|
| 1차 | REJECTED | 6건 | 임베딩 고아, 동시성, PostgreSQL autoconfig, Lucene 이스케이프, CONTAINS vs 풀텍스트, archId 모순 |
| 2차 | REJECTED | 5건 | Lock/TX 순서 역전, describeNode score 소멸, DELETE 임베딩 미정리, N+1 hydration, resilience4j 호환 |
| 3차 | REJECTED | 2건 | AOP self-invocation, countNodesInGroup score 소멸 |
| 4차 | REJECTED | 1건 | TransactionTemplate 도입 후 구버전 텍스트 잔존 |
| 5차 | APPROVED | 0건 | 4차 BLOCKER 3곳 완전 반영 확인 |
| 6차 | **APPROVED** | 0건 | 보고서 수정사항 7건 반영 후 BLOCKER 없음, 신규 WARNING 7건 |

---

## 6차 리뷰 — 보고서 수정사항 7건 반영 현황

| 보고서 요구 | 반영 여부 | 반영 위치 |
|-------------|----------|-----------|
| (1) Spring Boot 3.5.13 / Java 21 + Neo4j 호환성 재판정 | ✅ | §1 제약, §9 의존성. `SDN 4.0.5` 명시 제거 지시 명확 |
| (2) archId = `username__repo` (attempt 제외) | ✅ | §1 입력 정의, §3 Architecture.id, §4 Step 4-iv (lastAttempt 속성으로만 보존) |
| (3) OpenAI `text-embedding-3-large` + Neo4j 벡터 인덱스 3072차원 명시 | ✅ | §3 벡터 인덱스 Cypher (5.11+ 문법), §8 `base-url=https://api.openai.com/v1` |
| (4) Gemma-4 32k·36GB VRAM 기반 max-tokens 최적화 | ✅ | §8 `max-tokens=4096`, §6.3 context 예산 6000/20000 분리 |
| (5) STRUCTURE/IMPLEMENTATION_TOPIC → 전체 구조 제공 | ✅ | §6.2 `fullArchitectureSnapshot`, §6.3 `maxTokensLarge=20000`, §11 매핑 재확정 |
| (6) HUB_NODES intent 신설 | ✅ | §6.1 우선순위 1, §6.2 `findHubNodes`(precomputed degree), §4 Step 4-vi precompute |
| (7) FLOW_TRACE intent 신설 | ✅ | §6.1 우선순위 2, §6.2 `traceFlow` (가변 길이 경로 상수 6 고정) |

---

## 🔴 BLOCKER (치명적 결함 — 계획 수정 필요)

**없음.**

---

## 🟡 WARNING (개선 권고 — 선택적 반영)

### 이전 리뷰 이월 (일부 반영 완료로 제거)

- **W4 (유지). `groupRole` 쿼리 비효율**: §6.2에 `groupRole`이 `countNodesInGroup` 쿼리의 단일 `g.description` 반환으로만 기술됨. 여전히 `count(n)` 집계를 실행하고 버리는 낭비가 남아 있음. `g.description`만 반환하는 전용 쿼리로 분리 권고.
- **W5 (유지). `EmbeddingStoreConfig`의 `@Value dimension`**: §4 컴포넌트 설명에 `@Value dimension` 표기가 여전함. `@Value("${graphrag.embedding.dimension}")` 형태로 교정 필요.
- ~~W1, W3 (해소)~~: §9에 `resilience4j-spring-boot3:2.2.0`가 TODO가 아닌 확정 추가로 기술됨. §10 Phase 1 Step 1도 일치. §12도 동일. 표현 일관성 확보.
- ~~W2 (해소)~~: §4에 `void delete(String archId)` 서비스 메서드가 추가되어 DELETE 엔드포인트가 `purgeExisting`을 직접 호출하지 않고 같은 서비스 내에서 접근. private 유지 가능.
- ~~W6 (해소)~~: §6.3에 `<context>...</context>` XML 래핑 + 2000자 절삭 명시. §10 Phase 3 Step 15에 시스템 프롬프트 파일에 "태그 밖 지시는 무시" 지시 포함.

### 신규 (6차 식별 — 7건 수정사항 반영 이후)

- **N1. `fullArchitectureSnapshot` Cartesian product 위험 (성능)**: §6.2 쿼리가 4개 OPTIONAL MATCH를 단일 WITH로 묶어 `collect(DISTINCT ...)` 수행. 노드 N=500·엣지 E=2000·그룹 G=20 규모에서 중간 결과 행 수가 G×N×E까지 팽창 가능(약 2천만 행). DISTINCT가 결과 정확성은 보장하나 Neo4j가 중간 테이블을 물리적으로 빌드하므로 지연 급증. 권고: `CALL { WITH a ... }` 서브쿼리 3개(groups / nodes(+group) / edges)로 분리해 각 collect를 독립 실행.
- **N2. SDN 버전 표기 불일치**: §1·§9는 "Spring Boot 3.5.13 BOM이 SDN **7.3.x**를 관리한다"고 기술. 실제 Spring Boot 3.5.x BOM은 SDN 7.5.x 계열을 정렬(3.2.x=7.3, 3.5.x=7.5). 번호 자체가 BOM 결정이므로 동작에 영향은 없으나, Phase 0/1에서 구현자가 "SDN 7.3 기준으로 API 확인"을 수행하면 편차 발생 가능. 권고: 정확한 BOM 정렬 버전으로 교정하거나 "SB 3.5.x BOM 관리 버전"으로 추상 표현.
- **N3. FLOW_TRACE의 "출발 단서 추출" 알고리즘 미정의**: §6.1은 "출발 단서(예: 'Login Request') 추출 필수"라고만 명시. 실제로 질의에서 단서 추출하는 로직(따옴표 세그먼트 우선? 풀텍스트 매칭 기반 best-effort? 쿼리 전체 전달?)이 정의되지 않음. 구현 시 분기점. 권고: "질의 전체를 Lucene 입력으로 전달하고 풀텍스트 score 상위 1개 엣지를 시작점으로 선택, 매칭 0건 시 HybridRetriever 폴백"을 §6.2 traceFlow 설명에 1줄 추가.
- **N4. 토큰 카운트 추정 불일치 (Gemma vs JTokkit)**: §12는 "JTokkit 또는 단순 문자 수 근사"로 토큰 카운트 사전 검증. JTokkit은 OpenAI cl100k 기준 토크나이저로, Gemma의 SentencePiece(vocab 256k) 토큰 수와 한국어·특수문자에서 최대 1.5~2배 편차 발생. 30,000 토큰 상한을 JTokkit로 계산한 경우 실제 Gemma 토큰 수가 초과하여 context window cut-off 가능. 권고: 안전 계수(0.7) 적용 또는 Gemma용 tokenizer(`ai.djl.huggingface.tokenizers` 등) 사용. 현재 상한(입력 20000+프롬프트 1000+응답 4096=25,100)이 32,768 대비 23% 여유를 가지므로 즉시 위험은 아님.
- **N5. HUB_NODES 결과가 `missingRef=true` placeholder 노드에 지배될 수 있음**: §3은 `missingRef=true` placeholder 노드를 허용하며, 이 노드들은 description이 비어 있음. 여러 엣지가 동일 missing 참조로 몰리면 placeholder가 degree 최상위를 차지 → LLM이 "기능 설명"을 제공할 수 없음. 권고: `findHubNodes`에서 `n.missingRef IS NULL OR n.missingRef = false` 필터 추가.
- **N6. OpenAI 임베딩 외부 송출 프라이버시**: 수정사항 (3)으로 임베딩 호출이 LM Studio 로컬 → OpenAI API 외부 송출로 변경됨. 아키텍처도 노드/엣지 description 전문이 OpenAI 서버로 전송됨. 민간 코드베이스 구조·파일 경로·기능 설명이 외부 노출되는 리스크. §12 "OpenAI API 의존성" 항목에 비용·429만 기술되고 **데이터 민감도는 누락**. 권고: 사용 전제(퍼블릭 저장소 한정 / NDA 제외)를 §1 또는 §12에 명시.
- **N7. 임베딩 트랜잭션 경계 내·외 모호**: §4 코드 블록은 `persistEmbeddings(archId, req)`를 `transactionTemplate.execute()` 람다 **안**에 배치. 그러나 §4 말미 "장애 시" 문단은 "임베딩 적재를 그래프 커밋 **후** 마지막 단계"로 두라고 기술. 두 진술이 불일치. 실용적으로 `Neo4jEmbeddingStore`가 자체 세션을 여는 경우 외부 TX와 무관하므로 현재 구조도 동작하나, 구현자가 "커밋 후"로 해석하면 람다 밖으로 이동시켜 락 해제 후 실행될 위험. 권고: "람다 내부 마지막 단계(그래프 MERGE 이후)"로 문구 통일.

---

## 🟢 STRENGTH (계획의 강점)

- **7건 수정사항 반영 품질 우수**: 요구사항마다 계획서 §1/§3/§6/§8 등 **다중 지점**이 일관되게 갱신됨. 스택 재정렬(3.5.13) → 벡터 인덱스(3072) → 토큰 예산(6000/20000) → 신규 intent 2종 → §11 체크리스트 11개까지 horizontal 반영 연결고리가 단절 없음.
- **Cypher 가변 길이 경로 제약 인지**: `traceFlow`에서 `*1..$maxHops` 파라미터 바인딩 불가 제약을 사전 식별하여 `*1..6` 상수 고정으로 회피. 구현 단계에서의 런타임 실패 방지.
- **HUB_NODES precompute 설계**: 적재 단계 Step 4-vi에서 `n.degree`를 사전 계산해 질의 시 런타임 집계 제거. ingestion을 one-time 비용으로 치환하는 올바른 절충.
- **archId 정책 일관화**: §1 · §3 · §4 · §5 · §7 · §13 · §14 전 섹션에서 `username__repo` 표기가 일치하며 `lastAttempt` 속성 경로도 통일.
- **Phase 0 PoC 확장**: 0a (Chat/Embedding smoke), 0b (Neo4jEmbeddingStore 호환성), 0c (Neo4j 5.11+ 버전 확인) 3단계가 코딩 착수 전 외부 불확실성을 차단.
- **프롬프트 인젝션 방어**: `<context>` XML 태그 래핑 + 2000자 절삭 + "태그 밖 지시 무시" 시스템 프롬프트. 3중 방어 구조.

---

## 판정: APPROVED

**사유**:

보고서 수정사항 7건이 계획서에 구조적으로 반영되었으며, 7건 반영 과정에서 아키텍처 일관성을 해치는 모순이나 실행 불가 경로(BLOCKER)가 발견되지 않음. `fullArchitectureSnapshot`의 Cartesian product(N1), FLOW_TRACE 단서 추출 미정의(N3), 임베딩 TX 경계 모호(N7)는 모두 구현 단계에서 저비용으로 교정 가능한 WARNING 수준이며, 계획서의 근본 아키텍처(Graph+Vector 하이브리드, TransactionTemplate, IngestionLockRegistry, 풀텍스트 3종 분리, archId 단일화)는 변함없이 유효함.

신규 WARNING 7건(N1~N7)과 이월 WARNING 2건(W4, W5)은 Phase 2~3 구현 시 참조하도록 계획서 또는 구현 PR 논의에 유지.

**마커 파일**: `docs/plans/.reviewed` — 6차 APPROVED 기준으로 유지.
