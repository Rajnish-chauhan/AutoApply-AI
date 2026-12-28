package com.autoapply.web.controller;

import com.autoapply.domain.mongo.document.ResumeDocument;
import com.autoapply.domain.mongo.repository.ResumeDocumentRepository;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.ResumeParserService;
import com.autoapply.web.dto.ProfileRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    private final ConfigurationService configurationService;
    private final ResumeParserService resumeParserService;
    private final ResumeDocumentRepository resumeDocumentRepository;
    private final BotLogService botLogService;
    private final Path uploadsDir;

    public ProfileController(
            ConfigurationService configurationService,
            ResumeParserService resumeParserService,
            ResumeDocumentRepository resumeDocumentRepository,
            BotLogService botLogService,
            @Value("${autoapply.storage.uploads-dir:./uploads}") String uploadsDir) {
        this.configurationService = configurationService;
        this.resumeParserService = resumeParserService;
        this.resumeDocumentRepository = resumeDocumentRepository;
        this.botLogService = botLogService;
        this.uploadsDir = Paths.get(uploadsDir).toAbsolutePath().normalize();
    }

    @GetMapping
    public Map<String, Object> getProfile() {
        CandidateProfile profile = configurationService.getOrCreateProfile();
        ResumeDocument resumeDoc = null;
        try {
            resumeDoc = resumeDocumentRepository.findTopByCandidateIdOrderByParsedAtDesc(profile.getId()).orElse(null);
        } catch (Exception ignored) {
        }
        return Map.of(
                "profile", profile,
                "parsedResume", resumeDoc != null
                        ? Map.of(
                                "fileName", resumeDoc.getFileName() != null ? resumeDoc.getFileName() : "",
                                "pageCount", resumeDoc.getPageCount(),
                                "parsedAt", resumeDoc.getParsedAt() != null ? resumeDoc.getParsedAt().toString() : "",
                                "preview", resumeDoc.getRawText() != null
                                        ? resumeDoc.getRawText().substring(0, Math.min(resumeDoc.getRawText().length(), 500))
                                        : "")
                        : Map.of()
        );
    }

    @PutMapping
    public CandidateProfile updateProfile(@Valid @RequestBody ProfileRequest req) {
        CandidateProfile updated = new CandidateProfile();
        updated.setFullName(req.fullName() != null ? req.fullName().trim() : "");
        updated.setEmail(req.email() != null ? req.email().trim() : "");
        updated.setPhone(req.phone() != null ? req.phone().trim() : "");
        updated.setCountryCode(req.countryCode() != null ? req.countryCode().trim() : "");
        updated.setLinkedinUrl(req.linkedinUrl());
        updated.setGithubUrl(req.githubUrl());
        updated.setPortfolioUrl(req.portfolioUrl());
        updated.setResumePath(req.resumePath());
        updated.setSkills(req.skills());

        if (req.qaVault() != null) {
            CandidateQaVault qa = new CandidateQaVault();
            ProfileRequest.QaVaultDto in = req.qaVault();
            qa.setExperienceYears(blankDefault(in.experienceYears(), "1"));
            qa.setNoticePeriod(blankDefault(in.noticePeriod(), "Immediate"));
            qa.setCurrentCtc(blankDefault(in.currentCtc(), "0"));
            qa.setExpectedCtc(blankDefault(in.expectedCtc(), "0"));
            qa.setWorkAuthorization(blankDefault(in.workAuthorization(), "Yes"));
            qa.setRequireSponsorship(blankDefault(in.requireSponsorship(), "No"));
            qa.setWillingToRelocate(blankDefault(in.willingToRelocate(), "Yes"));
            qa.setGender(blankDefault(in.gender(), "Decline to state"));
            updated.setQaVault(qa);
        }

        CandidateProfile saved = configurationService.saveProfile(updated);
        botLogService.info("PROFILE", "Candidate Profile & QA Vault saved.");
        return saved;
    }

    @PostMapping("/resume/upload")
    public Map<String, Object> uploadResume(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded PDF file is empty.");
        }
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "resume.pdf";
        if (!original.toLowerCase().endsWith(".pdf")) {
            throw new IllegalArgumentException("Only PDF resume files are supported.");
        }

        try {
            Files.createDirectories(uploadsDir);
            String safeName = original.replaceAll("[^a-zA-Z0-9._-]", "_");
            Path target = uploadsDir.resolve(safeName);
            file.transferTo(target);

            CandidateProfile profile = configurationService.getOrCreateProfile();
            profile.setResumePath(target.toString());
            configurationService.saveProfile(profile);

            ResumeDocument parsed = resumeParserService.parseAndPersist(profile.getId(), target);
            return Map.of(
                    "resumePath", target.toString(),
                    "fileName", parsed.getFileName(),
                    "pageCount", parsed.getPageCount(),
                    "preview", parsed.getRawText().substring(0, Math.min(parsed.getRawText().length(), 500))
            );
        } catch (Exception e) {
            throw new IllegalStateException("Failed to upload and parse resume: " + e.getMessage(), e);
        }
    }

    private String blankDefault(String val, String def) {
        return (val == null || val.isBlank()) ? def : val.trim();
    }
}
