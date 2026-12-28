package com.autoapply.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.config.EnableMongoAuditing;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;

/**
 * MongoDB Configuration for unstructured & document-oriented storage:
 * parsed PDF resumes, raw scraped job descriptions, RAG chat transcripts,
 * and searchable bot execution logs.
 */
@Configuration
@EnableMongoAuditing
@EnableMongoRepositories(basePackages = "com.autoapply.domain.mongo.repository")
public class MongoConfig {
}
