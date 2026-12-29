package com.autoapply.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ResumeParserServiceTest {

    @Test
    void extractsCandidateLocationFromResumeHeaderCleanly() {
        String resumeText = """
                RAJNISH CHAUHAN
                Phone: +91-8354003243 | Email: contact@rajnishsystems.in | Portfolio: rajnishsystems.in
                Noida, India | GitHub: github.com/Rajnish-chauhan | LinkedIn: linkedin.com/in/rajnishchauhandeveloper
                Professional Summary
                Java Backend Developer specializing in Java 21, Spring Boot, Spring Security, and Spring AI
                """;

        assertEquals("Noida, India", ResumeParserService.extractLocationFromText(resumeText));
        assertEquals("https://www.linkedin.com/in/rajnishchauhandeveloper", ResumeParserService.extractLinkedinFromText(resumeText));
        assertEquals("https://github.com/Rajnish-chauhan", ResumeParserService.extractGithubFromText(resumeText));
        assertEquals("https://rajnishsystems.in", ResumeParserService.extractPortfolioFromText(resumeText));
        assertEquals("contact@rajnishsystems.in", ResumeParserService.extractEmailFromText(resumeText));
        assertEquals("8354003243", ResumeParserService.extractPhoneFromText(resumeText));
    }
}
