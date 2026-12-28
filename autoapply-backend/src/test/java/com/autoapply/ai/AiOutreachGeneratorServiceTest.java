package com.autoapply.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AiOutreachGeneratorServiceTest {

    @Test
    void stripMarkdownForPlainTextRemovesHeadingBoldAndBacktickArtifacts() {
        String raw = """
                ## **Subject:** Application for **Java Architect**
                **Hello Hiring Manager,**

                I built `Spring Boot` microservices and would love to discuss the role.
                ```
                """;
        String cleaned = AiOutreachGeneratorService.stripMarkdownForPlainText(raw);
        assertFalse(cleaned.contains("**"), cleaned);
        assertFalse(cleaned.contains("##"), cleaned);
        assertFalse(cleaned.contains("`"), cleaned);
        assertTrue(cleaned.contains("Subject: Application for Java Architect"), cleaned);
        assertTrue(cleaned.contains("Hello Hiring Manager,"), cleaned);
        assertTrue(cleaned.contains("Spring Boot"), cleaned);
    }

    @Test
    void sanitizeCandidateOutreachStripsAssistantCreditSignatureUnlessPortfolioUrlMatches() {
        String raw = """
                Best regards,

                Rajnish Chauhan
                9876543210
                AutoApply AI developed by Rajnish Chauhan
                https://rajnishsystems.in
                """;
        String cleanedNoPortfolio = AiOutreachGeneratorService.sanitizeCandidateOutreach(raw, "");
        assertFalse(cleanedNoPortfolio.contains("AutoApply AI"), cleanedNoPortfolio);
        assertFalse(cleanedNoPortfolio.contains("rajnishsystems.in"), cleanedNoPortfolio);
        assertTrue(cleanedNoPortfolio.contains("Rajnish Chauhan"), cleanedNoPortfolio);

        String cleanedWithPortfolio = AiOutreachGeneratorService.sanitizeCandidateOutreach(raw, "https://rajnishsystems.in");
        assertFalse(cleanedWithPortfolio.contains("AutoApply AI"), cleanedWithPortfolio);
        assertTrue(cleanedWithPortfolio.contains("https://rajnishsystems.in"), cleanedWithPortfolio);
    }
}
