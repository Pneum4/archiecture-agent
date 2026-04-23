package com.example.graphrag.service.classify;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RuleBasedQueryClassifierTest {

    private final RuleBasedQueryClassifier classifier = new RuleBasedQueryClassifier();

    @Test
    void hubNodes_detected() {
        assertThat(classifier.classify("많은 연결을 가지고 중심이 되는 '허브' 역할의 노드는 무엇인가요?"))
                .isEqualTo(QueryIntent.HUB_NODES);
    }

    @Test
    void flowTrace_detected() {
        assertThat(classifier.classify("사용자가 Login Request를 보내면 데이터가 어떤 노드들을 거쳐 흘러가나요?"))
                .isEqualTo(QueryIntent.FLOW_TRACE);
    }

    @Test
    void groupCount_detected() {
        assertThat(classifier.classify("Client Presentation Layer 그룹에 포함된 노드 개수는?"))
                .isEqualTo(QueryIntent.GROUP_COUNT);
    }

    @Test
    void groupRole_detected() {
        assertThat(classifier.classify("Client Presentation Layer 그룹의 역할을 설명해줘"))
                .isEqualTo(QueryIntent.GROUP_ROLE);
    }

    @Test
    void edgeBehaviorExplain_detected() {
        assertThat(classifier.classify("관련 노드 기반으로 Verifies user permissions를 설명해줘"))
                .isEqualTo(QueryIntent.EDGE_BEHAVIOR_EXPLAIN);
    }

    @Test
    void edgeBehaviorNodes_detected() {
        assertThat(classifier.classify("Verifies user permissions 행위와 관련된 노드는?"))
                .isEqualTo(QueryIntent.EDGE_BEHAVIOR_NODES);
    }

    @Test
    void implementationTopic_detected() {
        assertThat(classifier.classify("diagram visualization 구현 방법은?"))
                .isEqualTo(QueryIntent.IMPLEMENTATION_TOPIC);
    }

    @Test
    void structureTopic_detected() {
        assertThat(classifier.classify("diagram visualization 관련 구조를 알려줘"))
                .isEqualTo(QueryIntent.STRUCTURE_TOPIC);
    }

    @Test
    void nodePairRelation_detected() {
        assertThat(classifier.classify("Next.js Frontend UI와 API Routes의 관계를 설명해줘"))
                .isEqualTo(QueryIntent.NODE_PAIR_RELATION);
    }

    @Test
    void nodeDescribe_detected() {
        assertThat(classifier.classify("Next.js Frontend UI를 설명해줘"))
                .isEqualTo(QueryIntent.NODE_DESCRIBE);
    }

    @Test
    void fallback_whenNoRuleMatches() {
        assertThat(classifier.classify("안녕하세요 반갑습니다"))
                .isEqualTo(QueryIntent.FALLBACK);
    }
}
