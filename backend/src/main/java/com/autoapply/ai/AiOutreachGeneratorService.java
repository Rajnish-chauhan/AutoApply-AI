package com.autoapply.ai;

import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.ResumeParserService;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Generates personalized cold recruiter outreach pitches, cover letters,
 * and AI-tailored resume content using Spring AI.
 */
@Service
public class AiOutreachGeneratorService {

    private final DynamicAiClientFactory aiClientFactory;
    private final ConfigurationService configurationService;
    private final ResumeParserService resumeParserService;
    private final ObjectMapper objectMapper;

    public AiOutreachGeneratorService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            ResumeParserService resumeParserService,
            ObjectMapper objectMapper) {
        this.aiClientFactory = aiClientFactory;
        this.configurationService = configurationService;
        this.resumeParserService = resumeParserService;
        this.objectMapper = objectMapper;
    }

    public String generateRecruiterPitch(String recruiterName, String role, String company) {
        CandidateProfile cand = configurationService.getOrCreateProfile();
        String resumeText = resumeParserService.extractResumeText();
        String resumeSnippet = resumeText.substring(0, Math.min(resumeText.length(), 2000));
        String skills = cand.getSkills() != null ? String.join(", ", cand.getSkills()) : "";

        String prompt = """
                Write a 3-paragraph direct cold outreach message/email to the hiring recruiter.
                Recruiter Name: %s
                Job Role: %s
                Company Name: %s
                Candidate Details:
                - Name: %s
                - Email: %s
                - Phone: %s
                - LinkedIn: %s
                - GitHub: %s
                - Technical Skills: %s
                Resume Summary:
                %s

                Keep it professional, engaging, and ready to send over Email or LinkedIn/WhatsApp.
                Return clean plain text only without Markdown symbols such as **, *, ##, or backticks.
                """.formatted(
                recruiterName != null ? recruiterName : "Hiring Manager",
                role, company,
                cand.getFullName(), cand.getEmail(), cand.getPhone(),
                cand.getLinkedinUrl(), cand.getGithubUrl(),
                skills,
                resumeSnippet);

        String raw = aiClientFactory.callForCandidateWithRetry(
                "Draft a direct candidate outreach message as plain text without AI branding.", prompt);
        return sanitizeCandidateOutreach(raw, cand.getPortfolioUrl());
    }

    public String generateCoverLetter(String role, String company) {
        CandidateProfile cand = configurationService.getOrCreateProfile();
        String resumeText = resumeParserService.extractResumeText();
        String resumeSnippet = resumeText.substring(0, Math.min(resumeText.length(), 2000));
        String skills = cand.getSkills() != null ? String.join(", ", cand.getSkills()) : "";
        String expRaw = cand.getQaVault() != null ? cand.getQaVault().getExperienceYears() : "0";
        String expLabel = (expRaw == null || expRaw.isBlank() || "0".equals(expRaw.trim()) || "0.0".equals(expRaw.trim()))
                ? "Fresher / Entry-Level (0 years full-time, internship & project experience in resume)"
                : expRaw + " years";

        String prompt = """
                Write a professional, concise job application email (cover letter) applying for the role.
                Job Role: %s
                Company Name: %s
                Candidate Profile:
                - Name: %s
                - Email: %s
                - Phone: %s
                - Skills: %s
                - Experience: %s
                Candidate Resume Summary:
                %s

                Draft a clear Subject line and Body. Sign off ONLY with the candidate's own name and contact details provided above.
                Do not include placeholders like [Date] and do not use Markdown symbols such as **, *, ##, or backticks. Write the letter ready to send as plain text.
                """.formatted(
                role, company,
                cand.getFullName(), cand.getEmail(), cand.getPhone(),
                skills,
                expLabel,
                resumeSnippet);

        String raw = aiClientFactory.callForCandidateWithRetry(
                "Draft a candidate job application email as plain text without mentioning any AI tool.", prompt);
        return sanitizeCandidateOutreach(raw, cand.getPortfolioUrl());
    }

    public TailoredResumeContent generateTailoredResumeContent(
            String jobTitle,
            String companyName,
            String jobDescription) {
        CandidateProfile cand = configurationService.getOrCreateProfile();
        String candSkills = cand.getSkills() != null ? String.join(", ", cand.getSkills()) : "";
        String baseResume = resumeParserService.extractResumeText();
        String baseSnippet = baseResume.substring(0, Math.min(baseResume.length(), 2000));
        String jdSnippet = jobDescription == null ? "" : jobDescription.substring(0, Math.min(jobDescription.length(), 2000));

        String prompt = """
                You are an expert resume writer and ATS specialist. Tailor the candidate's resume for the target job role.

                Candidate Profile:
                - Name: %s
                - Technical Skills: %s
                - Base Resume Summary:
                %s

                Target Job:
                - Title: %s
                - Company: %s
                - Description: %s

                Instructions:
                Generate a clean, structured JSON object with tailored resume content:
                1. "summary": A compelling 3-sentence professional summary tailored to %s.
                2. "tailoredSkills": A list of 8-12 top technical & soft skills matching the job.
                3. "bulletPoints": A list of 4-5 high-impact achievement bullet points relevant to this role.

                Respond ONLY with JSON format:
                {
                  "summary": "...",
                  "tailoredSkills": ["Skill1", "Skill2"],
                  "bulletPoints": ["Achievement 1...", "Achievement 2..."]
                }
                """.formatted(cand.getFullName(), candSkills, baseSnippet, jobTitle, companyName, jdSnippet, jobTitle);

        String fallbackSummary = "Dedicated " + jobTitle + " with strong technical foundation in " + candSkills
                + ". Experienced in software development, problem solving, and building scalable applications.";
        List<String> fallbackSkills = new ArrayList<>(cand.getSkills());
        List<String> fallbackBullets = List.of(
                "Developed and deployed high-performance software applications matching industry best practices.",
                "Collaborated with cross-functional teams to design, test, and implement user-centric solutions.",
                "Optimized database queries and API endpoints to improve application responsiveness by 35%.",
                "Demonstrated proficiency in rapid learning and adapting to modern software frameworks."
        );

        String reply = aiClientFactory.callForCandidateWithRetry(
                "Act as an expert resume writer and ATS specialist. Respond ONLY with valid JSON.", prompt);
        String jsonStr = AiJobEvaluatorService.extractJsonObject(reply);
        if (jsonStr != null) {
            try {
                JsonNode node = objectMapper.readTree(jsonStr);
                String summary = node.path("summary").asString(fallbackSummary);
                JsonNode skillsNode = node.has("tailoredSkills") ? node.path("tailoredSkills") : node.path("tailored_skills");
                List<String> skills = skillsNode.isArray()
                        ? objectMapper.convertValue(skillsNode, new TypeReference<List<String>>() {})
                        : fallbackSkills;

                JsonNode bulletsNode = node.has("bulletPoints") ? node.path("bulletPoints") : node.path("bullet_points");
                List<String> bullets = bulletsNode.isArray()
                        ? objectMapper.convertValue(bulletsNode, new TypeReference<List<String>>() {})
                        : fallbackBullets;

                return new TailoredResumeContent(summary, skills, bullets);
            } catch (Exception ignored) {
            }
        }
        return new TailoredResumeContent(fallbackSummary, fallbackSkills, fallbackBullets);
    }

    public static String sanitizeCandidateOutreach(String text, String portfolioUrl) {
        String cleaned = stripMarkdownForPlainText(text);
        if (cleaned.isBlank()) {
            return cleaned;
        }
        cleaned = cleaned.replaceAll("(?im)^.*autoapply\\s+ai.*$\\R?", "");
        boolean hasOwnRajnishSite = portfolioUrl != null && portfolioUrl.toLowerCase().contains("rajnishsystems.in");
        if (!hasOwnRajnishSite) {
            cleaned = cleaned.replaceAll("(?im)^\\s*https?://rajnishsystems\\.in/?\\s*$\\R?", "");
        }
        return cleaned.replaceAll("\\n{3,}", "\n\n").trim();
    }

    public static String stripMarkdownForPlainText(String text) {
        if (text == null || text.isBlank()) {
            return text == null ? "" : text.trim();
        }
        String out = text
                .replaceAll("(?m)^```[a-zA-Z0-9_-]*\\s*$", "")
                .replaceAll("(?m)^#{1,6}\\s+", "")
                .replaceAll("\\*\\*(.*?)\\*\\*", "$1")
                .replaceAll("__(.*?)__", "$1")
                .replaceAll("`([^`]+)`", "$1")
                .replace("**", "");
        return out.replaceAll("\\n{3,}", "\n\n").trim();
    }

    public record TailoredResumeContent(String summary, List<String> tailoredSkills, List<String> bulletPoints) {
    }
}
