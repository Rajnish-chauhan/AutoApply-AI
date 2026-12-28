package com.jobpilot.domain.mongo.repository;

import com.jobpilot.domain.mongo.document.BotLogDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface BotLogDocumentRepository extends MongoRepository<BotLogDocument, String> {

    List<BotLogDocument> findTop200ByOrderByTimestampDesc();
}
