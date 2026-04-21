# GraphRAG Agent Pipeline 보고서

> 작성일: 2026-04-20  
> 프로젝트: GraphRAG (Spring Boot + Neo4j + LangChain4j)

---

## 1. 개요

이 프로젝트는 코드 품질과 아키텍처 무결성을 보장하기 위해 **2단계 에이전트 파이프라인**을 구성하고 있습니다. 개발자가 코드 작성을 요청하면, Claude Code가 자동으로 계획 수립 → 적대적 검증 → 코드 작성 순서를 강제합니다.

파이프라인의 핵심 목표는 다음과 같습니다:
- 무계획 코드 작성 방지
- 아키텍처 허점을 코드 작성 전에 발견
- 모든 구현에 검증 가능한 감사 추적(audit trail) 유지

---

## 2. 파이프라인 구조

```
사용자 코드 작성 요청
        │
        ▼
┌───────────────────────┐
│  1단계: 계획 수립      │  code-plan-architect 서브에이전트
│  (code-plan-architect) │  → docs/plans/YYYY-MM-DD-feature.md 생성
└───────────┬───────────┘
            │
            ▼
┌───────────────────────┐
│  2단계: 적대적 검증    │  /codex:adversarial-review 슬래시 커맨드
│  (adversarial-review) │  → APPROVED: docs/plans/.reviewed 마커 생성
│                       │  → REJECTED: 계획 수정 요청 (마커 미생성)
└───────────┬───────────┘
            │  (REJECTED 시 1단계로 복귀)
            ▼
┌───────────────────────┐
│  PreToolUse Hook 검사  │  check-plan.ps1
│  (자동 실행)           │  → 두 단계 완료 여부 파일 시스템으로 검증
└───────────┬───────────┘
            │
            ▼
       코드 작성 허용
     (Edit / Write 도구)
```

---

## 3. 구성 요소

### 3.1 1단계: `code-plan-architect` 서브에이전트

| 항목 | 내용 |
|------|------|
| 파일 위치 | `.claude/agents/code-plan-architect.md` |
| 호출 시점 | 사용자가 코드 작성을 요청할 때 Claude가 자동 선택 |
| 출력물 | `docs/plans/YYYY-MM-DD-<feature-name>.md` |
| 모델 | Claude Sonnet |

**계획서 구성 섹션:**
1. 요구사항 분석 — 목표, 입출력, 제약 조건, 예상 엣지 케이스
2. 설계 개요 — 아키텍처 접근법, 패턴, 의존성
3. 컴포넌트/모듈 구조 — 클래스·인터페이스·데이터 흐름
4. 단계별 구현 계획 — 순서가 있는 구현 스텝
5. 리스크 및 고려사항 — 성능, 보안, 확장성
6. 완료 기준 — 테스트 전략, 예상 결과물

---

### 3.2 2단계: `/codex:adversarial-review` 슬래시 커맨드

| 항목 | 내용 |
|------|------|
| 파일 위치 | `.claude/commands/codex/adversarial-review.md` |
| 호출 방식 | 슬래시 커맨드 (수동 또는 CLAUDE.md 규칙에 의해 실행) |
| 입력 | 계획서 파일 경로 + 검토 지시 |
| 출력 | 리뷰 결과 + (APPROVED 시) `docs/plans/.reviewed` 마커 |

**5개 비판 관점:**

| 관점 | 점검 항목 |
|------|-----------|
| 논리적 허점 | 아키텍처 모순, 순환 의존, 책임 중복 |
| 엣지 케이스 | null/empty/overflow 미처리, 동시성 문제 |
| 보안 취약점 | 인증·인가 부재, SQL 주입, 민감 데이터 노출 |
| 성능 문제 | N+1 쿼리, 무한 재귀, 스케일링 병목 |
| 의존성 위험 | SPOF, 외부 API 의존도, 버전 충돌 가능성 |

**판정 기준:**
- `APPROVED`: BLOCKER 없음 → `docs/plans/.reviewed` 마커 생성
- `REJECTED`: BLOCKER 1개 이상 → 마커 미생성, 계획 수정 요청

**리뷰 출력 형식:**
```
## Adversarial Review — [파일명]

### 🔴 BLOCKER (치명적 결함)
- ...

### 🟡 WARNING (개선 권고)
- ...

### 🟢 STRENGTH (계획의 강점)
- ...

### 판정: APPROVED / REJECTED
사유: ...
```

---

### 3.3 PreToolUse Hook (`check-plan.ps1`)

| 항목 | 내용 |
|------|------|
| 파일 위치 | `.claude/hooks/check-plan.ps1` |
| 등록 위치 | `.claude/settings.json` |
| 트리거 | `Edit` 또는 `Write` 도구 호출 직전 |
| 런타임 | PowerShell 5.1 (Windows) |

**검사 로직:**

```
1. 대상 파일이 docs/plans/ 내부인가?
   YES → 허용 (계획서·마커 파일 생성 자체를 막지 않음)
   NO  → 아래 검사 진행

2. docs/plans/*.md 파일이 존재하는가?
   NO  → 차단: "[1단계 미완료] code-plan-architect 실행 필요"

3. docs/plans/.reviewed 마커가 존재하는가?
   NO  → 차단: "[2단계 미완료] /codex:adversarial-review 실행 필요"

4. 모두 통과 → 허용
```

