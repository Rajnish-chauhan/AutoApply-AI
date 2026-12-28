package com.autoapply.service;

import com.autoapply.ai.AiOutreachGeneratorService;
import com.autoapply.domain.mongo.repository.ResumeDocumentRepository;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.core.io.FileSystemResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TailoredResumePdfServiceTest {

    @Mock
    private AiOutreachGeneratorService outreachGeneratorService;
    @Mock
    private ConfigurationService configurationService;
    @Mock
    private ResumeDocumentRepository resumeDocumentRepository;
    @Mock
    private BotLogService botLogService;

    @TempDir
    Path tempDir;

    @Test
    void generatesValidPdfReadableBySpringAiPdfReader() {
        CandidateProfile profile = new CandidateProfile();
        profile.setId(1L);
        profile.setFullName("Rajnish Chauhan");
        profile.setEmail("rajnish@example.com");
        profile.setPhone("9876543210");
        profile.setLinkedinUrl("https://linkedin.com/in/rajnish");

        when(configurationService.getOrCreateProfile()).thenReturn(profile);
        when(outreachGeneratorService.generateTailoredResumeContent(anyString(), anyString(), anyString()))
                .thenReturn(new AiOutreachGeneratorService.TailoredResumeContent(
                        "Senior Java & Spring AI Engineer building autonomous SaaS workflows.",
                        List.of("Java 25", "Spring Boot 4", "Spring AI", "PostgreSQL", "React"),
                        List.of("Architected polyglot persistence across PostgreSQL, MySQL, MongoDB, and Redis.")
                ));

        TailoredResumePdfService service = new TailoredResumePdfService(
                outreachGeneratorService, configurationService, resumeDocumentRepository, botLogService, tempDir.toString());

        TailoredResumePdfService.GeneratedPdfResult result =
                service.generateTailoredResumePdf("Java Architect", "Acme Tech", "Spring Boot and AI");

        Path pdf = Path.of(result.filePath());
        assertTrue(Files.exists(pdf));
        PagePdfDocumentReader reader = new PagePdfDocumentReader(new FileSystemResource(pdf));
        String extracted = reader.get().stream()
                .map(d -> d.getText())
                .collect(java.util.stream.Collectors.joining("\n"))
                .replaceAll("\\s+", " ");
        assertFalse(extracted.isBlank(), "Extracted PDF text was blank");
        assertTrue(extracted.contains("Chauhan"), "Expected candidate name in PDF text: " + extracted);
        assertTrue(extracted.contains("rajnish@example.com"), "Expected email in PDF text: " + extracted);
        assertTrue(extracted.contains("PostgreSQL"), "Expected skill in PDF text: " + extracted);
    }

    @Test
    void handlesBlankProfileFieldsAndSymbolOnlyCompanyNamesCleanly() {
        CandidateProfile profile = new CandidateProfile();
        profile.setId(2L);
        profile.setFullName("");
        profile.setEmail("");
        profile.setPhone("");

        when(configurationService.getOrCreateProfile()).thenReturn(profile);
        when(outreachGeneratorService.generateTailoredResumeContent(anyString(), anyString(), anyString()))
                .thenReturn(new AiOutreachGeneratorService.TailoredResumeContent(
                        "Focused backend summary.",
                        List.of("Java", "Spring Boot"),
                        List.of("Delivered reliable REST services.")
                ));

        TailoredResumePdfService service = new TailoredResumePdfService(
                outreachGeneratorService, configurationService, resumeDocumentRepository, botLogService, tempDir.toString());

        TailoredResumePdfService.GeneratedPdfResult result =
                service.generateTailoredResumePdf("---", "###", "");

        assertTrue(result.fileName().startsWith("Resume_Company_Role_"), "Expected safe fallback filename: " + result.fileName());
        assertTrue(Files.exists(Path.of(result.filePath())));
    }
}
