package com.autoapply;

import com.autoapply.domain.mongo.repository.AiChatMessageDocumentRepository;
import com.autoapply.domain.mongo.repository.BotLogDocumentRepository;
import com.autoapply.domain.mongo.repository.ResumeDocumentRepository;
import com.autoapply.domain.mongo.repository.ScrapedJobDocumentRepository;
import org.junit.jupiter.api.Test;
import org.openpdf.text.Document;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AutoApplyContextAndApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ResumeDocumentRepository resumeDocumentRepository;
    @MockitoBean
    private ScrapedJobDocumentRepository scrapedJobDocumentRepository;
    @MockitoBean
    private BotLogDocumentRepository botLogDocumentRepository;
    @MockitoBean
    private AiChatMessageDocumentRepository aiChatMessageDocumentRepository;
    @MockitoBean
    private StringRedisTemplate stringRedisTemplate;
    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @Test
    void contextLoadsDualJpaAndServesDashboardMetrics() throws Exception {
        mockMvc.perform(get("/api/dashboard/metrics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyApplyCap").value(25))
                .andExpect(jsonPath("$.safeMode").value(true))
                .andExpect(jsonPath("$.platforms.Indeed").value(0));
    }

    @Test
    void validatesAndPersistsProfileQaVaultInPostgres() throws Exception {
        String validPayload = """
                {
                  "fullName": "Rajnish Chauhan",
                  "email": "rajnish@example.com",
                  "phone": "9876543210",
                  "countryCode": "+91",
                  "skills": ["Java 25", "Spring Boot", "Spring AI", "React"],
                  "qaVault": {
                    "experienceYears": "3.5",
                    "noticePeriod": "Immediate",
                    "currentCtc": "12",
                    "expectedCtc": "18.5",
                    "workAuthorization": "Yes",
                    "requireSponsorship": "No",
                    "willingToRelocate": "Yes",
                    "gender": "Decline to state"
                  }
                }
                """;

        mockMvc.perform(put("/api/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Rajnish Chauhan"))
                .andExpect(jsonPath("$.qaVault.expectedCtc").value("18.5"));
    }

    @Test
    void rejectsNonNumericCtcValidation() throws Exception {
        String invalidPayload = """
                {
                  "fullName": "Rajnish Chauhan",
                  "email": "rajnish@example.com",
                  "qaVault": {
                    "experienceYears": "abc",
                    "expectedCtc": "18"
                  }
                }
                """;

        mockMvc.perform(put("/api/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Failed"));
    }

    @Test
    void savesAndMasksEncryptedCredentials() throws Exception {
        String credsPayload = """
                {
                  "naukriEmail": "user@naukri.com",
                  "naukriPassword": "secret-password",
                  "smtpServer": "smtp.gmail.com",
                  "smtpPort": 587,
                  "smtpEmail": "sender@gmail.com",
                  "smtpPassword": "app-password-123"
                }
                """;

        mockMvc.perform(put("/api/credentials")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credsPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.naukriEmail").value("user@naukri.com"))
                .andExpect(jsonPath("$.hasNaukriPassword").value(true))
                .andExpect(jsonPath("$.hasSmtpPassword").value(true))
                .andExpect(jsonPath("$.smtpVerified").value(false));

        String invalidPortPayload = credsPayload.replace("\"smtpPort\": 587", "\"smtpPort\": 99999");
        mockMvc.perform(put("/api/credentials")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPortPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Failed"));

        String badFormatSmtpTest = """
                {
                  "smtpServer": "not a host",
                  "smtpPort": 587,
                  "smtpEmail": "not-an-email",
                  "smtpPassword": "random-password"
                }
                """;
        mockMvc.perform(post("/api/credentials/smtp/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badFormatSmtpTest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(false));
    }

    @Test
    void exposesLocationsAndSettingsEndpoints() throws Exception {
        mockMvc.perform(get("/api/settings/locations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.India.Maharashtra").isArray());

        mockMvc.perform(get("/api/settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minScore").value(50));
    }

    @Test
    void updatesSettingsNormalizesFieldsAndRejectsInvalidDelayRange() throws Exception {
        String updatePayload = """
                {
                  "queries": ["Java Architect"],
                  "skipKeywords": ["PHP"],
                  "preferredLocations": ["Pune, Maharashtra, India"],
                  "targetPlatforms": ["Indeed", "LinkedIn"],
                  "minScore": 65,
                  "maxJobsPerQuery": 25,
                  "experienceLevel": "Mid",
                  "jobType": "Full-time",
                  "locationType": "Remote",
                  "locationScope": "Entire Country",
                  "aiProvider": "local",
                  "ollamaBaseUrl": " http://127.0.0.1:11434 ",
                  "ollamaModel": " qwen2.5-coder:7b ",
                  "cloudAiPreset": "OpenAI / ChatGPT",
                  "cloudAiBaseUrl": "https://api.openai.com/v1",
                  "cloudAiModel": "gpt-4o-mini",
                  "cloudAiAuthType": "api_key",
                  "safeMode": true,
                  "dailyApplyCap": 100,
                  "minDelaySeconds": 10,
                  "maxDelaySeconds": 25
                }
                """;

        mockMvc.perform(put("/api/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ollamaBaseUrl").value("http://127.0.0.1:11434"))
                .andExpect(jsonPath("$.ollamaModel").value("qwen2.5-coder:7b"))
                .andExpect(jsonPath("$.dailyApplyCap").value(100));

        String invalidDelayPayload = updatePayload.replace("\"minDelaySeconds\": 10", "\"minDelaySeconds\": 60");
        mockMvc.perform(put("/api/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidDelayPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));

        mockMvc.perform(post("/api/dashboard/logs/clear"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleared").value(true));
        verify(botLogDocumentRepository).deleteAll();

        mockMvc.perform(delete("/api/ai/chat/history").param("sessionId", "test-session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleared").value(true));
    }

    @Test
    void allowsOptionalProfileFieldsWhenSavingPhoneWithCountryCode() throws Exception {
        String partialPhonePayload = """
                {
                  "fullName": "",
                  "email": "",
                  "countryCode": "+44",
                  "phone": "7700900077"
                }
                """;

        mockMvc.perform(put("/api/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(partialPhonePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.countryCode").value("+44"))
                .andExpect(jsonPath("$.phone").value("7700900077"));
    }

    @Test
    void savesListsAndDeletesOutreachDraftsAndReportsSmtpStatus() throws Exception {
        mockMvc.perform(get("/api/contacts/smtp-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.port").isNumber());

        String draftPayload = """
                {
                  "toEmail": "hr@acme.dev",
                  "company": "Acme Corp",
                  "role": "Java Architect",
                  "subject": "Application for Java Architect",
                  "body": "Hello Hiring Team, I am interested in the role."
                }
                """;

        mockMvc.perform(post("/api/contacts/drafts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientEmail").value("hr@acme.dev"))
                .andExpect(jsonPath("$.subject").value("Application for Java Architect"));

        String listJson = mockMvc.perform(get("/api/contacts/drafts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].company").value("Acme Corp"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        Long createdId = Long.valueOf(listJson.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mockMvc.perform(delete("/api/contacts/drafts/" + createdId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true));
    }

    @Test
    void uploadsValidPdfResumeAndRejectsInvalidFiles() throws Exception {
        ByteArrayOutputStream pdfOut = new ByteArrayOutputStream();
        try (Document pdfDoc = new Document()) {
            PdfWriter.getInstance(pdfDoc, pdfOut);
            pdfDoc.open();
            pdfDoc.add(new Paragraph("Rajnish Chauhan - Senior Java Spring Boot Developer"));
        }

        MockMultipartFile pdfFile = new MockMultipartFile(
                "file",
                "integration-test-resume.pdf",
                MediaType.APPLICATION_PDF_VALUE,
                pdfOut.toByteArray());

        Path uploaded = Paths.get("./target/test-uploads/integration-test-resume.pdf").toAbsolutePath().normalize();
        try {
            mockMvc.perform(multipart("/api/profile/resume/upload").file(pdfFile))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.fileName").value("integration-test-resume.pdf"))
                    .andExpect(jsonPath("$.pageCount").value(1))
                    .andExpect(jsonPath("$.preview", containsString("Rajnish Chauhan")));

            mockMvc.perform(get("/api/profile"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.parsedResume.fileName").value("integration-test-resume.pdf"))
                    .andExpect(jsonPath("$.parsedResume.pageCount").value(1));
        } finally {
            Files.deleteIfExists(uploaded);
        }

        MockMultipartFile badFile = new MockMultipartFile(
                "file",
                "notes.txt",
                MediaType.TEXT_PLAIN_VALUE,
                "not a pdf".getBytes());

        mockMvc.perform(multipart("/api/profile/resume/upload").file(badFile))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));

        MockMultipartFile disguisedFile = new MockMultipartFile(
                "file",
                "fake.pdf",
                MediaType.APPLICATION_PDF_VALUE,
                "#!/bin/sh\necho not a pdf".getBytes());

        mockMvc.perform(multipart("/api/profile/resume/upload").file(disguisedFile))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid Request"));
    }

    @Test
    void handlesApplySelectedEndpointGracefully() throws Exception {
        mockMvc.perform(post("/api/jobs/apply-selected")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobIds\": []}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.queued").value(0));
    }
}
