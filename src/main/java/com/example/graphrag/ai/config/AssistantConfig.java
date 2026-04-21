package com.example.graphrag.ai.config;

import com.example.graphrag.ai.GraphRagAssistant;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.service.AiServices;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AssistantConfig {

    private final ChatLanguageModel chatLanguageModel;

    @Bean
    public GraphRagAssistant graphRagAssistant() {
        return AiServices.builder(GraphRagAssistant.class)
                .chatLanguageModel(chatLanguageModel)
                .build();
    }
}
