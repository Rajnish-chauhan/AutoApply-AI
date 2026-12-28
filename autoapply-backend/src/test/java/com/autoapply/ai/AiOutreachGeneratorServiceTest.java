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
}
