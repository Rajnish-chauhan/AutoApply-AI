package com.autoapply.ai;

import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.service.ConfigurationService;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Spring AI fallback responder for unknown ATS application form questions.
 */
@Service
public class AiFormAnswerService {

    private final DynamicAiClientFactory aiClientFactory;
    private final ConfigurationService configurationService;

    public AiFormAnswerService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService) {
        this.aiClientFactory = aiClientFactory;
        this.configurationService = configurationService;
    }

    public Optional<String> answerFormQuestion(String questionText, String jobTitle, String company) {
        CandidateProfile cand = configurationService.getOrCreateProfile();
        CandidateQaVault qa = cand.getQaVault() != null ? cand.getQaVault() : new CandidateQaVault();
        String skills = cand.getSkills() != null ? String.join(", ", cand.getSkills()) : "";

        String systemInstructions = "Respond ONLY with the concise answer for the application form field, or exact word UNSURE if unknown.";

        String prompt = """
                Answer the following job application form question for the candidate.

                Candidate Profile:
                - Name: %s
                - Skills: %s
                - Experience: %s years
                - Notice Period: %s
                - Current CTC: %s LPA
                - Expected CTC: %s LPA
                - Work Authorization: %s
                - Willing to Relocate: %s

                Job: %s at %s

                Form Question: "%s"

                Rules:
                1. If the question asks for a number (years, salary, notice days, etc.), respond with ONLY the number.
                2. If the question asks for a self-rating on a scale (e.g. 1 to 10 or 1 to 5), respond with ONLY a single integer inside that scale (such as 7 or 8 for listed skills, or 6 otherwise).
                3. If the question is yes/no, respond with ONLY "Yes" or "No".
                4. If it's a city/location question, respond with a concrete city name such as "Bengaluru" or "Noida" (not "Open to relocation").
                5. Keep short-field answers concise (under 20 characters unless an essay/description is explicitly requested).
                6. Only respond UNSURE if there is genuinely no reasonable professional default (never for rating scales, yes/no, or standard candidate questions).
                7. Never respond with placeholder text like "N/A" or "Not applicable" - give a real answer or say UNSURE.

                Answer:
                """.formatted(
                cand.getFullName(), skills,
                qa.getExperienceYears(), qa.getNoticePeriod(),
                qa.getCurrentCtc(), qa.getExpectedCtc(),
                qa.getWorkAuthorization(), qa.getWillingToRelocate(),
                jobTitle, company, questionText);

        String reply = aiClientFactory.callWithRetry(systemInstructions, prompt);
        if (reply == null || reply.isBlank() || reply.startsWith("AI Service unavailable")) {
            return Optional.empty();
        }
        String firstLine = reply.strip().split("\\R")[0].trim();
        if (firstLine.isBlank() || "UNSURE".equalsIgnoreCase(firstLine)) {
            return Optional.empty();
        }
        return Optional.of(firstLine);
    }
}
