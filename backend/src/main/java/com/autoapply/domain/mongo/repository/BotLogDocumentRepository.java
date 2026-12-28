package com.autoapply.domain.mongo.repository;

import com.autoapply.domain.mongo.document.BotLogDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface BotLogDocumentRepository extends MongoRepository<BotLogDocument, String> {

    List<BotLogDocument> findTop200ByOrderByTimestampDesc();
}
