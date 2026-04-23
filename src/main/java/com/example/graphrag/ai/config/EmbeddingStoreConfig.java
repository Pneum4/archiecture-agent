package com.example.graphrag.ai.config;

import com.example.graphrag.ai.embedding.JpaEmbeddingStoreAdapter;
import com.example.graphrag.repository.embedding.EmbeddingRepository;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EmbeddingStoreConfig {

    @Bean
    public EmbeddingStore<TextSegment> embeddingStore(EmbeddingRepository embeddingRepository) {
        return new JpaEmbeddingStoreAdapter(embeddingRepository);
    }
}
