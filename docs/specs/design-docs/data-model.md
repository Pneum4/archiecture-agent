> 최종 갱신: 2026-04-22 | 관리: spec-updater 에이전트 자동 갱신

# 데이터 모델

## Neo4j 그래프 모델

### 노드 (@Node)

#### Architecture

> 패키지: `com.example.graphrag.domain.Architecture`  
> 레이블: `Architecture`

| 필드 | 타입 | 제약 | 설명 |
|------|------|------|------|
| `id` | String | PK (UNIQUE) | `username__repo` 형식 복합키 |
| `username` | String | - | GitHub 사용자명 |
| `repo` | String | - | 저장소명 |
| `lastAttempt` | String | - | 마지막 분석 시도 식별자 |
| `rawText` | String | - | 원본 다이어그램 텍스트 |
| `ingestedAt` | Long | - | 적재 타임스탬프 (epoch ms) |

관계:
| 관계 타입 | 방향 | 대상 | 설명 |
|-----------|------|------|------|
| `[:CONTAINS_GROUP]` | → | Group | 아키텍처가 포함하는 그룹 |
| `[:CONTAINS_NODE]` | → | NodeEntity | 아키텍처가 포함하는 노드 |

---

#### Group

> 패키지: `com.example.graphrag.domain.Group`  
> 레이블: `Group`

| 필드 | 타입 | 제약 | 설명 |
|------|------|------|------|
| `compositeId` | String | PK (UNIQUE) | `archId:groupId` 형식 |
| `groupId` | String | - | 원본 그룹 ID |
| `label` | String | - | 그룹 표시명 |
| `description` | String | - | 그룹 설명 |

---

#### NodeEntity

> 패키지: `com.example.graphrag.domain.NodeEntity`  
> 레이블: `Node`

| 필드 | 타입 | 제약 | 설명 |
|------|------|------|------|
| `compositeId` | String | PK (UNIQUE) | `archId:nodeId` 형식 |
| `nodeId` | String | - | 원본 노드 ID |
| `label` | String | - | 노드 표시명 |
| `type` | String | - | 노드 유형 |
| `description` | String | - | 노드 설명 |
| `path` | String | - | 코드 경로 등 참조 경로 |
| `shape` | String | - | 다이어그램 표현 형태 |
| `missingRef` | Boolean | 기본 false | 참조 노드 누락 여부 |
| `degree` | Integer | 기본 0 | 연결 엣지 수 (인입+인출, 사전 계산) |

관계:
| 관계 타입 | 방향 | 대상 | 설명 |
|-----------|------|------|------|
| `[:BELONGS_TO]` | → | Group | 소속 그룹 |
| `[:CONNECTS_TO]` | → | NodeEntity | 다른 노드로의 의존/호출 (ConnectsTo 속성 포함) |

---

#### EdgeText

> 패키지: `com.example.graphrag.domain.EdgeText`  
> 레이블: `EdgeText`  
> 용도: 엣지 텍스트의 풀텍스트 인덱스 검색용 보조 노드

| 필드 | 타입 | 제약 | 설명 |
|------|------|------|------|
| `compositeId` | String | PK (UNIQUE) | `archId:sha1(archId+from+to+label)` |
| `fromNodeId` | String | - | 출발 노드 원본 ID |
| `toNodeId` | String | - | 도착 노드 원본 ID |
| `label` | String | - | 엣지 레이블 |
| `description` | String | - | 엣지 설명 |
| `style` | String | - | 다이어그램 스타일 |

관계:
| 관계 타입 | 방향 | 대상 | 설명 |
|-----------|------|------|------|
| `[:DESCRIBES_EDGE]` | → | NodeEntity | 이 EdgeText가 설명하는 from/to 노드 |

---

### 관계 속성 (@RelationshipProperties)

#### ConnectsTo

> 패키지: `com.example.graphrag.domain.ConnectsTo`  
> 관계 타입: `CONNECTS_TO` (NodeEntity → NodeEntity)

| 필드 | 타입 | 설명 |
|------|------|------|
| `id` | Long | 내부 관계 ID |
| `edgeId` | String | SHA-1 기반 고유 엣지 ID |
| `label` | String | 엣지 레이블 |
| `description` | String | 엣지 설명 |
| `style` | String | 다이어그램 스타일 |

---

### 풀텍스트 인덱스

| 인덱스명 | 대상 레이블 | 대상 속성 |
|---------|------------|---------|
| `nodeLabelFulltext` | Node | `label`, `type`, `description` |
| `groupLabelFulltext` | Group | `label`, `description` |
| `edgeLabelFulltext` | EdgeText | `label`, `description` |

---

### 벡터 인덱스 (EmbeddingStore)

| 항목 | 값 |
|------|-----|
| 구현체 | `Neo4jEmbeddingStore` |
| 인덱스명 | `graphrag_embeddings` |
| 노드 레이블 | `Embedding` |
| 임베딩 차원 | 3072 (`text-embedding-3-large`) |
| 유사도 함수 | cosine |
| 메타데이터 | `archId`, `kind`(group/node/edge), `refId`, `label` |

임베딩 세그먼트 포맷:
- Group: `[GROUP] {label}\n{description}`
- Node: `[NODE] {label} ({type})\n{path}\n{description}`
- Edge: `[EDGE] {fromLabel} -- {edgeLabel} --> {toLabel}\n{description}`

---

## 데이터 소스 설정

| 소스 | 드라이버 | URL |
|------|---------|-----|
| Neo4j | Spring Data Neo4j (bolt) | `bolt://localhost:7687` |

~~PostgreSQL~~ — 미사용 (초기 설계에서 제거됨)
