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

        String resumeSnippet = resumeParserService != null ? resumeParserService.getResumeSummarySnippet(4200) : "";
        String resumeLoc = resumeParserService != null ? resumeParserService.extractCandidateLocationFromResume() : "";
        String preferredLocs = settings != null && settings.getPreferredLocations() != null
                ? String.join(" | ", settings.getPreferredLocations())
                : "";
        String contextSnippet = jobContext == null ? "" : jobContext.substring(0, Math.min(jobContext.length(), 1200));

        String systemInstructions = "Respond ONLY with the concise exact answer for the job application form field, or exact word UNSURE only if impossible to determine.";

        String prompt = """
                Answer this job application form question using the candidate's full resume, profile, preferences, and job context.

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

                Candidate Full Resume:
                %s

                Job & Page Context:
                - Role: %s at %s
                - Requirements / Page Context: %s

                Form Question: "%s"

                Rules:
                1. Fresher / Experience: Candidate has %s years full-time experience (isFresher=%s). If fresher/0, answer "0" for years of full-time experience, "Yes" for fresher/entry-level questions, and rely truthfully on internships, degree, and projects from the resume (NEVER invent corporate years).
                2. Education / Degree: Use exact degree details from the resume (e.g. "B.Tech in Computer Science and Engineering" or "Bachelor's degree").
                3. Last Working Day / Notice: If candidate Notice Period is Immediate and asked for official last working day when serving notice, respond "Immediate" (or "Not serving notice").
                4. Location Priority: Always use Candidate's Resume Location (%s) as 1st preference for current/home/preferred city questions. Only if the question asks which job/office location to work at or relocate to and Resume Location is not applicable/listed, use the job/company location from Job Context or nearest Preferred Location.
                5. Numbers & Ratings: If asked for a number (years, salary, notice days), respond with ONLY the number (e.g. "0", "3", "25000"). For rating scales (1 to 10 or 1 to 5), respond ONLY with a single realistic integer in range (7 or 8 for resume skills, 4 for 1-5 scale, etc.).
                6. Radio Buttons / Dropdown Options: If options are provided inside the question, ALWAYS choose ONLY the single closest exact option text that fits candidate profile + resume + job preferences (e.g., "Immediate Joiner" if Notice Period is Immediate; "Yes" or "No" accurately matching candidate skills in the resume).
                7. Consent / Yes-No: Respond "Yes" for terms/privacy/consent/relocation/authorization questions unless profile contradicts. Respond concisely (under 20 characters for short fields unless a full explanation/why question).
                8. Never respond with "UNSURE" for education, skills, years of experience, projects, tools, ratings, relocation, or option-selection questions — synthesize accurately from the resume and profile. Only use UNSURE for genuinely unknown personal IDs (e.g. SSN/passport).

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
