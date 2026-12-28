package com.autoapply.domain.mongo.repository;

import com.autoapply.domain.mongo.document.ResumeDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface ResumeDocumentRepository extends MongoRepository<ResumeDocument, String> {

    Optional<ResumeDocument> findTopByCandidateIdOrderByParsedAtDesc(Long candidateId);
}
