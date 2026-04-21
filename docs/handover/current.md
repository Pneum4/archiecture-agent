# 세션 인수인계 문서

> **규칙**: 세션 종료 시 이 파일을 갱신한다. 새 세션 시작 시 이 파일을 가장 먼저 읽는다.
> feature 완료 상태는 `docs/guidelines/features.json`의 해당 task `status`를 `"done"`으로 변경한다.

---

## 마지막 작업 세션

- **날짜**: 2026-04-21
- **완료한 것**:
  - 계획서(`docs/plans/2026-04-21-graphrag-system.md`) 작성 및 보고서 수정사항 7건 반영
  - 6차 Adversarial Review — **APPROVED** (BLOCKER 0건)
  - CLAUDE.md 간략화, 세부 가이드라인 `docs/guidelines/code-guidelines.md`로 분리
  - feature list(`docs/guidelines/features.json`) 및 세션 인수인계 구조 생성

- **현재 상태**:
  - 코드 작업 **미착수**. 모든 task `status = "pending"`.
  - `.reviewed` 마커 존재 → Hook이 코드 작성을 허용하는 상태.

---

## 다음 세션에서 해야 할 것

### 즉시 시작 — Phase 0 (수동 검증, 코드 없음)

| Task | 내용 |
|------|------|
| P0-A | LM Studio `/v1/chat/completions` 호출 확인, OpenAI `text-embedding-3-large` 3072차원 반환 확인 |
| P0-B | `Neo4jEmbeddingStore`의 `removeAll(Filter)` 지원 여부, 메타데이터 키 이름 확인 |
| P0-C | `CALL dbms.components()`로 Neo4j 5.11+ 확인 |

> Phase 0은 수동 검증이라 코드 작성 없음. 확인 후 features.json의 P0-A/B/C를 `"done"`으로 변경.

### Phase 0 완료 후 — Phase 1 시작 순서

```
P1-1 (build.gradle) → P1-2 (application.properties)
                    ↓
       P1-3 (Neo4jIndexInitializer)
       P1-4 (Domain entities)  → P1-5 (Repositories)
       P1-6 (LuceneQuerySanitizer + IngestionLockRegistry)
```

---

## 중요 결정 사항 (구현 시 참고)

| 항목 | 결정 내용 |
|------|-----------|
| archId | `username__repo` (attempt 제외, lastAttempt 속성으로만 보존) |
| 임베딩 | OpenAI `text-embedding-3-large` 3072차원 — LM Studio 아님 |
| LLM | LM Studio `google/gemma-4-e4b` `http://localhost:1234/v1` |
| Neo4j | 5.11+ 필수 (3072차원 벡터 인덱스 지원) |
| TX 경계 | `TransactionTemplate` 명시 사용 (`@Transactional` 사용 금지 — AOP self-invocation 방지) |
| 동시성 | `IngestionLockRegistry` (ConcurrentHashMap archId 단위 락) |
| 임베딩 정리 | `embeddingStore.removeAll(Filter)` 우선, 미지원 시 Cypher fallback |
| fullArchitectureSnapshot | Cartesian 방지를 위해 `CALL { WITH a ... }` 서브쿼리 3개로 분리 권장 (N1 warning) |
| FLOW_TRACE | 시작 단서는 질의 전체를 Lucene에 전달, score 1위 엣지 선택 (N3 warning 대응) |

---

## 미해결 / 확인 필요

- [ ] `Neo4jEmbeddingStore.removeAll(Filter)` 지원 여부 → P0-B에서 확인
- [ ] Neo4j 서버 실제 버전 → P0-C에서 확인
- [ ] `langchain4j-spring-boot-starter:1.13.0` 채택 여부 → P1-1 시작 시 결정
- [ ] SDN 실제 BOM 관리 버전 (계획서에 7.3.x로 기재됐으나 SB 3.5.x는 7.5.x일 수 있음 — N2 warning)

---

## 참조 파일

| 파일 | 용도 |
|------|------|
| `docs/plans/2026-04-21-graphrag-system.md` | 전체 구현 계획서 (800줄) |
| `docs/plans/2026-04-21-graphrag-system.review.md` | Adversarial Review 이력 (6차 APPROVED) |
| `docs/guidelines/features.json` | 작업 단위별 완료 현황 |
| `docs/guidelines/code-guidelines.md` | 코드 작성 2단계 절차 |
