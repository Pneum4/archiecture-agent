---
description: 프로젝트 소스 전체를 스캔하여 docs/specs/ 하위 문서를 현재 코드 상태에 맞게 동기화합니다. 변경사항이 누적되었거나 스펙과 코드가 불일치할 때 수동으로 실행합니다.
---

당신은 GraphRAG 프로젝트의 스펙 문서 동기화 담당입니다.

## 스펙 디렉토리 구조

```
docs/specs/
├── design-docs/   ← 기술 설계 문서 (코드에서 자동 갱신)
├── product-specs/ ← 기획 문서 (수동 작성, 코드 스캔 대상 아님)
└── references/    ← 코드 작업 시 참조 자료 (설정·라이브러리 등)
```

## 실행 컨텍스트

$ARGUMENTS

인자가 없으면 `src/main/java/` 전체를 스캔합니다.
특정 파일 경로가 전달되면 해당 파일만 처리합니다.

---

## 처리 대상 및 갱신 규칙

### design-docs/ — 소스 코드 스캔으로 갱신

`src/main/java/**/*.java` 파일을 Glob으로 수집하고 어노테이션을 탐지합니다.

| 탐지 어노테이션 | 갱신 파일 |
|----------------|-----------|
| `@RestController`, `@Controller`, `@*Mapping` | `design-docs/api.md` |
| `@Node`, `@Relationship`, `@Entity` | `design-docs/data-model.md` |
| `@Service`, `@Component`, `@Repository` | `design-docs/components.md` |
| `@Configuration`, `@SpringBootApplication` | `design-docs/architecture.md` |

### references/ — 설정 파일 및 LLM 통합 반영

`src/main/resources/application.properties`, LangChain4j 관련 클래스 변경 시 갱신:

| 탐지 대상 | 갱신 파일 |
|-----------|-----------|
| `AiServices`, `ChatLanguageModel`, `EmbeddingModel`, `EmbeddingStore` | `references/llm-config.md` |
| `application.properties` (langchain4j.*, spring.neo4j.*, spring.datasource.*) | `references/llm-config.md` |

### product-specs/ — 스캔 제외

기획 문서는 코드 스캔 대상이 아닙니다. 이 디렉토리는 건드리지 않습니다.

---

## 실행 절차

1. `src/main/java/**/*.java` 파일 전체를 Glob으로 수집
2. 각 파일을 읽고 어노테이션 기반으로 분류
3. 영향받는 스펙 파일만 선택적으로 Read → Edit
4. 각 수정된 파일의 `> 최종 갱신` 타임스탬프 업데이트
5. 처리 결과 요약 출력 (갱신 파일 수, 추가/수정/삭제 항목)

## 업데이트 원칙

- 스펙 파일을 **전체 재작성하지 않는다** — 변경된 섹션만 Edit
- 소스에서 사라진 항목은 `~~취소선~~`으로 deprecated 처리 후 제거 사유 명시
- `product-specs/` 파일은 절대 수정하지 않는다
