package com.campuswatch.server.architecture.fixtures.controller;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BadAiController {

    private final ChatModel chatModel;

    public BadAiController(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    public String modelName() {
        return chatModel.getClass().getSimpleName();
    }
}
