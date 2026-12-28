package com.autoapply.domain.mongo.repository;

import com.autoapply.domain.mongo.document.AiChatMessageDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface AiChatMessageDocumentRepository extends MongoRepository<AiChatMessageDocument, String> {

    List<AiChatMessageDocument> findBySessionIdOrderByCreatedAtAsc(String sessionId);

    void deleteBySessionId(String sessionId);
}
