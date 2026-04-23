package com.example.graphrag.ai.config;

import com.example.graphrag.ai.GraphRagAssistant;
import com.example.graphrag.ai.StreamingGraphRagAssistant;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class AssistantConfig {

    private final ChatModel chatLanguageModel;
    private final StreamingChatModel streamingChatModel;

    @Bean
    public GraphRagAssistant graphRagAssistant() {
        return AiServices.builder(GraphRagAssistant.class)
                .chatModel(chatLanguageModel)
                .build();
    }

    @Bean
    public StreamingGraphRagAssistant streamingGraphRagAssistant() {
        return AiServices.builder(StreamingGraphRagAssistant.class)
                .streamingChatModel(streamingChatModel)
                .build();
    }
}
