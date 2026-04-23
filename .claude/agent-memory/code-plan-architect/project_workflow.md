---
name: GraphRAG 코드 작성 워크플로우
description: 모든 코드 작성 전 필수 2단계 절차 (계획 → 검토)
type: project
---

코드 작성 전 반드시 아래 2단계를 완료해야 함:
1. code-plan-architect 에이전트 호출 → `docs/plans/<YYYY-MM-DD>-<feature-name>.md` 생성
2. `/codex:adversarial-review` 실행 → APPROVED 판정 후에만 코드 작성 허용

**Why:** CLAUDE.md에 명시된 필수 워크플로우. 계획 없이 코드 작성 불가.
**How to apply:** 사용자가 기능 구현을 요청하면 항상 계획 문서 작성 먼저. 검토 없이 코드 작성 제안 금지.
