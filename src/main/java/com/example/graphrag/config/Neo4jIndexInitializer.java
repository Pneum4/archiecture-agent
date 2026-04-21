package com.example.graphrag.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class Neo4jIndexInitializer implements ApplicationRunner {

    private final Driver driver;

    @Override
    public void run(ApplicationArguments args) {
        log.info("Initializing Neo4j constraints and indexes...");
        try (Session session = driver.session()) {
            createConstraints(session);
            createFulltextIndexes(session);
            createVectorIndex(session);
        }
        log.info("Neo4j initialization complete.");
    }

    private void createConstraints(Session session) {
        session.run("CREATE CONSTRAINT arch_id IF NOT EXISTS FOR (a:Architecture) REQUIRE a.id IS UNIQUE");
        session.run("CREATE CONSTRAINT group_cid IF NOT EXISTS FOR (g:Group) REQUIRE g.compositeId IS UNIQUE");
        session.run("CREATE CONSTRAINT node_cid IF NOT EXISTS FOR (n:Node) REQUIRE n.compositeId IS UNIQUE");
        session.run("CREATE CONSTRAINT edge_cid IF NOT EXISTS FOR (e:EdgeText) REQUIRE e.compositeId IS UNIQUE");
    }

    private void createFulltextIndexes(Session session) {
        session.run("""
            CREATE FULLTEXT INDEX nodeLabelFulltext IF NOT EXISTS
            FOR (n:Node) ON EACH [n.label, n.type, n.description]
            """);
        session.run("""
            CREATE FULLTEXT INDEX groupLabelFulltext IF NOT EXISTS
            FOR (g:Group) ON EACH [g.label, g.description]
            """);
        session.run("""
            CREATE FULLTEXT INDEX edgeLabelFulltext IF NOT EXISTS
            FOR (e:EdgeText) ON EACH [e.label, e.description]
            """);
    }

    private void createVectorIndex(Session session) {
        session.run("""
            CREATE VECTOR INDEX graphrag_embeddings IF NOT EXISTS
            FOR (e:Embedding) ON (e.embedding)
            OPTIONS {
              indexConfig: {
                `vector.dimensions`: 3072,
                `vector.similarity_function`: 'cosine'
              }
            }
            """);
    }
}
