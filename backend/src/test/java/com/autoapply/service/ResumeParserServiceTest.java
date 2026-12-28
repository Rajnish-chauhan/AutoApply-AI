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
    }
}
