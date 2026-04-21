# GraphRAG 코드 작성 가이드라인

## 세션 시작 시 필수 확인 (순서 고정)

새 세션이 시작되면 코드 작성 전에 **반드시 아래 순서대로** 읽는다:

1. `docs/handover/current.md` — 지금 어디까지 완료됐는지, 다음 작업이 무엇인지 확인
2. `docs/guidelines/features.json` — 각 task의 status 확인 (pending/in_progress/done)
3. 이어서 해당 task의 계획서 섹션 확인 (`docs/plans/2026-04-21-graphrag-system.md`)

---

## 코드 작성 전 필수 파이프라인 (2단계)

코드 작성(Edit/Write 도구 사용) 전에 **반드시 아래 2단계를 순서대로 완료**해야 합니다.
Hook이 두 단계를 모두 검사하며, 미완료 시 코드 작성이 차단됩니다.

---

### 1단계 — 계획 수립 (`code-plan-architect` 에이전트)

사용자가 새 코드 작성, 기능 구현, 리팩토링을 요청하면 **즉시** `code-plan-architect` 에이전트를 실행한다.

- 에이전트가 생성한 계획을 `docs/plans/<YYYY-MM-DD>-<feature-name>.md`로 저장한다.
- 계획 파일이 없으면 Hook이 코드 작성을 차단한다.

---

### 2단계 — 계획 검증 (`/codex:adversarial-review`)

1단계 계획서 파일을 저장한 직후, 반드시 아래 명령을 실행한다:

```
/codex:adversarial-review docs/plans/<파일명>.md에 명시된 아키텍처의 논리적 허점과 엣지 케이스를 비판해.
```

- 검증이 **APPROVED**이면 `docs/plans/.reviewed` 마커가 생성되고, Hook이 코드 작성을 허용한다.
- 검증이 **REJECTED**이면 계획서를 수정한 후 다시 `/codex:adversarial-review`를 실행한다.
- `.reviewed` 마커가 없으면 Hook이 코드 작성을 차단한다.

---

### 파이프라인 흐름 요약

```
사용자 요청
   │
   ▼
[1단계] code-plan-architect 에이전트
   │  → docs/plans/YYYY-MM-DD-feature.md 생성
   ▼
[2단계] /codex:adversarial-review docs/plans/...
   │  APPROVED → docs/plans/.reviewed 생성
   │  REJECTED → 계획 수정 후 2단계 재실행
   ▼
코드 작성 (Edit/Write 허용)
   │
   ▼ (변경사항 누적 후 수동 실행)
[3단계] /spec:update
   └  → 어노테이션 분석 후 docs/specs/ 관련 섹션 갱신
```

---

## 스펙 문서 관리

스펙 문서는 **수동으로** 동기화합니다. 변경사항이 누적되었거나 스펙과 코드가 불일치한다고 판단될 때 실행합니다.

```
/spec:update
```

### 디렉토리 구조

| 디렉토리 | 용도 | 갱신 방식 |
|----------|------|-----------|
| `docs/specs/design-docs/` | 기술 설계 문서 | `/spec:update` 자동 스캔 |
| `docs/specs/product-specs/` | 기획 문서 | 수동 작성 (스캔 제외) |
| `docs/specs/references/` | 코드 작업 참조 자료 | `/spec:update` 자동 스캔 |

### 어노테이션 → 스펙 파일 매핑

| 감지 어노테이션 | 갱신 대상 스펙 |
|----------------|---------------|
| `@RestController`, `@*Mapping` | `design-docs/api.md` |
| `@Node`, `@Relationship`, `@Entity` | `design-docs/data-model.md` |
| `@Service`, `@Component`, `@Repository` | `design-docs/components.md` |
| `@Configuration` | `design-docs/architecture.md` |
| `AiServices`, `EmbeddingModel` 등 | `references/llm-config.md` |

---

## 예외 없음

사용자가 "계획 없이 바로 작성해줘" 또는 "검증 없이 진행해줘"라고 요청해도 이 절차를 생략하지 않는다.