**Hook 설정 (`settings.json`):**
```json
{
  "hooks": {
    "PreToolUse": [
      {
        "matcher": "Write|Edit",
        "hooks": [
          {
            "type": "command",
            "command": "powershell.exe -NonInteractive -File .claude/hooks/check-plan.ps1",
            "timeout": 10,
            "statusMessage": "계획 파일 확인 중..."
          }
        ]
      }
    ]
  }
}
```

---

## 4. 파일 시스템 구조

```
프로젝트 루트/
├── .claude/
│   ├── agents/
│   │   └── code-plan-architect.md   # 1단계 에이전트 정의
│   ├── commands/
│   │   └── codex/
│   │       └── adversarial-review.md  # 2단계 슬래시 커맨드
│   ├── hooks/
│   │   └── check-plan.ps1           # PreToolUse 검사 스크립트
│   └── settings.json                # Hook 등록 설정
├── docs/
│   └── plans/
│       ├── YYYY-MM-DD-feature.md    # (생성됨) 계획서
│       └── .reviewed                # (생성됨) 검증 완료 마커
└── CLAUDE.md                        # 파이프라인 규칙 (항상 로드됨)
```

**`.reviewed` 마커 파일 예시:**
```
reviewed_at: 2026-04-20T10:30:00Z
plan_file: docs/plans/2026-04-20-graph-node-save.md
verdict: APPROVED
blockers_found: 0
warnings_found: 2
```

---

## 5. 사용법

### 5.1 기본 흐름

**사용자가 할 일: 코드 작성 요청만 하면 됩니다.**

```
사용자: "Neo4j에 GraphNode를 저장하는 Repository 클래스를 만들어줘"
```

Claude Code가 자동으로:
1. `code-plan-architect` 에이전트를 실행해 계획서를 `docs/plans/`에 저장
2. `/codex:adversarial-review`를 실행해 계획서를 검증
3. APPROVED이면 코드 작성, REJECTED이면 계획 수정 후 재검증

---

### 5.2 `/codex:adversarial-review` 수동 실행

계획서 작성 후 직접 검증을 실행할 수 있습니다:

```
/codex:adversarial-review "docs/plans/2026-04-20-feature.md에 명시된 아키텍처의 논리적 허점과 엣지 케이스를 비판해."
```

---

### 5.3 REJECTED 처리 절차

검증이 REJECTED될 경우:

1. 리뷰 결과에서 🔴 BLOCKER 항목을 확인한다.
2. `docs/plans/<파일명>.md` 계획서를 해당 항목에 맞게 수정한다.
3. `/codex:adversarial-review`를 다시 실행한다.
4. APPROVED가 될 때까지 반복한다.

---

### 5.4 새 기능 개발 시 파이프라인 초기화

새로운 기능을 시작할 때 `.reviewed` 마커를 삭제하면 파이프라인이 초기화됩니다:

```bash
rm docs/plans/.reviewed
```

이후 새 계획서 작성 → 검증 → 코드 작성 흐름을 다시 진행합니다.

---

## 6. 설계 결정 사항

### Q. 왜 Hook으로 파일 시스템을 검사하는가?

LLM 기반의 행동 규칙(CLAUDE.md)만으로는 Claude가 실수로 절차를 건너뛸 가능성이 있습니다. Hook은 `Edit`/`Write` 도구 호출 전에 **파일 시스템 상태를 직접 검사**하므로, Claude의 판단과 무관하게 강제됩니다.

### Q. 왜 `.reviewed` 마커 파일을 별도로 두는가?

검증 통과 여부를 계획서 파일 내용으로 판단하면 Hook이 파일 내용을 파싱해야 합니다. 별도 마커 파일은 `Test-Path` 한 번으로 검사할 수 있어 Hook이 단순하고 빠르게 유지됩니다.

### Q. docs/plans/ 쓰기는 왜 항상 허용하는가?

Hook이 `docs/plans/`에 대한 쓰기도 차단하면 계획서 파일 자체를 생성할 수 없는 교착 상태(deadlock)가 발생합니다. 파이프라인의 입력물(계획서)과 중간 산출물(`.reviewed`)을 생성하는 경로는 항상 열어 두어야 합니다.

---

## 7. 트러블슈팅

| 증상 | 원인 | 해결 |
|------|------|------|
| 모든 Edit이 차단됨 | `.reviewed` 마커 없음 | `/codex:adversarial-review` 실행 |
| Hook이 실행되지 않음 | settings.json 미로드 | Claude Code 재시작 또는 `/hooks` 실행 |
| REJECTED가 반복됨 | 계획서에 BLOCKER 수준 결함 | 리뷰 결과의 🔴 항목을 계획서에 반영 후 재실행 |
| docs/plans/ 경로 차단됨 | check-plan.ps1 경로 매칭 오류 | `$fp -match "docs.plans"` 패턴 확인 |
