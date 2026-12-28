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

    private static final Pattern COMMAND_PATTERN =
            Pattern.compile("\\[COMMAND:\\s*(.*?)\\]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CODE_REQUEST_PATTERN = Pattern.compile(
            "(?i)\\b(write|create|generate|code|implement|debug|fix|solve|build)\\s+(?:a\\s+|an\\s+|the\\s+|me\\s+)?(?:python|java|javascript|typescript|c\\+\\+|c#|sql|html|css|react|node|golang|rust|program|script|function|class|algorithm|app|website|api|leetcode|dsa)\\b"
    );
    private static final Pattern JOB_CONTEXT_PATTERN = Pattern.compile(
            "(?i)\\b(job|jobs|resume|cv|apply|applied|applying|application|interview|cover\\s+letter|outreach|email|recruiter|hr|role|opening|career|company|linkedin|naukri|indeed|salary|ctc|query|queries|preference|vault|fresher)\\b"
    );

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

    private static final List<String> MARKET_KEYWORDS = List.of(
            "search", "find", "job", "opening", "salary", "market", "latest", "company", "recruit");

    static boolean isOffTopicNonJobRequest(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return false;
        }
        String trimmed = userMessage.trim();
        if (JOB_CONTEXT_PATTERN.matcher(trimmed).find()) {
            return false;
        }
        return CODE_REQUEST_PATTERN.matcher(trimmed).find();
    }

    public RagChatResponse chat(String sessionId, String userMessage) {
        String effectiveSession = (sessionId == null || sessionId.isBlank()) ? "default" : sessionId.trim();
        saveChatMessage(effectiveSession, "user", userMessage, List.of());

        if (isOffTopicNonJobRequest(userMessage)) {
            String refusal = "I am AutoApply AI and can only help with job search tasks — such as summarizing your resume, finding jobs, evaluating fit, answering application forms, or writing recruiter and cover emails.";
            saveChatMessage(effectiveSession, "assistant", refusal, List.of());
            return new RagChatResponse(refusal, List.of());
        }

        CandidateProfile profile = configurationService.getOrCreateProfile();
        SearchSettings settings = configurationService.getOrCreateSettings();
        String resumeText = resumeParserService.extractResumeText();
        String resumeSnippet = resumeText.substring(0, Math.min(resumeText.length(), 3000));
        String resumeLocation = resumeParserService.extractCandidateLocationFromResume();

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

        String expYears = profile.getQaVault() != null ? profile.getQaVault().getExperienceYears() : "0";
        boolean isFresher = expYears == null || expYears.isBlank() || "0".equals(expYears.trim()) || "0.0".equals(expYears.trim());

        String systemInstructions = """
                You act solely as the candidate's Job Search & Career Automation Assistant inside AutoApply AI.
                Strict rules:
                1. ONLY help with job search work: summarizing the resume/profile, finding/summarizing jobs, evaluating job fit, tracking applications, updating search/QA preferences, and writing job application or recruiter emails.
                2. NEVER write programming code, scripts, algorithms, apps, or answer unrelated general topics. Politely decline and remind the user what AutoApply AI handles.
                3. Do NOT repeat developer credits or URLs in normal answers unless the user explicitly asks who you are or who developed you.
                4. When the user asks "what can you do", clearly summarize AutoApply AI's capabilities (job search across LinkedIn/Indeed/Naukri/Web, resume matching, automated applying, resume tailoring, outreach emails).
                5. Avoid redundant **markdown** wrapping around normal words.
                If the user asks to search or add a new target job role (for example "look for Python Developer jobs"), append:
                [COMMAND: {"type": "append_query", "value": "Python Developer"}]
                If the user states a salary preference or expected CTC (for example "my expected CTC is 12 LPA"), append:
                [COMMAND: {"type": "update_qa_vault", "key": "expected_ctc", "value": "12"}]""";

        String prompt = """
                Context:
                1. Candidate PDF Resume:
                %s

                2. Stored Profile Configuration (Fresher=%s, Resume Location 1st Pref='%s', Configured Locations=%s):
                %s

                3. Recent Applied Job History:
                %s

                4. Recent Operations Logs:
                %s

                %s
                User Question: %s
                """.formatted(
                resumeSnippet,
                isFresher,
                resumeLocation.isBlank() ? "Not detected" : resumeLocation,
                settings.getPreferredLocations(),
                profileJson,
                historyContext,
                logsContext,
                webContext.toString(),
                userMessage);

        String reply = aiClientFactory.callWithRetry(systemInstructions, prompt);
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
        cleanedReply = cleanedReply
                .replaceAll("(?m)^```(?:json)?\\s*$", "")
                .replaceAll("\\*\\*\\s*\\*\\*", "")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();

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

    public void clearChatHistory(String sessionId) {
        String effectiveSession = (sessionId == null || sessionId.isBlank()) ? "default" : sessionId.trim();
        try {
            chatRepository.deleteBySessionId(effectiveSession);
        } catch (Exception ignored) {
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
