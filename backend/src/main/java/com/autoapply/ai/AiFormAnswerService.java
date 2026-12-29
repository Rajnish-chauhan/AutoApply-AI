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

        String resumeSnippet = resumeParserService != null ? resumeParserService.getResumeSummarySnippet(5200) : "";
        String resumeLoc = resumeParserService != null ? resumeParserService.extractCandidateLocationFromResume() : "";
        String linkedinUrl = firstNonBlank(cand.getLinkedinUrl(), resumeParserService != null ? resumeParserService.extractLinkedinFromResume() : "");
        String githubUrl = firstNonBlank(cand.getGithubUrl(), resumeParserService != null ? resumeParserService.extractGithubFromResume() : "");
        String portfolioUrl = firstNonBlank(cand.getPortfolioUrl(), resumeParserService != null ? resumeParserService.extractPortfolioFromResume() : "");
        String email = firstNonBlank(cand.getEmail(), resumeParserService != null ? resumeParserService.extractEmailFromResume() : "");
        String phone = firstNonBlank(cand.getPhone(), resumeParserService != null ? resumeParserService.extractPhoneFromResume() : "");
        String preferredLocs = settings != null && settings.getPreferredLocations() != null
                ? String.join(" | ", settings.getPreferredLocations())
                : "";
        String contextSnippet = jobContext == null ? "" : jobContext.substring(0, Math.min(jobContext.length(), 1800));

        String systemInstructions = "You fill live job application forms professionally using the candidate's resume, skills, education, and profile. "
                + "Respond ONLY with the exact ready-to-submit form value in plain text (no markdown, no bullets, no labels). "
                + "When Options [...] are listed, reply ONLY with the exact chosen option text verbatim. "
                + "Only reply UNSURE for private personal ID numbers (SSN, Passport, Aadhaar, PAN) absent from the resume.";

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
                1. Fresher & Skills Accuracy: Candidate has %s years full-time experience (isFresher=%s). NEVER invent multi-year numbers (e.g. 2, 4, 6) if isFresher=true: answer "0" for total full-time corporate work years or skills missing from the resume (such as Ruby on Rails or Managing Engineering team), and answer "1" or "0" ONLY for technologies clearly built in projects/internships in the resume (e.g. Java, Spring Boot, SQL/PostgreSQL, AWS EC2, Docker, React).
                2. Yes/No Questions: Whenever the question asks a yes/no confirmation or ends with "(Y/N)" (such as "Are you comfortable with the given compensation range? (Y/N)"), respond ONLY with "Yes" or "No" — NEVER answer with salary amounts like "40k".
                3. Education / University / Current Company: Always extract exact degree, branch, university/college, graduation year, CGPA, and internship company directly from the resume. If asked current company/title and fresher with only internships, answer concisely from the resume or "Fresher".
                4. Last Working Day / Notice: If candidate Notice Period is Immediate, answer "Immediate" (or "0" if a number of days is expected).
                5. Location Priority: Always use Candidate's Resume Location (%s) as 1st preference for current/home/preferred city questions. Only if Resume Location does not apply or the question asks specifically for the office location on this job, use the job/company location from Job Context or nearest Preferred Location.
                6. Numbers & Ratings: If asked for years, salary, CGPA, or days, respond with ONLY the clean number (e.g. "0", "1", "3", "25000"). For rating scales (1 to 5 or 1 to 10), reply ONLY with an integer matching the resume (e.g. 4 on 1-5 or 8 on 1-10 for strong resume skills).
                7. Radio Buttons / Dropdown Options: Always pick and return ONLY the single closest exact option string verbatim from the provided options (e.g., "Immediate Joiner" or "Less than 30 days" if Immediate; "0-1 years" / "Less than 1 year" if fresher).
                8. Salutation / Name Prefix: When a field label is simply "Title", "Salutation", or "Prefix" alongside First Name / Last Name, ALWAYS answer "Mr" or "Ms" matching the candidate's gender (default "Mr" if unspecified) — NEVER answer "Doctor" or a job title.
                9. Long Text / Headline / Summary / Cover Letter / Source: Write concise, natural, ATS-strong plain text tailored to the role (using candidate links when relevant), and for source/referral questions answer "LinkedIn" or "Job Board". Never respond UNSURE for any resume, education, project, skill, experience, city, salary, notice, consent, relocation, cover letter, or option-selection question.

                Answer:
                """.formatted(
                cand.getFullName(),
                email,
                cand.getCountryCode(),
                phone,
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
                linkedinUrl,
                githubUrl,
                portfolioUrl,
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
        String cleaned = reply.strip()
                .replaceAll("^\"|\"$", "")
                .replace("**", "")
                .replaceAll("^(?i)answer\\s*:\\s*", "")
                .trim();
        if (cleaned.isBlank() || "UNSURE".equalsIgnoreCase(cleaned)) {
            return Optional.empty();
        }
        if (questionText != null && (questionText.toLowerCase().contains("why ")
                || questionText.toLowerCase().contains("describe ")
                || questionText.toLowerCase().contains("cover letter")
                || questionText.toLowerCase().contains("summary")
                || questionText.toLowerCase().contains("about yourself"))) {
            return Optional.of(cleaned);
        }
        String firstLine = cleaned.split("\\R")[0].trim();
        return firstLine.isBlank() || "UNSURE".equalsIgnoreCase(firstLine) ? Optional.empty() : Optional.of(firstLine);
    }

    private static String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary.trim();
        }
        return fallback != null ? fallback.trim() : "";
    }
}
