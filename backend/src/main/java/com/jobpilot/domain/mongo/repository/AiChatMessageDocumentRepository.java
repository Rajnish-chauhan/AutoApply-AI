package com.jobpilot.domain.mongo.repository;

import com.jobpilot.domain.mongo.document.AiChatMessageDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface AiChatMessageDocumentRepository extends MongoRepository<AiChatMessageDocument, String> {

    List<AiChatMessageDocument> findBySessionIdOrderByCreatedAtAsc(String sessionId);
}
