# GraphRAG Project

## 핵심 워크플로우

모든 코드 작성 시 반드시 `docs/guidelines/code-guidelines.md`에 정의된 2단계 절차(계획 수립 및 검증)를 준수할 것.

1. `code-plan-architect` 에이전트 호출 → `docs/plans/<YYYY-MM-DD>-<feature-name>.md` 생성
2. `/codex:adversarial-review` 실행 → APPROVED 판정 후에만 코드 작성 허용

세부 절차, 스펙 문서 관리, 어노테이션 매핑은 `docs/guidelines/code-guidelines.md` 참조.
