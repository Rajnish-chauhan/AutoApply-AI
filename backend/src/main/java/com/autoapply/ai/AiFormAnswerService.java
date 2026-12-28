package com.autoapply.ai;

import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.ResumeParserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Spring AI responder for application form questions using full Resume + QA Vault + Location + Fresher context.
 */
@Service
public class AiFormAnswerService {

    private final DynamicAiClientFactory aiClientFactory;
    private final ConfigurationService configurationService;
    private final ResumeParserService resumeParserService;

    public AiFormAnswerService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService) {
        this(aiClientFactory, configurationService, null);
    }

    @Autowired
    public AiFormAnswerService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            ResumeParserService resumeParserService) {
        this.aiClientFactory = aiClientFactory;
        this.configurationService = configurationService;
        this.resumeParserService = resumeParserService;
    }

    public Optional<String> answerFormQuestion(String questionText, String jobTitle, String company) {
        return answerFormQuestion(questionText, jobTitle, company, "");
    }

    public Optional<String> answerFormQuestion(String questionText, String jobTitle, String company, String jobContext) {
        CandidateProfile cand = configurationService.getOrCreateProfile();
        SearchSettings settings = configurationService.getOrCreateSettings();
        CandidateQaVault qa = cand.getQaVault() != null ? cand.getQaVault() : new CandidateQaVault();
        String skills = cand.getSkills() != null ? String.join(", ", cand.getSkills()) : "";
        String expYears = qa.getExperienceYears() != null ? qa.getExperienceYears().trim() : "0";
        boolean isFresher = expYears.isBlank() || "0".equals(expYears) || "0.0".equals(expYears);

        String resumeSnippet = resumeParserService != null ? resumeParserService.getResumeSummarySnippet(1800) : "";
        String resumeLoc = resumeParserService != null ? resumeParserService.extractCandidateLocationFromResume() : "";
        String preferredLocs = settings != null && settings.getPreferredLocations() != null
                ? String.join(" | ", settings.getPreferredLocations())
                : "";
        String contextSnippet = jobContext == null ? "" : jobContext.substring(0, Math.min(jobContext.length(), 700));

        String systemInstructions = "Respond ONLY with the concise exact answer for the job application form field, or exact word UNSURE if truly impossible to infer.";

        String prompt = """
                Answer this job application form question using the candidate's real profile and resume.

                Candidate Profile:
                - Name: %s
                - Email: %s
                - Phone: %s %s
                - Skills: %s
                - Experience: %s
                - Fresher Status: %s
                - Notice Period: %s
                - Current CTC: %s LPA
                - Expected CTC: %s LPA
                - Work Authorization: %s
                - Willing to Relocate: %s
                - Resume Location (1st Preference): %s
                - Configured Preferred Locations: %s
                - Links: LinkedIn=%s, GitHub=%s, Portfolio=%s

                Candidate Resume Excerpt:
                %s

                Job & Page Context:
                - Role: %s at %s
                - Page/Description Snippet: %s

                Form Question: "%s"

                Rules:
                1. Fresher / Experience: Candidate has %s years full-time experience (isFresher=%s). If fresher/0, answer "0" for years of full-time experience, "Yes" for fresher/entry-level questions, and rely truthfully on internships/projects from the resume — NEVER fabricate extra corporate years.
                2. Location Priority: Always use Candidate's Resume Location (%s) as 1st preference for current/home/preferred city questions. Only if the question specifically asks which listed company/job location to work in (or relocate to) and Resume Location is not applicable/listed, use the job/company location from Page Context or nearest Preferred Location.
                3. Numbers & Ratings: If asked for a number (years, salary, notice days), respond with ONLY the number. For self-rating scales (e.g. 1 to 10 or 1 to 5), respond with ONLY a realistic integer in range (e.g. 7 or 8 for skills listed in resume, 6 otherwise).
                4. Choice / Yes-No: For yes/no questions respond ONLY "Yes" or "No". For terms/consent/privacy/accuracy acknowledgments respond "Yes". If options are listed in the question, reply ONLY with the closest exact matching option.
                5. Conciseness: Keep single-line field answers under 20 characters unless an essay/paragraph (like "why this company" or textarea) is explicitly requested.
                6. Never output placeholder text like "N/A" or "Not applicable" or mention AI tools.
                7. Only reply UNSURE if there is genuinely no reasonable answer from profile/resume/context.

                Answer:
                """.formatted(
                cand.getFullName(),
                cand.getEmail(),
                cand.getCountryCode(),
                cand.getPhone(),
                skills,
                expYears,
                isFresher ? "Yes (Fresher / Entry-level)" : "Experienced",
                qa.getNoticePeriod(),
                qa.getCurrentCtc(),
                qa.getExpectedCtc(),
                qa.getWorkAuthorization(),
                qa.getWillingToRelocate(),
                resumeLoc.isBlank() ? "Not specified in resume" : resumeLoc,
                preferredLocs.isBlank() ? "India" : preferredLocs,
                cand.getLinkedinUrl(),
                cand.getGithubUrl(),
                cand.getPortfolioUrl(),
                resumeSnippet.isBlank() ? "(No resume uploaded)" : resumeSnippet,
                jobTitle,
                company,
                contextSnippet.isBlank() ? "(Standard application modal)" : contextSnippet,
                questionText,
                expYears,
                isFresher,
                resumeLoc.isBlank() ? preferredLocs : resumeLoc);

        String reply = aiClientFactory.callWithRetry(systemInstructions, prompt);
        if (reply == null || reply.isBlank() || reply.startsWith("AI Service unavailable")) {
            return Optional.empty();
        }
        String cleaned = reply.strip().replaceAll("^\"|\"$", "").trim();
        if (cleaned.isBlank() || "UNSURE".equalsIgnoreCase(cleaned)) {
            return Optional.empty();
        }
        if (questionText != null && (questionText.toLowerCase().contains("why ")
                || questionText.toLowerCase().contains("describe ")
                || questionText.toLowerCase().contains("cover letter")
                || questionText.toLowerCase().contains("about yourself"))) {
            return Optional.of(cleaned);
        }
        String firstLine = cleaned.split("\\R")[0].trim();
        return firstLine.isBlank() || "UNSURE".equalsIgnoreCase(firstLine) ? Optional.empty() : Optional.of(firstLine);
    }
}
