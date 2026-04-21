package com.example.graphrag.service.retrieve;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.filter.MetadataFilterBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class VectorRetriever {

    private final EmbeddingModel embeddingModel;
    private final EmbeddingStore<TextSegment> embeddingStore;
    private final Driver driver;

    @Value("${graphrag.retriever.topK:6}")
    private int topK;

    public List<ScoredResult> findSimilarNodes(String archId, String query) {
        return findSimilar(archId, query, "node");
    }

    public List<ScoredResult> findSimilarEdges(String archId, String query) {
        return findSimilar(archId, query, "edge");
    }

    private List<ScoredResult> findSimilar(String archId, String query, String kind) {
        var queryEmbedding = embeddingModel.embed(query).content();
        var filter = MetadataFilterBuilder.metadataKey("archId").isEqualTo(archId)
                .and(MetadataFilterBuilder.metadataKey("kind").isEqualTo(kind));

        var request = EmbeddingSearchRequest.builder()
                .queryEmbedding(queryEmbedding)
                .maxResults(topK)
                .filter(filter)
                .build();

        List<EmbeddingMatch<TextSegment>> matches = embeddingStore.search(request).matches();
        log.info("Vector search: kind={}, archId={}, hits={}", kind, archId, matches.size());
        log.debug("Vector search query='{}'", query);

        List<String> refIds = matches.stream()
                .map(m -> m.embedded().metadata().getString("refId"))
                .toList();

        if (refIds.isEmpty()) {
            return List.of();
        }

        return hydrateResults(kind, refIds, matches);
    }

    private List<ScoredResult> hydrateResults(String kind, List<String> refIds,
                                               List<EmbeddingMatch<TextSegment>> matches) {
        Map<String, Double> scoreMap = new java.util.HashMap<>();
        for (EmbeddingMatch<TextSegment> m : matches) {
            String refId = m.embedded().metadata().getString("refId");
            scoreMap.put(refId, m.score());
        }

        List<ScoredResult> results = new ArrayList<>();

        try (Session session = driver.session()) {
            if ("node".equals(kind)) {
                var result = session.run("""
                    MATCH (n:Node) WHERE n.compositeId IN $ids
                    OPTIONAL MATCH (n)-[:BELONGS_TO]->(g:Group)
                    RETURN n, g
                    """, Map.of("ids", refIds));
                while (result.hasNext()) {
                    var r = result.next();
                    var n = r.get("n").asNode();
                    String refId = n.get("compositeId").asString();
                    String snippet = n.get("label").asString() + " — " + n.get("description").asString();
                    results.add(new ScoredResult(
                            "node", n.get("nodeId").asString(), n.get("label").asString(),
                            snippet, scoreMap.getOrDefault(refId, 0.0)
                    ));
                }
            } else if ("edge".equals(kind)) {
                var result = session.run("""
                    MATCH (et:EdgeText) WHERE et.compositeId IN $ids
                    RETURN et
                    """, Map.of("ids", refIds));
                while (result.hasNext()) {
                    var r = result.next();
                    var et = r.get("et").asNode();
                    String refId = et.get("compositeId").asString();
                    String snippet = et.get("fromNodeId").asString() + " -- "
                            + et.get("label").asString() + " --> " + et.get("toNodeId").asString()
                            + ": " + et.get("description").asString();
                    results.add(new ScoredResult(
                            "edge", et.get("compositeId").asString(), et.get("label").asString(),
                            snippet, scoreMap.getOrDefault(refId, 0.0)
                    ));
                }
            }
        }
        return results;
    }

    public record ScoredResult(String type, String id, String label, String snippet, double score) {}
}
