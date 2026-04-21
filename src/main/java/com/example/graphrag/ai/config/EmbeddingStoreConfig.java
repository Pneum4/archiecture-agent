package com.example.graphrag.ai.config;

import dev.langchain4j.community.store.embedding.neo4j.Neo4jEmbeddingStore;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EmbeddingStoreConfig {

    @Bean
    public EmbeddingStore<TextSegment> neo4jEmbeddingStore(
            Driver driver,
            @Value("${graphrag.embedding.dimension:3072}") int dimension) {
        return Neo4jEmbeddingStore.builder()
                .driver(driver)
                .dimension(dimension)
                .label("Embedding")
                .build();
    }
}
