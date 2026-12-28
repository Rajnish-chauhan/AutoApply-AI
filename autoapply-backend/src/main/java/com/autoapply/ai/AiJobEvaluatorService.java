package com.autoapply.ai;

import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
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
    private final boolean redisEnabled;

    public AiJobEvaluatorService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            BotLogService botLogService) {
        this(aiClientFactory, configurationService, redisTemplate, objectMapper, botLogService, true);
    }

    @Autowired
    public AiJobEvaluatorService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            BotLogService botLogService,
            @Value("${autoapply.redis.enabled:true}") boolean redisEnabled) {
        this.aiClientFactory = aiClientFactory;
        this.configurationService = configurationService;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.botLogService = botLogService;
        this.redisEnabled = redisEnabled;
    }

    public JobEvaluationResult evaluateJob(String jobTitle, String jobDescription) {
        CandidateProfile profile = configurationService.getOrCreateProfile();
        SearchSettings settings = configurationService.getOrCreateSettings();

        String skillsStr = String.join(", ", profile.getSkills());
        String queriesStr = String.join(", ", settings.getQueries());
        String skipStr = String.join(", ", settings.getSkipKeywords());
        int minScore = settings.getMinScore();
        String snippet = jobDescription == null ? "" : jobDescription.substring(0, Math.min(jobDescription.length(), 2000));

        String cacheKey = REDIS_EVAL_PREFIX + sha256(jobTitle + "|" + snippet + "|" + skillsStr + "|" + minScore);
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
                Evaluate if this job listing matches the candidate's target profile:
                Job Title: %s
                Job Description Snippet:
                %s

                Candidate Skills: %s
                Candidate Target Roles: %s
                Skip Keywords (Reject if present): %s

                Instructions:
                1. Return a JSON object with keys:
                   - "score": Integer score from 0 to 100 representing job match fit.
                   - "isMatch": true if score >= %d, else false.
                   - "reason": Brief 1-2 sentence explanation of why this job matches or fails.
                   - "shouldApprove": true if job title is borderline, non-standard, or salary is unusually high/low requiring human approval.

                Respond ONLY with valid JSON.
                """.formatted(jobTitle, snippet, skillsStr, queriesStr, skipStr, minScore);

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
                int score = node.path("score").asInt(50);
                boolean isMatch = node.has("isMatch")
                        ? node.path("isMatch").asBoolean(score >= minScore)
                        : node.path("is_match").asBoolean(score >= minScore);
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
