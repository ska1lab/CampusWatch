package com.campuswatch.module.assistance.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "campuswatch.assistant")
public class AssistantProperties {

    private String mode = "deterministic";
    private String modelName = "deterministic-assistant-v1";
    private String promptVersion = "assistant-s06-v1";
    private int sseChunkChars = 28;

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getPromptVersion() {
        return promptVersion;
    }

    public void setPromptVersion(String promptVersion) {
        this.promptVersion = promptVersion;
    }

    public int getSseChunkChars() {
        return sseChunkChars;
    }

    public void setSseChunkChars(int sseChunkChars) {
        this.sseChunkChars = sseChunkChars;
    }
}
