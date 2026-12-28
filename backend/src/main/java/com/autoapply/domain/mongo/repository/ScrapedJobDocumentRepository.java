package com.autoapply.domain.mongo.repository;

import com.autoapply.domain.mongo.document.ScrapedJobDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface ScrapedJobDocumentRepository extends MongoRepository<ScrapedJobDocument, String> {

    Optional<ScrapedJobDocument> findByUrl(String url);
}
