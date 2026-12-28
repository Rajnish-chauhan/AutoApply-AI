package com.autoapply.domain.mongo.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "ai_chat_messages")
public class AiChatMessageDocument {

    @Id
    private String id;

    private String sessionId;
    private String role; // "user" or "assistant"
    private String content;
    private List<String> executedCommands = new ArrayList<>();
    private Instant createdAt = Instant.now();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public List<String> getExecutedCommands() {
        return executedCommands;
    }

    public void setExecutedCommands(List<String> executedCommands) {
        this.executedCommands = executedCommands != null ? executedCommands : new ArrayList<>();
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
