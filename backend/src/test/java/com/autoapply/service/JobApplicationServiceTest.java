package com.autoapply.service;

import com.autoapply.domain.mongo.repository.ScrapedJobDocumentRepository;
import com.autoapply.domain.postgres.entity.JobApplication;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JobApplicationServiceTest {

    @Mock
    private JobApplicationRepository jobApplicationRepository;
    @Mock
    private ScrapedJobDocumentRepository scrapedJobDocumentRepository;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private BotLogService botLogService;

    private JobApplicationService service;

    @BeforeEach
    void setUp() {
        service = new JobApplicationService(
                jobApplicationRepository,
                scrapedJobDocumentRepository,
                redisTemplate,
                botLogService,
                false);
    }

    @Test
    void canonicalizesVolatileTrackingUrlsAcrossPortals() {
        assertEquals(
                "https://in.indeed.com/viewjob?jk=abc123def",
                JobApplicationService.canonicalizeUrl("https://in.indeed.com/rc/clk?jk=abc123def&fccid=99&vjs=3&tk=xyz"));
        assertEquals(
                "https://www.linkedin.com/jobs/view/4123456789",
                JobApplicationService.canonicalizeUrl("https://in.linkedin.com/jobs/view/java-developer-at-acme-4123456789?refId=foo&trackingId=bar"));
        assertEquals(
                "https://www.naukri.com/job-listings-java-developer-acme-12345",
                JobApplicationService.canonicalizeUrl("https://www.naukri.com/job-listings-java-developer-acme-12345?src=discovery&xp=1"));
    }

    @Test
    void preventsDualJobApplyByCanonicalUrlAndNormalizedCompanyTitle() {
        JobApplication saved = new JobApplication();
        saved.setUrl("https://in.indeed.com/viewjob?jk=job777");
        saved.setTitle("Lead I - Software Engineering");
        saved.setCompany("UST");
        saved.setPlatform("Indeed");
        saved.setStatus("Applied");

        when(jobApplicationRepository.findByUrl("https://in.indeed.com/viewjob?jk=job777"))
                .thenReturn(Optional.empty());
        when(jobApplicationRepository.findByUrl("https://in.indeed.com/viewjob?jk=job777&tk=newToken"))
                .thenReturn(Optional.empty());
        when(jobApplicationRepository.findAll()).thenReturn(List.of());
        when(jobApplicationRepository.save(any())).thenReturn(saved);

        service.saveOrUpdate(
                "https://in.indeed.com/viewjob?jk=job777&tk=newToken",
                "Lead I - Software Engineering",
                "UST",
                "Indeed",
                "Applied",
                "Submitted",
                85,
                "Match",
                null,
                null);

        assertTrue(service.isAlreadySeen(
                "https://in.indeed.com/viewjob?jk=job777&tk=anotherSearchToken",
                "Lead I - Software Engineering",
                "UST"));
        assertTrue(service.isAlreadySeen(
                "https://www.naukri.com/job-listings-different-url-999",
                "Lead I — Software Engineering",
                "UST"));
        assertFalse(service.isAlreadySeen(
                "https://www.linkedin.com/jobs/view/999888777",
                "Java Backend Engineer",
                "Infosys"));
    }

    @Test
    void exportsReadableSingleLineFormattedCsvForApplications() {
        JobApplication app = new JobApplication();
        app.setUrl("https://www.linkedin.com/jobs/view/4484917376");
        app.setTitle("Full Stack Developer");
        app.setCompany("Papigen");
        app.setPlatform("LinkedIn");
        app.setStatus("Approval Needed");
        app.setMatchScore(75);
        app.setDetail("Skipped automatic waiting for 'Full Stack Developer'.\n\nReason: Account sign-in required. Career Page: https://careers.papigen.example/apply\n\nYou can review and submit manually from Approvals when ready.");
        when(jobApplicationRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(app));

        String csv = service.exportHistoryAsCsv();
        String[] lines = csv.trim().split("\\r?\\n");
        assertEquals(2, lines.length, "Header + 1 single-line data row");
        assertTrue(lines[0].contains("Company,Role,Platform,Status,Detail,Date,URL,Apply URL"));
        assertTrue(lines[1].contains("Papigen"));
        assertTrue(lines[1].contains("Account sign-in required."));
        assertTrue(lines[1].contains("https://www.linkedin.com/jobs/view/4484917376"));
        assertTrue(lines[1].contains("https://careers.papigen.example/apply"));
        assertFalse(lines[1].contains("Approvals when ready"), "Boilerplate notice should be stripped");
    }
}
