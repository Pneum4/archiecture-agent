package com.example.graphrag.service;

import com.example.graphrag.dto.GraphPayload;
import com.example.graphrag.dto.IngestRequest;
import com.example.graphrag.exception.IngestionException;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.filter.MetadataFilterBuilder;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class IngestionService {

    private final Driver driver;
    private final EmbeddingModel embeddingModel;
    private final EmbeddingStore<TextSegment> embeddingStore;
    private final IngestionLockRegistry lockRegistry;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public IngestionService(Driver driver,
                            EmbeddingModel embeddingModel,
                            EmbeddingStore<TextSegment> embeddingStore,
                            IngestionLockRegistry lockRegistry,
                            TransactionTemplate transactionTemplate) {
        this.driver = driver;
        this.embeddingModel = embeddingModel;
        this.embeddingStore = embeddingStore;
        this.lockRegistry = lockRegistry;
        this.transactionTemplate = transactionTemplate;
    }

    public Map<String, Object> ingest(IngestRequest req) {
        String archId = buildArchId(req.getUsername(), req.getRepo());
        lockRegistry.acquire(archId);
        try {
            // JPA TX: 기존 임베딩 삭제
            embeddingStore.removeAll(MetadataFilterBuilder.metadataKey("archId").isEqualTo(archId));

            // Neo4j TX: 그래프 순수 적재
            transactionTemplate.execute(status -> {
                purgeGraphOnly(archId);
                persistGraph(archId, req);
                precomputeDegrees(archId);
                return null;
            });

            // JPA TX: 신규 임베딩 적재
            persistEmbeddings(archId, req);

            long groupCount = countLabel(archId, "CONTAINS_GROUP");
            long nodeCount = countLabel(archId, "CONTAINS_NODE");
            long edgeCount = countEdges(archId);
            log.info("Ingestion complete: archId={}, groups={}, nodes={}, edges={}",
                    archId, groupCount, nodeCount, edgeCount);
            return Map.of(
                    "archId", archId,
                    "groupCount", groupCount,
                    "nodeCount", nodeCount,
                    "edgeCount", edgeCount
            );
        } catch (Exception e) {
            log.warn("Ingestion failed for archId={}, attempting embedding compensation", archId);
            try {
                embeddingStore.removeAll(MetadataFilterBuilder.metadataKey("archId").isEqualTo(archId));
            } catch (Exception ce) {
                log.warn("Compensation removeAll failed for archId={}", archId, ce);
                e.addSuppressed(ce);
            }
            throw new IngestionException("Ingestion failed for archId=" + archId, e);
        } finally {
            lockRegistry.release(archId);
        }
    }

    public void delete(String archId) {
        lockRegistry.acquire(archId);
        try {
            // JPA TX: 임베딩 먼저 삭제 (멱등 — 없어도 no-op)
            embeddingStore.removeAll(MetadataFilterBuilder.metadataKey("archId").isEqualTo(archId));

            // Neo4j TX: 그래프 삭제
            transactionTemplate.execute(status -> {
                purgeGraphOnly(archId);
                return null;
            });
            log.info("Deleted archId={}", archId);
        } catch (Exception e) {
            throw new IngestionException("Delete failed for archId=" + archId, e);
        } finally {
            lockRegistry.release(archId);
        }
    }

    private void purgeGraphOnly(String archId) {
        try (Session session = driver.session()) {
            // Step i: EdgeText 정리
            session.run("""
                MATCH (a:Architecture {id:$archId})-[:CONTAINS_NODE]->(n)
                      <-[:DESCRIBES_EDGE]-(et:EdgeText)
                DETACH DELETE et
                """, Map.of("archId", archId));

            // Step ii: 그래프 정리
            session.run("""
                MATCH (a:Architecture {id:$archId})
                OPTIONAL MATCH (a)-[:CONTAINS_NODE|CONTAINS_GROUP]->(x)
                DETACH DELETE a, x
                """, Map.of("archId", archId));
        }
    }

    private void persistGraph(String archId, IngestRequest req) {
        try (Session session = driver.session()) {
            // Architecture MERGE
            session.run("""
                MERGE (a:Architecture {id:$archId})
                SET a.username=$username, a.repo=$repo,
                    a.lastAttempt=$attempt, a.rawText=$rawText,
                    a.ingestedAt=timestamp()
                """, Map.of(
                    "archId", archId,
                    "username", req.getUsername(),
                    "repo", req.getRepo(),
                    "attempt", req.getAttempt() != null ? req.getAttempt() : "",
                    "rawText", req.getGraph().getRawText() != null ? req.getGraph().getRawText() : ""
            ));

            // Groups MERGE
            for (GraphPayload.GroupDto g : req.getGraph().getGroups()) {
                String compositeId = archId + ":" + g.getId();
                session.run("""
                    MATCH (a:Architecture {id:$archId})
                    MERGE (g:Group {compositeId:$compositeId})
                    SET g.groupId=$groupId, g.label=$label, g.description=$desc
                    MERGE (a)-[:CONTAINS_GROUP]->(g)
                    """, Map.of(
                        "archId", archId,
                        "compositeId", compositeId,
                        "groupId", g.getId() != null ? g.getId() : "",
                        "label", g.getLabel() != null ? g.getLabel() : "",
                        "desc", g.getDescription() != null ? g.getDescription() : ""
                ));
            }

            // Nodes MERGE
            for (GraphPayload.NodeDto n : req.getGraph().getNodes()) {
                String compositeId = archId + ":" + n.getId();
                session.run("""
                    MATCH (a:Architecture {id:$archId})
                    MERGE (n:Node {compositeId:$compositeId})
                    SET n.nodeId=$nodeId, n.label=$label, n.type=$type,
                        n.description=$desc, n.path=$path, n.shape=$shape,
                        n.missingRef=false, n.degree=0
                    MERGE (a)-[:CONTAINS_NODE]->(n)
                    """, Map.of(
                        "archId", archId,
                        "compositeId", compositeId,
                        "nodeId", n.getId() != null ? n.getId() : "",
                        "label", n.getLabel() != null ? n.getLabel() : "",
                        "type", n.getType() != null ? n.getType() : "",
                        "desc", n.getDescription() != null ? n.getDescription() : "",
                        "path", n.getPath() != null ? n.getPath() : "",
                        "shape", n.getShape() != null ? n.getShape() : ""
                ));

                if (n.getGroupId() != null && !n.getGroupId().isBlank()) {
                    String groupCompositeId = archId + ":" + n.getGroupId().trim();
                    session.run("""
                        MATCH (n:Node {compositeId:$nodeCompositeId})
                        MATCH (g:Group {compositeId:$groupCompositeId})
                        MERGE (n)-[:BELONGS_TO]->(g)
                        """, Map.of(
                            "nodeCompositeId", compositeId,
                            "groupCompositeId", groupCompositeId
                    ));
                } else {
                    log.warn("Node {} has no groupId — orphan node", n.getId());
                }
            }

            // Edges MERGE
            for (GraphPayload.EdgeDto e : req.getGraph().getEdges()) {
                String edgeId = sha1(archId + e.getFrom() + e.getTo() + e.getLabel());
                String fromCompositeId = archId + ":" + e.getFrom();
                String toCompositeId = archId + ":" + e.getTo();
                String edgeCompositeId = archId + ":" + edgeId;

                session.run("""
                    MATCH (from:Node {compositeId:$fromId})
                    MATCH (to:Node {compositeId:$toId})
                    MERGE (from)-[r:CONNECTS_TO {edgeId:$edgeId}]->(to)
                    SET r.label=$label, r.description=$desc, r.style=$style
                    """, Map.of(
                        "fromId", fromCompositeId,
                        "toId", toCompositeId,
                        "edgeId", edgeId,
                        "label", e.getLabel() != null ? e.getLabel() : "",
                        "desc", e.getDescription() != null ? e.getDescription() : "",
                        "style", e.getStyle() != null ? e.getStyle() : ""
                ));

                session.run("""
                    MATCH (from:Node {compositeId:$fromId})
                    MATCH (to:Node {compositeId:$toId})
                    MERGE (et:EdgeText {compositeId:$etId})
                    SET et.fromNodeId=$fromNodeId, et.toNodeId=$toNodeId,
                        et.label=$label, et.description=$desc, et.style=$style
                    MERGE (et)-[:DESCRIBES_EDGE]->(from)
                    MERGE (et)-[:DESCRIBES_EDGE]->(to)
                    """, Map.of(
                        "fromId", fromCompositeId,
                        "toId", toCompositeId,
                        "etId", edgeCompositeId,
                        "fromNodeId", e.getFrom() != null ? e.getFrom() : "",
                        "toNodeId", e.getTo() != null ? e.getTo() : "",
                        "label", e.getLabel() != null ? e.getLabel() : "",
                        "desc", e.getDescription() != null ? e.getDescription() : "",
                        "style", e.getStyle() != null ? e.getStyle() : ""
                ));
            }
        }
    }

    private void precomputeDegrees(String archId) {
        try (Session session = driver.session()) {
            session.run("""
                MATCH (a:Architecture {id:$archId})-[:CONTAINS_NODE]->(n:Node)
                OPTIONAL MATCH (n)-[r:CONNECTS_TO]-()
                WITH n, count(r) AS d
                SET n.degree = d
                """, Map.of("archId", archId));
        }
    }

    private void persistEmbeddings(String archId, IngestRequest req) {
        List<TextSegment> segments = new ArrayList<>();

        for (GraphPayload.GroupDto g : req.getGraph().getGroups()) {
            String refId = archId + ":" + g.getId();
            String text = "[GROUP] " + nullSafe(g.getLabel()) + "\n" + nullSafe(g.getDescription());
            segments.add(TextSegment.from(text, Metadata.from(Map.of(
                    "archId", archId, "kind", "group", "refId", refId, "label", nullSafe(g.getLabel())
            ))));
        }

        for (GraphPayload.NodeDto n : req.getGraph().getNodes()) {
            String refId = archId + ":" + n.getId();
            String text = "[NODE] " + nullSafe(n.getLabel()) + " (" + nullSafe(n.getType()) + ")\n"
                    + nullSafe(n.getPath()) + "\n" + nullSafe(n.getDescription());
            segments.add(TextSegment.from(text, Metadata.from(Map.of(
                    "archId", archId, "kind", "node", "refId", refId, "label", nullSafe(n.getLabel())
            ))));
        }

        for (GraphPayload.EdgeDto e : req.getGraph().getEdges()) {
            String refId = archId + ":" + sha1(archId + e.getFrom() + e.getTo() + e.getLabel());
            String fromLabel = resolveNodeLabel(req, e.getFrom());
            String toLabel = resolveNodeLabel(req, e.getTo());
            String text = "[EDGE] " + fromLabel + " -- " + nullSafe(e.getLabel()) + " --> " + toLabel
                    + "\n" + nullSafe(e.getDescription());
            segments.add(TextSegment.from(text, Metadata.from(Map.of(
                    "archId", archId, "kind", "edge", "refId", refId, "label", nullSafe(e.getLabel())
            ))));
        }

        if (!segments.isEmpty()) {
            log.info("Embedding 생성 시작: archId={}, segments={}(groups={}, nodes={}, edges={})",
                    archId, segments.size(),
                    req.getGraph().getGroups().size(),
                    req.getGraph().getNodes().size(),
                    req.getGraph().getEdges().size());
            List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
            embeddingStore.addAll(embeddings, segments);
            log.info("Embedding 적재 완료: archId={}, count={}", archId, segments.size());
        }
    }

    private String resolveNodeLabel(IngestRequest req, String nodeId) {
        if (nodeId == null) return "";
        return req.getGraph().getNodes().stream()
                .filter(n -> nodeId.equals(n.getId()))
                .map(n -> n.getLabel() != null ? n.getLabel() : nodeId)
                .findFirst()
                .orElse(nodeId);
    }

    private long countLabel(String archId, String relType) {
        try (Session session = driver.session()) {
            return session.run(
                    "MATCH (a:Architecture {id:$archId})-[:" + relType + "]->(x) RETURN count(x)",
                    Map.of("archId", archId)
            ).single().get(0).asLong();
        }
    }

    private long countEdges(String archId) {
        try (Session session = driver.session()) {
            return session.run("""
                MATCH (a:Architecture {id:$archId})-[:CONTAINS_NODE]->(n)-[r:CONNECTS_TO]->()
                RETURN count(r)
                """, Map.of("archId", archId)).single().get(0).asLong();
        }
    }

    public static String buildArchId(String username, String repo) {
        return username + "__" + repo;
    }

    private String nullSafe(String s) {
        return s != null ? s : "";
    }

    private String sha1(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] hash = md.digest(input.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
