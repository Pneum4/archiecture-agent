**1. 그룹 기반 질의**
*   **그룹 역할 및 설명 (`GROUP_ROLE`)**: "Client Presentation Layer 그룹의 역할".
*   **그룹 구성 집계 (`GROUP_COUNT`)**: "Client Presentation Layer 그룹에 포함된 노드 개수".

**2. 설명 및 구조 질의**
*   **단일 노드 설명 (`NODE_DESCRIBE`)**: "Next.js Frontend UI를 설명해줘".
*   **양자 관계 설명 (`NODE_PAIR_RELATION`)**: "A와 B의 관계 설명".
*   **주제 기반 구조 탐색 (`STRUCTURE_TOPIC`)**: "diagram visualization 관련 구조".
*   **주제 기반 구현 방법 (`IMPLEMENTATION_TOPIC`)**: "diagram visualization 구현 방법".

**3. 관계 기반 질의**
*   **엣지 레이블/설명 기반 노드 탐색 (`EDGE_BEHAVIOR_NODES`)**: "Verifies user permissions 행위 관련 노드".
*   **주변 노드 기반 행위 설명 (`EDGE_BEHAVIOR_EXPLAIN`)**: "관련 노드 기반 행위 설명" 또는 "관련 노드 기반으로 Verifies user permissions 설명".

**4. 위상(Topology) 질의 (신규)**
*   **허브 식별 (`HUB_NODES`)**: "많은 연결을 가지고 중심이 되는 '허브' 역할의 노드는 무엇이며 어떤 기능을 수행하나요?".
*   **데이터 흐름 추적 (`FLOW_TRACE`)**: "사용자가 특정 요청을 보내면(예: Login Request) 데이터가 어떤 노드들을 거쳐 흘러가나요?" 또는 "Login Request 이후 데이터가 어떤 노드들을 거쳐".

**5. 폴백 (Fallback)**
*   **기타 질의 (`FALLBACK`)**: 특정 예시 문장은 명시되어 있지 않으나, 위의 10가지 매칭 힌트(키워드 및 패턴)에 모두 해당하지 않아 하이브리드 검색으로 넘어가는 일반적인 질문 형태입니다.