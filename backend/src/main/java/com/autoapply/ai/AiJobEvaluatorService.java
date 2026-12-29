package com.autoapply.ai;

import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobSearchFilterService;
import com.autoapply.service.ResumeParserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;

/**
 * Evaluates scraped job descriptions against candidate profile and search settings
 * using Spring AI (Ollama or Cloud LLM) with Redis score caching.
 */
@Service
public class AiJobEvaluatorService {

    private static final String REDIS_EVAL_PREFIX = "autoapply:ai:eval:";

    private final DynamicAiClientFactory aiClientFactory;
    private final ConfigurationService configurationService;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final BotLogService botLogService;
    private final ResumeParserService resumeParserService;
    private final JobSearchFilterService jobSearchFilterService;
    private final boolean redisEnabled;

    public AiJobEvaluatorService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            BotLogService botLogService) {
        this(aiClientFactory, configurationService, null, null, redisTemplate, objectMapper, botLogService, true);
    }

    public AiJobEvaluatorService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            BotLogService botLogService,
            @Value("${autoapply.redis.enabled:true}") boolean redisEnabled) {
        this(aiClientFactory, configurationService, null, null, redisTemplate, objectMapper, botLogService, redisEnabled);
    }

    @Autowired
    public AiJobEvaluatorService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            ResumeParserService resumeParserService,
            JobSearchFilterService jobSearchFilterService,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            BotLogService botLogService,
            @Value("${autoapply.redis.enabled:true}") boolean redisEnabled) {
        this.aiClientFactory = aiClientFactory;
        this.configurationService = configurationService;
        this.resumeParserService = resumeParserService;
        this.jobSearchFilterService = jobSearchFilterService != null ? jobSearchFilterService : new JobSearchFilterService();
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.botLogService = botLogService;
        this.redisEnabled = redisEnabled;
    }

    public JobEvaluationResult evaluateJob(String jobTitle, String jobDescription) {
        CandidateProfile profile = configurationService.getOrCreateProfile();
        SearchSettings settings = configurationService.getOrCreateSettings();

        JobSearchFilterService.FilterDecision filterDecision = jobSearchFilterService.evaluateFullListing(
                null, null, jobTitle, "", jobDescription, settings);
        if (!filterDecision.allowed()) {
            return new JobEvaluationResult(0, false, filterDecision.reason(), false, "{\"filtered\":true}");
        }

        String skillsStr = String.join(", ", profile.getSkills());
        String queriesStr = String.join(", ", settings.getQueries());
        String skipStr = String.join(", ", settings.getSkipKeywords());
        String expYears = profile.getQaVault() != null ? profile.getQaVault().getExperienceYears() : "0";
        boolean isFresher = expYears == null || expYears.isBlank() || "0".equals(expYears.trim()) || "0.0".equals(expYears.trim());
        String resumeSnippet = resumeParserService != null ? resumeParserService.getResumeSummarySnippet(1600) : "";
        String resumeLoc = resumeParserService != null ? resumeParserService.extractCandidateLocationFromResume() : "";
        int minScore = settings.getMinScore();
        String snippet = jobDescription == null ? "" : jobDescription.substring(0, Math.min(jobDescription.length(), 2000));

        String cacheKey = REDIS_EVAL_PREFIX + sha256(jobTitle + "|" + snippet + "|" + skillsStr + "|" + expYears + "|" + minScore);
        if (redisEnabled) {
            try {
                String cachedJson = redisTemplate.opsForValue().get(cacheKey);
                if (cachedJson != null && !cachedJson.isBlank()) {
                    return objectMapper.readValue(cachedJson, JobEvaluationResult.class);
                }
            } catch (Exception ignored) {
            }
        }

        String systemInstructions = "Act as an expert technical recruiter and ATS matching evaluator. Respond ONLY with valid JSON matching the requested schema.";

        String prompt = """
                Evaluate if this job listing matches the candidate's full resume and profile:
                Job Title: %s
                Job Description Snippet:
                %s

                Candidate Skills: %s
                Candidate Experience: %s
                Candidate Location (1st Pref): %s | Configured Locations: %s
                Candidate Target Roles: %s
                Skip Keywords (Reject if present): %s
                Candidate Resume Excerpt:
                %s

                Instructions:
                1. Return a JSON object with keys:
                   - "score": Integer score from 0 to 100 representing job match fit based on skills, projects, internships, and role alignment.
                   - "isMatch": true if score >= %d, else false.
                   - "reason": Brief 1-2 sentence explanation of why this job matches or fails.
                   - "shouldApprove": false (automated applying handles all matching jobs directly unless login/account/CAPTCHA blocks occur).

                Respond ONLY with valid JSON.
                """.formatted(
                jobTitle,
                snippet,
                skillsStr,
                isFresher ? "Fresher / Entry-Level (0 years full-time, check internship/projects in resume)" : expYears + " years",
                resumeLoc.isBlank() ? "Unspecified" : resumeLoc,
                String.join(", ", settings.getPreferredLocations()),
                queriesStr,
                skipStr,
                resumeSnippet.isBlank() ? "(No resume text)" : resumeSnippet,
                minScore);

        String reply = aiClientFactory.callWithRetry(systemInstructions, prompt);
        JobEvaluationResult result = parseEvaluationJson(reply, minScore);

        if (redisEnabled) {
            try {
                redisTemplate.opsForValue().set(cacheKey, objectMapper.writeValueAsString(result), Duration.ofHours(6));
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    public JobEvaluationResult parseEvaluationJson(String reply, int minScore) {
        String jsonStr = extractJsonObject(reply);
        if (jsonStr != null) {
            try {
                JsonNode node = objectMapper.readTree(jsonStr);
                int score = Math.max(0, Math.min(100, node.path("score").asInt(50)));
                boolean isMatch = score >= minScore;
                String reason = node.path("reason").asString("Evaluated by AI model.");
                boolean shouldApprove = node.has("shouldApprove")
                        ? node.path("shouldApprove").asBoolean(false)
                        : node.path("should_approve").asBoolean(false);
                return new JobEvaluationResult(score, isMatch, reason, shouldApprove, jsonStr);
            } catch (Exception e) {
                botLogService.warn("AI", "Error parsing AI evaluation JSON: " + e.getMessage());
            }
        }
        return new JobEvaluationResult(50, false, "Could not parse structured evaluation from AI model.", true, reply);
    }

    public static String extractJsonObject(String text) {
        if (text == null) {
            return null;
        }
        int start = text.indexOf('{');
        if (start == -1) {
            return null;
        }
        int depth = 0;
        for (int i = start; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return text.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    public record JobEvaluationResult(int score, boolean isMatch, String reason, boolean shouldApprove, String rawJson) {
    }
}
