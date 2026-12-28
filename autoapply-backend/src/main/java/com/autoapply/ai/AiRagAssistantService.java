package com.autoapply.ai;

import com.autoapply.automation.JobScraperService;
import com.autoapply.domain.mongo.document.AiChatMessageDocument;
import com.autoapply.domain.mongo.repository.AiChatMessageDocumentRepository;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.JobApplication;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.ResumeParserService;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Spring AI RAG Assistant Chat combining:
 * 1. Candidate PDF Resume (MongoDB/Redis)
 * 2. Candidate Profile & QA Vault (PostgreSQL)
 * 3. Recent Applied Job History (PostgreSQL)
 * 4. Recent Operation Logs (Redis/MongoDB)
 * 5. Real-time Live Internet Job Market Data (JobScraperService)
 * 6. Executable [COMMAND: {...}] actions to update queries & QA Vault live!
 */
@Service
public class AiRagAssistantService {

    private static final Pattern COMMAND_PATTERN = Pattern.compile("\\[COMMAND:\\s*(.*?)\\]", Pattern.DOTALL);
    private static final List<String> MARKET_KEYWORDS = List.of(
            "search", "find", "job", "opening", "salary", "market", "latest", "company", "recruit");

    private final DynamicAiClientFactory aiClientFactory;
    private final ConfigurationService configurationService;
    private final ResumeParserService resumeParserService;
    private final JobApplicationRepository jobApplicationRepository;
    private final BotLogService botLogService;
    private final JobScraperService jobScraperService;
    private final AiChatMessageDocumentRepository chatRepository;
    private final ObjectMapper objectMapper;

    public AiRagAssistantService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            ResumeParserService resumeParserService,
            JobApplicationRepository jobApplicationRepository,
            BotLogService botLogService,
            JobScraperService jobScraperService,
            AiChatMessageDocumentRepository chatRepository,
            ObjectMapper objectMapper) {
        this.aiClientFactory = aiClientFactory;
        this.configurationService = configurationService;
        this.resumeParserService = resumeParserService;
        this.jobApplicationRepository = jobApplicationRepository;
        this.botLogService = botLogService;
        this.jobScraperService = jobScraperService;
        this.chatRepository = chatRepository;
        this.objectMapper = objectMapper;
    }

    public RagChatResponse chat(String sessionId, String userMessage) {
        String effectiveSession = (sessionId == null || sessionId.isBlank()) ? "default" : sessionId.trim();
        saveChatMessage(effectiveSession, "user", userMessage, List.of());

        CandidateProfile profile = configurationService.getOrCreateProfile();
        SearchSettings settings = configurationService.getOrCreateSettings();
        String resumeText = resumeParserService.extractResumeText();
        String resumeSnippet = resumeText.substring(0, Math.min(resumeText.length(), 3000));

        List<String> recentLogs = botLogService.getRecentLogs(null);
        String logsContext = recentLogs.stream()
                .skip(Math.max(0, recentLogs.size() - 10))
                .collect(Collectors.joining("\n"));

        List<JobApplication> recentJobs = jobApplicationRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .limit(10)
                .toList();
        String historyContext = recentJobs.stream()
                .map(j -> "%s | %s | %s | %s | %s".formatted(j.getCompany(), j.getTitle(), j.getPlatform(), j.getStatus(), j.getUrl()))
                .collect(Collectors.joining("\n"));

        StringBuilder webContext = new StringBuilder();
        String msgLower = userMessage.toLowerCase();
        if (MARKET_KEYWORDS.stream().anyMatch(msgLower::contains)) {
            try {
                String qTerm = settings.getQueries().isEmpty() ? "Software Engineer" : settings.getQueries().getFirst();
                List<JobScraperService.ScrapedJobResult> webResults = jobScraperService.fastScrapeJobs(qTerm, "India", 5);
                if (!webResults.isEmpty()) {
                    webContext.append("5. Live Internet Job Market Data (Real-time Web Search):\n");
                    for (JobScraperService.ScrapedJobResult r : webResults) {
                        webContext.append("- ").append(r.title())
                                .append(" at ").append(r.company())
                                .append(" (").append(r.platform()).append("): ")
                                .append(r.url()).append("\n");
                    }
                }
            } catch (Exception e) {
                webContext.append("5. Live Internet Search Notice: ").append(e.getMessage()).append("\n");
            }
        }

        String profileJson;
        try {
            profileJson = objectMapper.writeValueAsString(profile);
        } catch (Exception e) {
            profileJson = profile.getFullName() + " | Skills: " + profile.getSkills();
        }

        String prompt = """
                You are the autoapply-job Assistant agent. You have access to:
                1. Candidate's PDF Resume content:
                %s

                2. Stored Profile Configuration:
                %s

                3. Recent Applied Job History (from PostgreSQL database):
                %s

                4. Recent Operations Logs (from Redis/MongoDB):
                %s

                %s
                User Question: %s

                Instructions:
                1. Answer the user's question accurately and politely using the resume content, applied database history, profile configs, or live internet job market data.
                2. If they ask about their resume details or past job applications, retrieve it from the context fields.
                3. If they ask to search or add a new job role (e.g. "look for Python Developer jobs" or "add React Native"), append a command tag:
                [COMMAND: {"type": "append_query", "value": "Python Developer"}]
                4. If they state a salary preference or expected CTC (e.g. "my expected CTC is 12 LPA"), append a command tag:
                [COMMAND: {"type": "update_qa_vault", "key": "expected_ctc", "value": "12"}]
                """.formatted(resumeSnippet, profileJson, historyContext, logsContext, webContext.toString(), userMessage);

        String reply = aiClientFactory.callWithRetry(prompt);
        List<String> executedActions = new ArrayList<>();

        Matcher matcher = COMMAND_PATTERN.matcher(reply);
        String cleanedReply = reply;
        while (matcher.find()) {
            String rawTag = matcher.group(0);
            String jsonBody = matcher.group(1).trim();
            try {
                Map<String, Object> cmd = objectMapper.readValue(jsonBody, new TypeReference<>() {});
                String actionResult = configurationService.executeChatCommand(cmd);
                if (actionResult != null) {
                    executedActions.add(actionResult);
                    botLogService.info("RAG", "Executed AI Assistant command: " + actionResult);
                }
            } catch (Exception ignored) {
            }
            cleanedReply = cleanedReply.replace(rawTag, "").trim();
        }

        saveChatMessage(effectiveSession, "assistant", cleanedReply, executedActions);
        return new RagChatResponse(cleanedReply, executedActions);
    }

    public List<AiChatMessageDocument> getChatHistory(String sessionId) {
        String effectiveSession = (sessionId == null || sessionId.isBlank()) ? "default" : sessionId.trim();
        try {
            return chatRepository.findBySessionIdOrderByCreatedAtAsc(effectiveSession);
        } catch (Exception e) {
            return List.of();
        }
    }

    private void saveChatMessage(String sessionId, String role, String content, List<String> commands) {
        try {
            AiChatMessageDocument doc = new AiChatMessageDocument();
            doc.setSessionId(sessionId);
            doc.setRole(role);
            doc.setContent(content);
            doc.setExecutedCommands(commands);
            chatRepository.save(doc);
        } catch (Exception ignored) {
        }
    }

    public record RagChatResponse(String reply, List<String> executedCommands) {
    }
}
