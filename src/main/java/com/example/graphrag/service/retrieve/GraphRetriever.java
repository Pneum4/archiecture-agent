package com.example.graphrag.service.retrieve;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class GraphRetriever {

    private final Driver driver;
    private final LuceneQuerySanitizer sanitizer;

    public String groupRole(String archId, String groupLabel) {
        String lucene = sanitizer.escape(groupLabel);
        log.debug("groupRole: archId={}, lucene={}", archId, lucene);
        try (Session session = driver.session()) {
            var result = session.run("""
                CALL db.index.fulltext.queryNodes('groupLabelFulltext', $lucene) YIELD node, score
                WITH node AS g, score
                WHERE (g)<-[:CONTAINS_GROUP]-(:Architecture {id:$archId})
                ORDER BY score DESC LIMIT 1
                RETURN g.description AS description, g.label AS label
                """, Map.of("lucene", lucene, "archId", archId));
            if (result.hasNext()) {
                Record r = result.next();
                return "[GROUP] " + r.get("label").asString() + "\n" + r.get("description").asString();
            }
            return "그룹을 찾을 수 없습니다: " + groupLabel;
        }
    }

    public String countNodesInGroup(String archId, String groupLabel) {
        String lucene = sanitizer.escape(groupLabel);
        log.debug("countNodesInGroup: archId={}, lucene={}", archId, lucene);
        try (Session session = driver.session()) {
            var result = session.run("""
                CALL db.index.fulltext.queryNodes('groupLabelFulltext', $lucene) YIELD node, score
                WITH node AS g, score
                WHERE (g)<-[:CONTAINS_GROUP]-(:Architecture {id:$archId})
                ORDER BY score DESC LIMIT 1
                MATCH (g)<-[:BELONGS_TO]-(n:Node)
                RETURN g.label AS groupLabel, count(n) AS cnt
                """, Map.of("lucene", lucene, "archId", archId));
            if (result.hasNext()) {
                Record r = result.next();
                return "[GROUP] " + r.get("groupLabel").asString() + " — 노드 수: " + r.get("cnt").asLong();
            }
            return "그룹을 찾을 수 없습니다: " + groupLabel;
        }
    }

    public String describeNode(String archId, String nodeLabel) {
        String lucene = sanitizer.escape(nodeLabel);
        log.debug("describeNode: archId={}, lucene={}", archId, lucene);
        try (Session session = driver.session()) {
            var result = session.run("""
                CALL db.index.fulltext.queryNodes('nodeLabelFulltext', $lucene) YIELD node, score
                WITH node AS n, score
                WHERE (n)<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
                ORDER BY score DESC LIMIT 1
                OPTIONAL MATCH (n)-[:BELONGS_TO]->(g:Group)
                OPTIONAL MATCH (n)-[out:CONNECTS_TO]->(m:Node)
                OPTIONAL MATCH (n)<-[in:CONNECTS_TO]-(p:Node)
                RETURN n, g,
                       collect(DISTINCT {label: out.label, toLabel: m.label}) AS outgoing,
                       collect(DISTINCT {label: in.label, fromLabel: p.label}) AS incoming
                """, Map.of("lucene", lucene, "archId", archId));
            if (result.hasNext()) {
                Record r = result.next();
                return serializeNode(r);
            }
            return "노드를 찾을 수 없습니다: " + nodeLabel;
        }
    }

    public String relationBetween(String archId, String labelA, String labelB) {
        String luceneA = sanitizer.escape(labelA);
        String luceneB = sanitizer.escape(labelB);
        try (Session session = driver.session()) {
            var resultA = session.run("""
                CALL db.index.fulltext.queryNodes('nodeLabelFulltext', $lucene) YIELD node, score
                WITH node AS n, score
                WHERE (n)<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
                ORDER BY score DESC LIMIT 1
                RETURN n.compositeId AS cid
                """, Map.of("lucene", luceneA, "archId", archId));
            if (!resultA.hasNext()) return "노드를 찾을 수 없습니다: " + labelA;
            String cidA = resultA.next().get("cid").asString();

            var resultB = session.run("""
                CALL db.index.fulltext.queryNodes('nodeLabelFulltext', $lucene) YIELD node, score
                WITH node AS n, score
                WHERE (n)<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
                ORDER BY score DESC LIMIT 1
                RETURN n.compositeId AS cid
                """, Map.of("lucene", luceneB, "archId", archId));
            if (!resultB.hasNext()) return "노드를 찾을 수 없습니다: " + labelB;
            String cidB = resultB.next().get("cid").asString();

            var pathResult = session.run("""
                MATCH (a:Node {compositeId:$cidA}), (b:Node {compositeId:$cidB})
                MATCH path = shortestPath((a)-[:CONNECTS_TO*..4]-(b))
                RETURN [n IN nodes(path) | n.label] AS nodeLabels,
                       [r IN relationships(path) | r.label] AS relLabels
                LIMIT 1
                """, Map.of("cidA", cidA, "cidB", cidB));
            if (pathResult.hasNext()) {
                Record r = pathResult.next();
                return "경로: " + r.get("nodeLabels").asList() + " / 관계: " + r.get("relLabels").asList();
            }
            return labelA + "와 " + labelB + " 사이에 연결 경로가 없습니다 (4 hops 이내).";
        }
    }

    public String findHubNodes(String archId, int topK) {
        log.debug("findHubNodes: archId={}, topK={}", archId, topK);
        try (Session session = driver.session()) {
            var result = session.run("""
                MATCH (:Architecture {id:$archId})-[:CONTAINS_NODE]->(n:Node)
                OPTIONAL MATCH (n)-[:BELONGS_TO]->(g:Group)
                OPTIONAL MATCH (n)-[out:CONNECTS_TO]->(m:Node)
                OPTIONAL MATCH (n)<-[in:CONNECTS_TO]-(p:Node)
                WITH n, g, n.degree AS degree,
                     collect(DISTINCT {label: out.label, to: m.label}) AS outgoing,
                     collect(DISTINCT {label: in.label, from: p.label}) AS incoming
                ORDER BY degree DESC
                LIMIT $topK
                RETURN n, g, degree, outgoing, incoming
                """, Map.of("archId", archId, "topK", topK));
            StringBuilder sb = new StringBuilder("## Hub Nodes\n");
            while (result.hasNext()) {
                Record r = result.next();
                Value n = r.get("n");
                String groupLabel = r.get("g").isNull() ? "N/A" : r.get("g").asNode().get("label").asString();
                sb.append(String.format("[N:%s] %s (degree=%d, group=%s)\n",
                        n.asNode().get("nodeId").asString(),
                        n.asNode().get("label").asString(),
                        r.get("degree").asLong(),
                        groupLabel));
                sb.append("  outgoing: ").append(r.get("outgoing").asList()).append("\n");
                sb.append("  incoming: ").append(r.get("incoming").asList()).append("\n");
            }
            return sb.toString();
        }
    }

    public String traceFlow(String archId, String startHint) {
        String lucene = sanitizer.escape(startHint);
        log.debug("traceFlow: archId={}, lucene={}", archId, lucene);
        try (Session session = driver.session()) {
            // Step 1: 시작 EdgeText 탐색
            var etResult = session.run("""
                CALL db.index.fulltext.queryNodes('edgeLabelFulltext', $lucene) YIELD node AS et, score
                WITH et, score
                WHERE EXISTS {
                  MATCH (et)-[:DESCRIBES_EDGE]->(x:Node)<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
                }
                ORDER BY score DESC
                LIMIT 1
                RETURN et.fromNodeId AS fromNodeId, et.label AS edgeLabel
                """, Map.of("lucene", lucene, "archId", archId));

            if (!etResult.hasNext()) {
                return "시작 엣지를 찾을 수 없습니다: " + startHint;
            }
            Record etRecord = etResult.next();
            String fromNodeId = etRecord.get("fromNodeId").asString();
            String edgeLabel = etRecord.get("edgeLabel").asString();

            // Step 2 & 3: 시작 노드에서 경로 확장 (상수 *1..6)
            var pathResult = session.run("""
                MATCH (start:Node {nodeId:$fromNodeId})<-[:CONTAINS_NODE]-(:Architecture {id:$archId})
                MATCH path = (start)-[:CONNECTS_TO*1..6]->(dst:Node)
                WHERE ALL(x IN nodes(path) WHERE (x)<-[:CONTAINS_NODE]-(:Architecture {id:$archId}))
                WITH path
                ORDER BY length(path) ASC
                RETURN collect(path)[..50] AS paths
                """, Map.of("fromNodeId", fromNodeId, "archId", archId));

            StringBuilder sb = new StringBuilder("## Flow Trace from [" + edgeLabel + "]\n");
            if (pathResult.hasNext()) {
                Record r = pathResult.next();
                List<Object> paths = r.get("paths").asList();
                sb.append("경로 수: ").append(paths.size()).append("\n");
                for (Object path : paths) {
                    sb.append("  → ").append(path.toString()).append("\n");
                }
            } else {
                sb.append("경로 없음\n");
            }
            return sb.toString();
        }
    }

    public String fullArchitectureSnapshot(String archId) {
        log.debug("fullArchitectureSnapshot: archId={}", archId);
        try (Session session = driver.session()) {
            var result = session.run("""
                MATCH (a:Architecture {id:$archId})
                OPTIONAL MATCH (a)-[:CONTAINS_GROUP]->(g:Group)
                OPTIONAL MATCH (a)-[:CONTAINS_NODE]->(n:Node)
                OPTIONAL MATCH (n)-[:BELONGS_TO]->(ng:Group)
                OPTIONAL MATCH (n)-[r:CONNECTS_TO]->(m:Node)
                  WHERE (m)<-[:CONTAINS_NODE]-(a)
                WITH a,
                     collect(DISTINCT g) AS groups,
                     collect(DISTINCT {node:n, group:ng}) AS nodes,
                     collect(DISTINCT {from:n.nodeId, to:m.nodeId,
                                       label:r.label, desc:r.description}) AS edges
                RETURN a, groups, nodes, edges
                """, Map.of("archId", archId));

            if (!result.hasNext()) {
                return "아키텍처를 찾을 수 없습니다: " + archId;
            }
            Record r = result.next();
            StringBuilder sb = new StringBuilder();
            sb.append("## Architecture: ").append(archId).append("\n");
            sb.append("### Groups\n");
            for (Object g : r.get("groups").asList()) {
                if (g instanceof org.neo4j.driver.types.Node gn) {
                    sb.append(String.format("- [G:%s] %s — %s\n",
                            gn.get("groupId").asString(),
                            gn.get("label").asString(),
                            gn.get("description").asString()));
                }
            }
            sb.append("### Nodes\n");
            for (Object entry : r.get("nodes").asList()) {
                if (entry instanceof Map<?, ?> m) {
                    Object nodeObj = m.get("node");
                    Object groupObj = m.get("group");
                    if (nodeObj instanceof org.neo4j.driver.types.Node n) {
                        String groupLabel = (groupObj instanceof org.neo4j.driver.types.Node gn)
                                ? gn.get("label").asString() : "N/A";
                        sb.append(String.format("- [N:%s] %s (%s, degree:%d)\n",
                                n.get("nodeId").asString(),
                                n.get("label").asString(),
                                n.get("type").asString(),
                                n.get("degree").asLong()));
                        sb.append("    desc: ").append(n.get("description").asString()).append("\n");
                        sb.append("    group: ").append(groupLabel).append("\n");
                    }
                }
            }
            sb.append("### Edges\n");
            for (Object edge : r.get("edges").asList()) {
                if (edge instanceof Map<?, ?> em) {
                    sb.append(String.format("- [E] %s -- %s --> %s\n",
                            em.get("from"), em.get("label"), em.get("to")));
                    Object desc = em.get("desc");
                    if (desc != null && !desc.toString().isBlank()) {
                        sb.append("    desc: ").append(desc).append("\n");
                    }
                }
            }
            return sb.toString();
        }
    }

    private String serializeNode(Record r) {
        Value n = r.get("n");
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("[N:%s] %s (%s)\n",
                n.asNode().get("nodeId").asString(),
                n.asNode().get("label").asString(),
                n.asNode().get("type").asString()));
        sb.append("  desc: ").append(n.asNode().get("description").asString()).append("\n");
        sb.append("  path: ").append(n.asNode().get("path").asString()).append("\n");
        if (!r.get("g").isNull()) {
            sb.append("  group: ").append(r.get("g").asNode().get("label").asString()).append("\n");
        }
        sb.append("  outgoing: ").append(r.get("outgoing").asList()).append("\n");
        sb.append("  incoming: ").append(r.get("incoming").asList()).append("\n");
        return sb.toString();
    }
}
