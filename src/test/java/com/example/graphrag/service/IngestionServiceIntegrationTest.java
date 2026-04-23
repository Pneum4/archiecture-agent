package com.example.graphrag.service;

import com.example.graphrag.dto.GraphPayload;
import com.example.graphrag.dto.IngestRequest;
import com.example.graphrag.repository.embedding.EmbeddingRepository;
import com.example.graphrag.support.AbstractGraphRagIntegrationTest;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class IngestionServiceIntegrationTest extends AbstractGraphRagIntegrationTest {

    @TestConfiguration
    static class MockEmbeddingConfig {
        @Bean
        @Primary
        public EmbeddingModel mockEmbeddingModel() {
            return new EmbeddingModel() {
                @Override
                public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
                    List<Embedding> embeddings = segments.stream()
                            .map(s -> {
                                float[] v = new float[3072];
                                for (int i = 0; i < v.length; i++) {
                                    v[i] = (float) Math.sin(i * 0.01);
                                }
                                return Embedding.from(v);
                            })
                            .toList();
                    return Response.from(embeddings);
                }
            };
        }
    }

    @Autowired
    private IngestionService ingestionService;

    @Autowired
    private Driver driver;

    @Autowired
    private EmbeddingRepository embeddingRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanup() {
        try (Session session = driver.session()) {
            session.run("MATCH (n) DETACH DELETE n");
        }
        embeddingRepository.deleteAll();
    }

    private IngestRequest buildRequest(String username, String repo, String attempt) {
        GraphPayload.GroupDto group = new GraphPayload.GroupDto();
        group.setId("g1");
        group.setLabel("Backend Layer");
        group.setDescription("Handles API requests");

        GraphPayload.NodeDto node1 = new GraphPayload.NodeDto();
        node1.setId("n1");
        node1.setGroupId("g1");
        node1.setLabel("API Server");
        node1.setType("Service");
        node1.setDescription("Main API gateway");

        GraphPayload.NodeDto node2 = new GraphPayload.NodeDto();
        node2.setId("n2");
        node2.setGroupId("g1");
        node2.setLabel("DB Service");
        node2.setType("Database");
        node2.setDescription("Persistence layer");

        GraphPayload.EdgeDto edge = new GraphPayload.EdgeDto();
        edge.setId("e1");
        edge.setFrom("n1");
        edge.setTo("n2");
        edge.setLabel("queries");
        edge.setDescription("Sends SQL queries");

        GraphPayload graph = new GraphPayload();
        graph.setGroups(List.of(group));
        graph.setNodes(List.of(node1, node2));
        graph.setEdges(List.of(edge));
        graph.setRawText("Architecture diagram");

        IngestRequest req = new IngestRequest();
        req.setUsername(username);
        req.setRepo(repo);
        req.setAttempt(attempt);
        req.setGraph(graph);
        return req;
    }

    @Test
    void ingest_createsGraphNodes() {
        IngestRequest req = buildRequest("alice", "myrepo", "1");
        Map<String, Object> result = ingestionService.ingest(req);

        assertThat(result.get("archId")).isEqualTo("alice__myrepo");
        assertThat(result.get("groupCount")).isEqualTo(1L);
        assertThat(result.get("nodeCount")).isEqualTo(2L);
        assertThat(result.get("edgeCount")).isEqualTo(1L);

        try (Session session = driver.session()) {
            long nodeCount = session.run(
                    "MATCH (a:Architecture {id:'alice__myrepo'})-[:CONTAINS_NODE]->(n) RETURN count(n)"
            ).single().get(0).asLong();
            assertThat(nodeCount).isEqualTo(2);
        }
    }

    @Test
    void reingest_isIdempotent() {
        ingestionService.ingest(buildRequest("alice", "myrepo", "1"));
        ingestionService.ingest(buildRequest("alice", "myrepo", "2"));

        try (Session session = driver.session()) {
            long nodeCount = session.run(
                    "MATCH (a:Architecture {id:'alice__myrepo'})-[:CONTAINS_NODE]->(n) RETURN count(n)"
            ).single().get(0).asLong();
            assertThat(nodeCount).isEqualTo(2);

            String lastAttempt = session.run(
                    "MATCH (a:Architecture {id:'alice__myrepo'}) RETURN a.lastAttempt"
            ).single().get(0).asString();
            assertThat(lastAttempt).isEqualTo("2");

            long archCount = session.run(
                    "MATCH (a:Architecture {id:'alice__myrepo'}) RETURN count(a)"
            ).single().get(0).asLong();
            assertThat(archCount).isEqualTo(1);
        }
    }

    @Test
    void ingest_precomputesDegrees() {
        ingestionService.ingest(buildRequest("alice", "myrepo", "1"));

        try (Session session = driver.session()) {
            long apiServerDegree = session.run(
                    "MATCH (n:Node {nodeId:'n1'}) RETURN n.degree"
            ).single().get(0).asLong();
            assertThat(apiServerDegree).isGreaterThan(0);
        }
    }

    @Test
    void delete_removesAllData() {
        ingestionService.ingest(buildRequest("alice", "myrepo", "1"));
        ingestionService.delete("alice__myrepo");

        try (Session session = driver.session()) {
            long count = session.run(
                    "MATCH (a:Architecture {id:'alice__myrepo'}) RETURN count(a)"
            ).single().get(0).asLong();
            assertThat(count).isZero();
        }
    }

    @Test
    void delete_removesEmbeddingsFromPgVector() {
        ingestionService.ingest(buildRequest("alice", "myrepo", "1"));
        assertThat(embeddingRepository.count()).isGreaterThan(0);

        ingestionService.delete("alice__myrepo");

        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM graphrag_embeddings WHERE arch_id = ?",
                Long.class, "alice__myrepo");
        assertThat(count).isZero();
    }

    @Test
    void persistEmbeddings_storesInPgVector() {
        ingestionService.ingest(buildRequest("alice", "myrepo", "1"));

        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM graphrag_embeddings WHERE arch_id = ?",
                Long.class, "alice__myrepo");
        // 1 group + 2 nodes + 1 edge = 4 segments
        assertThat(count).isEqualTo(4L);
    }

    @Test
    void schemaMatchesEntity() {
        // graphrag_embeddings 테이블의 컬럼이 EmbeddingEntity 와 일치하는지 검증
        List<Map<String, Object>> columns = jdbcTemplate.queryForList("""
            SELECT column_name, data_type, is_nullable
              FROM information_schema.columns
             WHERE table_name = 'graphrag_embeddings'
             ORDER BY ordinal_position
            """);

        List<String> columnNames = columns.stream()
                .map(c -> (String) c.get("column_name"))
                .toList();

        assertThat(columnNames).containsExactlyInAnyOrder(
                "id", "arch_id", "kind", "ref_id", "label", "content", "embedding", "created_at");

        // id 는 NOT NULL
        columns.stream()
                .filter(c -> "id".equals(c.get("column_name")))
                .findFirst()
                .ifPresent(c -> assertThat(c.get("is_nullable")).isEqualTo("NO"));

        // embedding 컬럼 존재 확인
        assertThat(columnNames).contains("embedding");
    }
}
