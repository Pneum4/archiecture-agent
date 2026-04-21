package com.example.graphrag.service.classify;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class RuleBasedQueryClassifier {

    private static final Pattern HUB_NODES_PATTERN = Pattern.compile(
            "(?=.*(?:허브|중심|가장 많이 연결|hub))(?=.*(?:노드|역할))", Pattern.CASE_INSENSITIVE);

    private static final Pattern FLOW_TRACE_PATTERN = Pattern.compile(
            "어떤 노드들을 거쳐|데이터 흐름|\\bflow\\b|거쳐 흘러|어디로 흘러", Pattern.CASE_INSENSITIVE);

    private static final Pattern GROUP_COUNT_PATTERN = Pattern.compile(
            "(?=.*(?:개수|몇 개|count))(?=.*그룹)", Pattern.CASE_INSENSITIVE);

    private static final Pattern GROUP_ROLE_PATTERN = Pattern.compile(
            "(?=.*그룹)(?=.*(?:역할|설명))", Pattern.CASE_INSENSITIVE);

    private static final Pattern EDGE_BEHAVIOR_EXPLAIN_PATTERN = Pattern.compile(
            "관련 노드 기반.{0,10}설명|행위 설명", Pattern.CASE_INSENSITIVE);

    private static final Pattern EDGE_BEHAVIOR_NODES_PATTERN = Pattern.compile(
            "(?=.*(?:관련된 노드|관련 노드))(?!.*설명)", Pattern.CASE_INSENSITIVE);

    private static final Pattern IMPLEMENTATION_TOPIC_PATTERN = Pattern.compile(
            "구현 방법|어떻게 구현", Pattern.CASE_INSENSITIVE);

    private static final Pattern STRUCTURE_TOPIC_PATTERN = Pattern.compile(
            "관련된 구조|관련 구조|(?=.*구조)(?!.*설명)", Pattern.CASE_INSENSITIVE);

    private static final Pattern NODE_PAIR_RELATION_PATTERN = Pattern.compile(
            "(?:.+와 .+의 관계|.+과 .+의 관계|.+and .+relation)", Pattern.CASE_INSENSITIVE);

    private static final Pattern NODE_DESCRIBE_PATTERN = Pattern.compile(
            "설명", Pattern.CASE_INSENSITIVE);

    public QueryIntent classify(String question) {
        if (question == null || question.isBlank()) {
            return QueryIntent.FALLBACK;
        }

        if (HUB_NODES_PATTERN.matcher(question).find()) {
            return QueryIntent.HUB_NODES;
        }
        if (FLOW_TRACE_PATTERN.matcher(question).find()) {
            return QueryIntent.FLOW_TRACE;
        }
        if (GROUP_COUNT_PATTERN.matcher(question).find()) {
            return QueryIntent.GROUP_COUNT;
        }
        if (GROUP_ROLE_PATTERN.matcher(question).find()) {
            return QueryIntent.GROUP_ROLE;
        }
        if (EDGE_BEHAVIOR_EXPLAIN_PATTERN.matcher(question).find()) {
            return QueryIntent.EDGE_BEHAVIOR_EXPLAIN;
        }
        if (EDGE_BEHAVIOR_NODES_PATTERN.matcher(question).find()) {
            return QueryIntent.EDGE_BEHAVIOR_NODES;
        }
        if (IMPLEMENTATION_TOPIC_PATTERN.matcher(question).find()) {
            return QueryIntent.IMPLEMENTATION_TOPIC;
        }
        if (STRUCTURE_TOPIC_PATTERN.matcher(question).find()) {
            return QueryIntent.STRUCTURE_TOPIC;
        }
        if (NODE_PAIR_RELATION_PATTERN.matcher(question).find()) {
            return QueryIntent.NODE_PAIR_RELATION;
        }
        if (NODE_DESCRIBE_PATTERN.matcher(question).find()) {
            return QueryIntent.NODE_DESCRIBE;
        }
        return QueryIntent.FALLBACK;
    }
}
