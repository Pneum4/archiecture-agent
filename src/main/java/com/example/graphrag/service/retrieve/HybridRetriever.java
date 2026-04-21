package com.example.graphrag.service.retrieve;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class HybridRetriever {

    private final Driver driver;
    private final LuceneQuerySanitizer sanitizer;
    private final VectorRetriever vectorRetriever;

    @Value("${graphrag.retriever.topK:6}")
    private int topK;

    @Value("${graphrag.retriever.fulltextWeight:0.6}")
    private double fulltextWeight;

    @Value("${graphrag.retriever.vectorWeight:0.4}")
    private double vectorWeight;

    public List<VectorRetriever.ScoredResult> retrieve(String archId, String query) {
        List<VectorRetriever.ScoredResult> fulltextResults = fulltextSearch(archId, query);
        List<VectorRetriever.ScoredResult> vectorNodeResults = vectorRetriever.findSimilarNodes(archId, query);
        List<VectorRetriever.ScoredResult> vectorEdgeResults = vectorRetriever.findSimilarEdges(archId, query);

        Map<String, VectorRetriever.ScoredResult> merged = new LinkedHashMap<>();

        for (VectorRetriever.ScoredResult r : fulltextResults) {
            String key = r.type() + ":" + r.id();
            merged.merge(key, new VectorRetriever.ScoredResult(
                    r.type(), r.id(), r.label(), r.snippet(), r.score() * fulltextWeight
            ), (a, b) -> new VectorRetriever.ScoredResult(
                    a.type(), a.id(), a.label(), a.snippet(), a.score() + b.score()
            ));
        }

        for (VectorRetriever.ScoredResult r : vectorNodeResults) {
            String key = r.type() + ":" + r.id();
            merged.merge(key, new VectorRetriever.ScoredResult(
                    r.type(), r.id(), r.label(), r.snippet(), r.score() * vectorWeight
            ), (a, b) -> new VectorRetriever.ScoredResult(
                    a.type(), a.id(), a.label(), a.snippet(), a.score() + b.score()
            ));
        }

        for (VectorRetriever.ScoredResult r : vectorEdgeResults) {
            String key = r.type() + ":" + r.id();
            merged.merge(key, new VectorRetriever.ScoredResult(
                    r.type(), r.id(), r.label(), r.snippet(), r.score() * vectorWeight
            ), (a, b) -> new VectorRetriever.ScoredResult(
                    a.type(), a.id(), a.label(), a.snippet(), a.score() + b.score()
            ));
        }

        List<VectorRetriever.ScoredResult> ranked = new ArrayList<>(merged.values());
        ranked.sort(Comparator.comparingDouble(VectorRetriever.ScoredResult::score).reversed());

        List<VectorRetriever.ScoredResult> topResults = ranked.stream().limit(topK).toList();
        log.info("HybridRetriever: archId={}, merged={}, returned={}", archId, merged.size(), topResults.size());
        log.debug("HybridRetriever query='{}'", query);
        return topResults;
    }

    private List<VectorRetriever.ScoredResult> fulltextSearch(String archId, String query) {
        String lucene = sanitizer.escape(query);
        List<VectorRetriever.ScoredResult> results = new ArrayList<>();

        try (Session session = driver.session()) {
            // 노드 풀텍스트 검색
            var nodeResult = session.run("""
                CALL db.index.fulltext.queryNodes('nodeLabelFulltext', $lucene) YIELD node AS n, score
                WHERE (n)<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
                RETURN n.nodeId AS id, n.label AS label, n.description AS desc, score
                LIMIT 10
                """, Map.of("lucene", lucene, "archId", archId));
            while (nodeResult.hasNext()) {
                var r = nodeResult.next();
                results.add(new VectorRetriever.ScoredResult(
                        "node",
                        r.get("id").asString(),
                        r.get("label").asString(),
                        r.get("label").asString() + " — " + r.get("desc").asString(),
                        r.get("score").asDouble()
                ));
            }

            // 엣지 풀텍스트 검색
            var edgeResult = session.run("""
                CALL db.index.fulltext.queryNodes('edgeLabelFulltext', $lucene) YIELD node AS et, score
                WHERE EXISTS {
                  MATCH (et)-[:DESCRIBES_EDGE]->(x:Node)<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
                }
                RETURN et.compositeId AS id, et.label AS label, et.description AS desc, score
                LIMIT 10
                """, Map.of("lucene", lucene, "archId", archId));
            while (edgeResult.hasNext()) {
                var r = edgeResult.next();
                results.add(new VectorRetriever.ScoredResult(
                        "edge",
                        r.get("id").asString(),
                        r.get("label").asString(),
                        r.get("label").asString() + " — " + r.get("desc").asString(),
                        r.get("score").asDouble()
                ));
            }
        }
        return results;
    }
}
