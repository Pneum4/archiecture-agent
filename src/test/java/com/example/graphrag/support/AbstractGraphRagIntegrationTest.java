package com.example.graphrag.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Neo4jContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
public abstract class AbstractGraphRagIntegrationTest {

    @Container
    protected static final Neo4jContainer<?> neo4j =
            new Neo4jContainer<>("neo4j:5.26").withoutAuthentication();

    @Container
    @SuppressWarnings("resource")
    protected static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(
                    DockerImageName.parse("pgvector/pgvector:0.8.2-pg18-trixie")
                            .asCompatibleSubstituteFor("postgres")
            )
            .withDatabaseName("graphrag_test")
            .withUsername("postgres")
            .withPassword("postgres_test");

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.neo4j.uri", neo4j::getBoltUrl);
        registry.add("spring.neo4j.authentication.username", () -> "neo4j");
        registry.add("spring.neo4j.authentication.password", () -> "");

        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);

        registry.add("langchain4j.open-ai.embedding-model.api-key", () -> "test-key");
        registry.add("langchain4j.open-ai.embedding-model.base-url", () -> "http://localhost:11434/v1");
    }
}
