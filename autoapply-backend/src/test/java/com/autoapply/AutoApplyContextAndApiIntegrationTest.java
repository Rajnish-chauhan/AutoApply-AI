package com.autoapply;

import com.autoapply.domain.mongo.repository.AiChatMessageDocumentRepository;
import com.autoapply.domain.mongo.repository.BotLogDocumentRepository;
import com.autoapply.domain.mongo.repository.ResumeDocumentRepository;
import com.autoapply.domain.mongo.repository.ScrapedJobDocumentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
                .andExpect(jsonPath("$.hasSmtpPassword").value(true));
    }

    @Test
    void exposesLocationsAndSettingsEndpoints() throws Exception {
        mockMvc.perform(get("/api/settings/locations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.India.Maharashtra").isArray());

        mockMvc.perform(get("/api/settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minScore").value(70));
    }
}
