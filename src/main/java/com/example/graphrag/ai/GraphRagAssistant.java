package com.example.graphrag.ai;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

public interface GraphRagAssistant {

    @SystemMessage(fromResource = "prompts/graphrag-system.txt")
    String ask(@V("context") String context, @UserMessage String question);
}
