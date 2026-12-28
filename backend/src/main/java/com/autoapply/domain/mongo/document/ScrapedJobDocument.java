package com.autoapply.domain.mongo.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "scraped_job_documents")
public class ScrapedJobDocument {

    @Id
    private String id;

    @Indexed(unique = true)
    private String url;

    private String platform;
    private String title;
    private String company;
    private String location;
    private String rawDescription;
    private List<String> extractedEmails = new ArrayList<>();
    private List<String> extractedPhones = new ArrayList<>();
    private List<String> extractedHrNames = new ArrayList<>();
    private String aiEvaluationRawJson;
    private Instant scrapedAt = Instant.now();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getPlatform() {
        return platform;
    }

    public void setPlatform(String platform) {
        this.platform = platform;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getRawDescription() {
        return rawDescription;
    }

    public void setRawDescription(String rawDescription) {
        this.rawDescription = rawDescription;
    }

    public List<String> getExtractedEmails() {
        return extractedEmails;
    }

    public void setExtractedEmails(List<String> extractedEmails) {
        this.extractedEmails = extractedEmails != null ? extractedEmails : new ArrayList<>();
    }

    public List<String> getExtractedPhones() {
        return extractedPhones;
    }

    public void setExtractedPhones(List<String> extractedPhones) {
        this.extractedPhones = extractedPhones != null ? extractedPhones : new ArrayList<>();
    }

    public List<String> getExtractedHrNames() {
        return extractedHrNames;
    }

    public void setExtractedHrNames(List<String> extractedHrNames) {
        this.extractedHrNames = extractedHrNames != null ? extractedHrNames : new ArrayList<>();
    }

    public String getAiEvaluationRawJson() {
        return aiEvaluationRawJson;
    }

    public void setAiEvaluationRawJson(String aiEvaluationRawJson) {
        this.aiEvaluationRawJson = aiEvaluationRawJson;
    }

    public Instant getScrapedAt() {
        return scrapedAt;
    }

    public void setScrapedAt(Instant scrapedAt) {
        this.scrapedAt = scrapedAt;
    }
}
