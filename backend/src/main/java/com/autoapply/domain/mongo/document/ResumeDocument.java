package com.autoapply.domain.mongo.document;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Document(collection = "resume_documents")
public class ResumeDocument {

    @Id
    private String id;

    private Long candidateId;
    private String fileName;
    private String filePath;
    private String rawText;
    private int pageCount;
    private List<String> pageChunks = new ArrayList<>();
    private List<TailoredResumeSnapshot> tailoredSnapshots = new ArrayList<>();
    private Instant parsedAt = Instant.now();

    public static class TailoredResumeSnapshot {
        private String jobTitle;
        private String companyName;
        private String summary;
        private List<String> tailoredSkills;
        private List<String> bulletPoints;
        private String pdfFilePath;
        private Instant createdAt = Instant.now();

        public String getJobTitle() {
            return jobTitle;
        }

        public void setJobTitle(String jobTitle) {
            this.jobTitle = jobTitle;
        }

        public String getCompanyName() {
            return companyName;
        }

        public void setCompanyName(String companyName) {
            this.companyName = companyName;
        }

        public String getSummary() {
            return summary;
        }

        public void setSummary(String summary) {
            this.summary = summary;
        }

        public List<String> getTailoredSkills() {
            return tailoredSkills;
        }

        public void setTailoredSkills(List<String> tailoredSkills) {
            this.tailoredSkills = tailoredSkills;
        }

        public List<String> getBulletPoints() {
            return bulletPoints;
        }

        public void setBulletPoints(List<String> bulletPoints) {
            this.bulletPoints = bulletPoints;
        }

        public String getPdfFilePath() {
            return pdfFilePath;
        }

        public void setPdfFilePath(String pdfFilePath) {
            this.pdfFilePath = pdfFilePath;
        }

        public Instant getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(Instant createdAt) {
            this.createdAt = createdAt;
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Long getCandidateId() {
        return candidateId;
    }

    public void setCandidateId(Long candidateId) {
        this.candidateId = candidateId;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public String getRawText() {
        return rawText;
    }

    public void setRawText(String rawText) {
        this.rawText = rawText;
    }

    public int getPageCount() {
        return pageCount;
    }

    public void setPageCount(int pageCount) {
        this.pageCount = pageCount;
    }

    public List<String> getPageChunks() {
        return pageChunks;
    }

    public void setPageChunks(List<String> pageChunks) {
        this.pageChunks = pageChunks != null ? pageChunks : new ArrayList<>();
    }

    public List<TailoredResumeSnapshot> getTailoredSnapshots() {
        return tailoredSnapshots;
    }

    public void setTailoredSnapshots(List<TailoredResumeSnapshot> tailoredSnapshots) {
        this.tailoredSnapshots = tailoredSnapshots != null ? tailoredSnapshots : new ArrayList<>();
    }

    public Instant getParsedAt() {
        return parsedAt;
    }

    public void setParsedAt(Instant parsedAt) {
        this.parsedAt = parsedAt;
    }
}
