package com.example.graphrag.ai.prompt;

public final class SystemPrompts {

    private SystemPrompts() {}

    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    public static String wrapContext(String rawContext) {
        String truncated = rawContext.length() > MAX_DESCRIPTION_LENGTH * 10
                ? rawContext.substring(0, MAX_DESCRIPTION_LENGTH * 10) + "\n...[truncated]"
                : rawContext;
        return "<context>\n" + truncated + "\n</context>";
    }
}
