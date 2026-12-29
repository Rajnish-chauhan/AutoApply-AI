package com.autoapply.ai;

import com.autoapply.automation.BotOrchestratorService;
import com.autoapply.automation.BotStateHolder;
import com.autoapply.automation.JobScraperService;
import com.autoapply.domain.mongo.document.AiChatMessageDocument;
import com.autoapply.domain.mongo.repository.AiChatMessageDocumentRepository;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.JobApplication;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.domain.postgres.repository.JobApplicationRepository;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobSearchFilterService;
import com.autoapply.service.LocationHierarchyService;
import com.autoapply.service.ResumeParserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Spring AI RAG & Task-Executing Agent combining:
 * 1. Candidate PDF Resume (MongoDB/Redis)
 * 2. Candidate Profile, QA Vault & Job Search Filters (PostgreSQL)
 * 3. Applied / Pending / Approval Queue Jobs (PostgreSQL)
 * 4. Live Operation Logs & Runtime Bot State
 * 5. Filter-aligned Live Market Search (JobScraperService + JobSearchFilterService)
 * 6. Executable Agent Actions (apply jobs, start/pause/stop automation, update filters/QA Vault)
 */
@Service
public class AiRagAssistantService {

    private static final Pattern COMMAND_PATTERN =
            Pattern.compile("\\[COMMAND:\\s*(.*?)\\]", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CODE_REQUEST_PATTERN = Pattern.compile(
            "(?i)\\b(write|create|generate|code|implement|debug|fix|solve|build)\\s+(?:a\\s+|an\\s+|the\\s+|me\\s+)?(?:python|java|javascript|typescript|c\\+\\+|c#|sql|html|css|react|node|golang|rust|program|script|function|class|algorithm|app|website|api|leetcode|dsa)\\b"
    );
    private static final Pattern JOB_CONTEXT_PATTERN = Pattern.compile(
            "(?i)\\b(job|jobs|resume|cv|apply|applied|applying|application|applications|pending|skip|skipped|skips|total|interview|interviews|offer|cover\\s+letter|outreach|email|recruiter|hr|role|roles|opening|openings|career|company|companies|linkedin|naukri|indeed|salary|ctc|query|queries|preference|preferences|vault|fresher|automation|bot|job\\s+search|job\\s+filter|search\\s+filter|filter|filters|preferred\\s+location|location|locations|skill|skills|profile|approval|approvals|suggested|status|stats|count|metrics|experience|notice|dashboard|history)\\b"
    );
    private static final Pattern IDENTITY_OR_GREETING_PATTERN = Pattern.compile(
            "(?i)(?:^\\s*(?:hi|hello|hey|hii|yo|namaste|good\\s+(?:morning|afternoon|evening)|help)[!?.\\s]*$|\\b(?:who\\s+are\\s+you|who\\s+developed\\s+you|who\\s+built\\s+you|who\\s+created\\s+you|who\\s+made\\s+you|what\\s+can\\s+you\\s+do|your\\s+capabilities|about\\s+autoapply)\\b)"
    );
    private static final Pattern QUESTION_ONLY_PATTERN = Pattern.compile(
            "(?i)^\\s*(what|how|why|when|where|who|explain|tell\\s+me|describe|summarize|list|show|give\\s+me)\\b"
    );

    private final DynamicAiClientFactory aiClientFactory;
    private final ConfigurationService configurationService;
    private final ResumeParserService resumeParserService;
    private final JobApplicationRepository jobApplicationRepository;
    private final BotLogService botLogService;
    private final JobScraperService jobScraperService;
    private final AiChatMessageDocumentRepository chatRepository;
    private final ObjectMapper objectMapper;
    private final BotOrchestratorService botOrchestratorService;
    private final BotStateHolder botStateHolder;
    private final LocationHierarchyService locationHierarchyService;
    private final JobSearchFilterService jobSearchFilterService;

    public AiRagAssistantService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            ResumeParserService resumeParserService,
            JobApplicationRepository jobApplicationRepository,
            BotLogService botLogService,
            JobScraperService jobScraperService,
            AiChatMessageDocumentRepository chatRepository,
            ObjectMapper objectMapper) {
        this(aiClientFactory, configurationService, resumeParserService, jobApplicationRepository,
                botLogService, jobScraperService, chatRepository, objectMapper,
                null, null, new LocationHierarchyService(), new JobSearchFilterService());
    }

    @Autowired
    public AiRagAssistantService(
            DynamicAiClientFactory aiClientFactory,
            ConfigurationService configurationService,
            ResumeParserService resumeParserService,
            JobApplicationRepository jobApplicationRepository,
            BotLogService botLogService,
            JobScraperService jobScraperService,
            AiChatMessageDocumentRepository chatRepository,
            ObjectMapper objectMapper,
            BotOrchestratorService botOrchestratorService,
            BotStateHolder botStateHolder,
            LocationHierarchyService locationHierarchyService,
            JobSearchFilterService jobSearchFilterService) {
        this.aiClientFactory = aiClientFactory;
        this.configurationService = configurationService;
        this.resumeParserService = resumeParserService;
        this.jobApplicationRepository = jobApplicationRepository;
        this.botLogService = botLogService;
        this.jobScraperService = jobScraperService;
        this.chatRepository = chatRepository;
        this.objectMapper = objectMapper;
        this.botOrchestratorService = botOrchestratorService;
        this.botStateHolder = botStateHolder;
        this.locationHierarchyService = locationHierarchyService != null ? locationHierarchyService : new LocationHierarchyService();
        this.jobSearchFilterService = jobSearchFilterService != null ? jobSearchFilterService : new JobSearchFilterService();
    }

    private static final List<String> MARKET_KEYWORDS = List.of(
            "search", "find", "job", "opening", "salary", "market", "latest", "company", "recruit", "apply");

    static boolean isOffTopicNonJobRequest(String userMessage) {
        if (userMessage == null || userMessage.isBlank()) {
            return false;
        }
        String trimmed = userMessage.trim();
        if (IDENTITY_OR_GREETING_PATTERN.matcher(trimmed).find()) {
            return false;
        }
        if (CODE_REQUEST_PATTERN.matcher(trimmed).find() && !JOB_CONTEXT_PATTERN.matcher(trimmed).find()) {
            return true;
        }
        return !JOB_CONTEXT_PATTERN.matcher(trimmed).find();
    }

    public RagChatResponse chat(String sessionId, String userMessage) {
        String effectiveSession = (sessionId == null || sessionId.isBlank()) ? "default" : sessionId.trim();
        saveChatMessage(effectiveSession, "user", userMessage, List.of());

        if (isOffTopicNonJobRequest(userMessage)) {
            String refusal = "I am AutoApply AI and can only help with job search tasks — such as summarizing your resume, finding and applying for matching jobs, updating job search filters, or writing recruiter and cover emails.";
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

        List<JobApplication> allJobs = jobApplicationRepository.findAllByOrderByCreatedAtDesc();
        JobStatsSummary stats = JobStatsSummary.from(allJobs);

        String historyContext = allJobs.stream()
                .limit(12)
                .map(j -> "ID=%d | %s | %s | %s | %s | %s".formatted(
                        j.getId(), j.getCompany(), j.getTitle(), j.getPlatform(), j.getStatus(), j.getUrl()))
                .collect(Collectors.joining("\n"));

        String pendingContext = allJobs.stream()
                .filter(j -> "Approval Needed".equalsIgnoreCase(j.getStatus())
                        || "Suggested".equalsIgnoreCase(j.getStatus())
                        || "Applying".equalsIgnoreCase(j.getStatus()))
                .limit(12)
                .map(j -> "ID=%d | %s - %s (%s, %s)".formatted(
                        j.getId(), j.getTitle(), j.getCompany(), j.getPlatform(), j.getStatus()))
                .collect(Collectors.joining("\n"));

        String skippedContext = allJobs.stream()
                .filter(j -> "Skipped".equalsIgnoreCase(j.getStatus())
                        || "Rejected".equalsIgnoreCase(j.getStatus())
                        || "Manual User Disapproval".equalsIgnoreCase(j.getStatus()))
                .limit(10)
                .map(j -> "ID=%d | %s - %s (%s): %s".formatted(
                        j.getId(), j.getTitle(), j.getCompany(), j.getPlatform(),
                        j.getDetail() != null && j.getDetail().length() > 90
                                ? j.getDetail().substring(0, 90)
                                : (j.getDetail() != null ? j.getDetail() : "Skipped")))
                .collect(Collectors.joining("\n"));

        StringBuilder webContext = new StringBuilder();
        String msgLower = userMessage.toLowerCase(Locale.ROOT);
        if (MARKET_KEYWORDS.stream().anyMatch(msgLower::contains)) {
            try {
                String qTerm = settings.getQueries().isEmpty() ? "Software Engineer" : settings.getQueries().getFirst();
                String locTerm = ("Custom Cities & States".equalsIgnoreCase(settings.getLocationScope())
                        && settings.getPreferredLocations() != null && !settings.getPreferredLocations().isEmpty())
                        ? locationHierarchyService.getLocationSearchTerm(settings.getPreferredLocations().getFirst())
                        : "India";
                List<JobScraperService.ScrapedJobResult> webResults =
                        jobScraperService.fastScrapeJobs(qTerm, locTerm, 8, 0, false, settings);
                List<JobScraperService.ScrapedJobResult> filteredWeb = webResults.stream()
                        .filter(r -> jobSearchFilterService.evaluateTitleAndCard(
                                null, qTerm, r.title(), r.location(), settings).allowed())
                        .limit(5)
                        .toList();
                if (!filteredWeb.isEmpty()) {
                    webContext.append("5. Filter-Matched Live Market Openings:\n");
                    for (JobScraperService.ScrapedJobResult r : filteredWeb) {
                        webContext.append("- ").append(r.title())
                                .append(" at ").append(r.company())
                                .append(" [").append(r.location()).append("] (").append(r.platform()).append("): ")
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
        String botStatusDesc = botStateHolder != null
                ? "Running=%s, Paused=%s, Status='%s'".formatted(
                botStateHolder.isBotRunning(), botStateHolder.isBotPaused(), botStateHolder.getCurrentStatus())
                : "Running=false";

        String systemInstructions = """
                You act solely as the candidate's autonomous Job Search & Application AI Agent inside AutoApply AI.
                Strict rules:
                1. ONLY help with job search and application tasks: summarizing the resume/profile, finding/filtering jobs, triggering or controlling job applications, updating Job Search Filters or QA Vault, and writing job/recruiter emails.
                2. NEVER write programming code, scripts, algorithms, apps, or answer unrelated general topics. Politely decline unrelated requests.
                3. Do NOT repeat developer credits or URLs in normal answers unless the user explicitly asks who you are or who developed you.
                4. When the user asks to apply for a job, apply pending/selected jobs, start searching/applying, pause/resume/stop automation, or change job search filters, ALWAYS emit exact [COMMAND: {...}] tags so the backend executes them immediately — NEVER claim an action was completed unless a command is emitted!
                5. Avoid redundant **markdown** wrapping around normal words.

                Executable commands you can emit (multiple allowed):
                - Start job search & apply using active Job Search Filters:
                  [COMMAND: {"type": "start_apply"}]
                - Pause / Resume / Stop running job automation:
                  [COMMAND: {"type": "pause_apply"}]
                  [COMMAND: {"type": "resume_apply"}]
                  [COMMAND: {"type": "stop_apply"}]
                - Apply to a specific pending/queued job (by ID, company, or role — or "pending" for Approval Needed / Suggested jobs matching filters):
                  [COMMAND: {"type": "apply_job", "jobId": 123, "target": "Company or Role"}]
                - Update Job Search Filters & QA Vault:
                  [COMMAND: {"type": "append_query", "value": "Java Backend Developer"}]
                  [COMMAND: {"type": "remove_query", "value": "Old Role"}]
                  [COMMAND: {"type": "add_skip_keyword", "value": "PHP"}]
                  [COMMAND: {"type": "add_location", "value": "Noida, Delhi NCR, India"}]
                  [COMMAND: {"type": "set_experience_level", "value": "Fresher"}]
                  [COMMAND: {"type": "set_platforms", "value": ["LinkedIn", "Indeed", "Naukri"]}]
                  [COMMAND: {"type": "update_qa_vault", "key": "expected_ctc", "value": "12"}]""";

        String prompt = """
                Context:
                1. Candidate PDF Resume:
                %s

                2. Stored Profile & Active Job Search Filters:
                - Candidate (Fresher=%s, Resume Location 1st Pref='%s'): %s
                - Queries: %s
                - Excluded Keywords: %s
                - Enabled Platforms: %s
                - Experience Level: %s | Job Type: %s | Workplace: %s | Scope: %s | Locations: %s | Min Score: %d%%
                - Bot State: %s

                3. Exact Live Database Job Counts & Queues (ALWAYS cite these exact numbers when asked):
                %s

                Recent Jobs:
                %s

                Pending / Review / Outreach Jobs (%d total pending):
                %s

                Recent Skipped Jobs (%d skipped):
                %s

                4. Recent Operations Logs:
                %s

                %s
                User Request: %s
                """.formatted(
                resumeSnippet,
                isFresher,
                resumeLocation.isBlank() ? "Not detected" : resumeLocation,
                profileJson,
                settings.getQueries(),
                settings.getSkipKeywords(),
                settings.getTargetPlatforms(),
                settings.getExperienceLevel(),
                settings.getJobType(),
                settings.getLocationType(),
                settings.getLocationScope(),
                settings.getPreferredLocations(),
                settings.getMinScore(),
                botStatusDesc,
                stats.toContextString(),
                historyContext.isBlank() ? "(No applications recorded yet)" : historyContext,
                stats.totalPending(),
                pendingContext.isBlank() ? "(None)" : pendingContext,
                stats.skipped(),
                skippedContext.isBlank() ? "(None)" : skippedContext,
                logsContext,
                webContext.toString(),
                userMessage);

        String reply = aiClientFactory.callWithRetry(systemInstructions, prompt);
        List<String> executedActions = new ArrayList<>();

        Matcher matcher = COMMAND_PATTERN.matcher(reply != null ? reply : "");
        String cleanedReply = reply != null ? reply : "";
        while (matcher.find()) {
            String rawTag = matcher.group(0);
            String jsonBody = matcher.group(1).trim();
            try {
                Map<String, Object> cmd = objectMapper.readValue(jsonBody, new TypeReference<>() {});
                String type = cmd != null && cmd.containsKey("type") ? String.valueOf(cmd.get("type")).trim().toLowerCase(Locale.ROOT) : "";
                if (isActionCommandAllowedForMessage(type, userMessage)) {
                    String actionResult = executeAgentCommand(cmd, settings, allJobs);
                    if (actionResult != null && !actionResult.isBlank()) {
                        executedActions.add(actionResult);
                        botLogService.info("RAG", "Executed AI Agent command: " + actionResult);
                    }
                }
            } catch (Exception ignored) {
            }
            cleanedReply = cleanedReply.replace(rawTag, "").trim();
        }

        if (executedActions.isEmpty()) {
            String fallbackResult = tryDeterministicActionFallback(userMessage, settings, allJobs);
            if (fallbackResult != null && !fallbackResult.isBlank()) {
                executedActions.add(fallbackResult);
                botLogService.info("RAG", "Executed AI Agent task action: " + fallbackResult);
            }
        }

        cleanedReply = cleanedReply
                .replaceAll("(?m)^```(?:json)?\\s*$", "")
                .replaceAll("\\*\\*\\s*\\*\\*", "")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();

        if (!executedActions.isEmpty()) {
            String summaryLine = String.join(" | ", executedActions);
            if (cleanedReply.isBlank() || cleanedReply.startsWith("AI Service unavailable")) {
                cleanedReply = summaryLine;
            }
        } else if (cleanedReply.isBlank() || cleanedReply.startsWith("AI Service unavailable")) {
            cleanedReply = stats.toReadableSummary();
        }

        saveChatMessage(effectiveSession, "assistant", cleanedReply, executedActions);
        return new RagChatResponse(cleanedReply, executedActions);
    }

    static boolean isActionCommandAllowedForMessage(String type, String userMessage) {
        if (type == null || type.isBlank() || userMessage == null) {
            return false;
        }
        String lower = userMessage.toLowerCase(Locale.ROOT).trim();
        boolean readOnlyMetricsAsk = (lower.contains("how many") || lower.contains("count") || lower.contains("total")
                || lower.contains("pending") || lower.contains("skip"))
                && QUESTION_ONLY_PATTERN.matcher(userMessage).find()
                && !lower.contains("start ") && !lower.contains("apply to") && !lower.contains("apply for");
        if (readOnlyMetricsAsk) {
            return false;
        }
        return switch (type) {
            case "start_apply", "start_search" ->
                    lower.contains("start") || lower.contains("run") || lower.contains("begin")
                            || lower.contains("launch") || lower.contains("search and apply") || lower.contains("apply for");
            case "pause_apply" -> lower.contains("pause") || lower.contains("hold");
            case "resume_apply" -> lower.contains("resume") || lower.contains("continue");
            case "stop_apply" -> lower.contains("stop") || lower.contains("halt") || lower.contains("cancel");
            case "apply_job", "apply_pending" ->
                    (lower.contains("apply") || lower.contains("retry") || lower.contains("submit") || lower.contains("approve"))
                            && !lower.startsWith("why ") && !lower.startsWith("how many ");
            default -> lower.contains("add") || lower.contains("remove") || lower.contains("set")
                    || lower.contains("update") || lower.contains("change") || lower.contains("exclude")
                    || lower.contains("look for") || lower.contains("search ") || lower.contains("my expected")
                    || lower.contains("prefer");
        };
    }

    record JobStatsSummary(
            long total,
            long applied,
            long applying,
            long approvalNeeded,
            long suggested,
            long totalPending,
            long skipped,
            long interviewing,
            long indeed,
            long naukri,
            long linkedin,
            long webSearch) {

        static JobStatsSummary from(List<JobApplication> jobs) {
            long total = jobs.size();
            long applied = 0;
            long applying = 0;
            long approvalNeeded = 0;
            long suggested = 0;
            long skipped = 0;
            long interviewing = 0;
            long indeed = 0;
            long naukri = 0;
            long linkedin = 0;
            long webSearch = 0;

            for (JobApplication j : jobs) {
                String st = j.getStatus() != null ? j.getStatus() : "";
                if ("Applied".equalsIgnoreCase(st) || "Manual Approval Apply".equalsIgnoreCase(st)) applied++;
                else if ("Applying".equalsIgnoreCase(st)) applying++;
                else if ("Approval Needed".equalsIgnoreCase(st)) approvalNeeded++;
                else if ("Suggested".equalsIgnoreCase(st)) suggested++;
                else if ("Skipped".equalsIgnoreCase(st) || "Rejected".equalsIgnoreCase(st)
                        || "Manual User Disapproval".equalsIgnoreCase(st)) skipped++;
                else if ("Interviewing".equalsIgnoreCase(st)) interviewing++;

                String pl = j.getPlatform() != null ? j.getPlatform() : "";
                if ("Indeed".equalsIgnoreCase(pl)) indeed++;
                else if ("Naukri".equalsIgnoreCase(pl)) naukri++;
                else if ("LinkedIn".equalsIgnoreCase(pl)) linkedin++;
                else webSearch++;
            }
            return new JobStatsSummary(
                    total, applied, applying, approvalNeeded, suggested,
                    approvalNeeded + suggested + applying, skipped, interviewing,
                    indeed, naukri, linkedin, webSearch);
        }

        String toContextString() {
            return ("Total Jobs: %d | Applied: %d | Pending Total: %d (Approval Needed: %d, Suggested/Outreach: %d, In Progress/Applying: %d) "
                    + "| Skipped/Rejected: %d | Interviewing: %d | Platforms -> Indeed: %d, Naukri: %d, LinkedIn: %d, Web Search: %d")
                    .formatted(total, applied, totalPending, approvalNeeded, suggested, applying,
                            skipped, interviewing, indeed, naukri, linkedin, webSearch);
        }

        String toReadableSummary() {
            return ("Current Job Summary:\n"
                    + "- Total Jobs Tracked: %d\n"
                    + "- Applied: %d\n"
                    + "- Pending Total: %d (Approval Needed: %d, Suggested/Outreach: %d, Applying: %d)\n"
                    + "- Skipped / Rejected: %d\n"
                    + "- Interviewing: %d\n"
                    + "- Platforms: LinkedIn (%d), Naukri (%d), Indeed (%d), Web Search (%d)")
                    .formatted(total, applied, totalPending, approvalNeeded, suggested, applying,
                            skipped, interviewing, linkedin, naukri, indeed, webSearch);
        }
    }

    private String executeAgentCommand(Map<String, Object> cmd, SearchSettings settings, List<JobApplication> allJobs) {
        if (cmd == null || !cmd.containsKey("type")) {
            return null;
        }
        String type = String.valueOf(cmd.get("type")).trim().toLowerCase(Locale.ROOT);
        switch (type) {
            case "start_apply", "start_search" -> {
                return triggerBotStart(settings);
            }
            case "pause_apply" -> {
                if (botOrchestratorService != null && botStateHolder != null && botStateHolder.isBotRunning() && !botStateHolder.isBotPaused()) {
                    botOrchestratorService.togglePause();
                    return "Paused job search & auto-apply.";
                }
                return "Automation is not actively running to pause.";
            }
            case "resume_apply" -> {
                if (botOrchestratorService != null && botStateHolder != null && botStateHolder.isBotRunning() && botStateHolder.isBotPaused()) {
                    botOrchestratorService.togglePause();
                    return "Resumed job search & auto-apply.";
                }
                return "Automation is not currently paused.";
            }
            case "stop_apply" -> {
                if (botOrchestratorService != null && botStateHolder != null && botStateHolder.isBotRunning()) {
                    botOrchestratorService.stopBot();
                    return "Stopped job search automation.";
                }
                return "Job search automation is already idle.";
            }
            case "apply_job", "apply_pending" -> {
                return executeApplyJobCommand(cmd, settings, allJobs);
            }
            default -> {
                return configurationService.executeChatCommand(cmd);
            }
        }
    }

    private String triggerBotStart(SearchSettings settings) {
        if (botOrchestratorService == null || botStateHolder == null) {
            return null;
        }
        if (botStateHolder.isBotRunning()) {
            return "Job search automation is already active (" + botStateHolder.getCurrentStatus() + ").";
        }
        boolean started = botOrchestratorService.startBot();
        if (!started) {
            return "Previous automation session is still finishing — please retry in a few seconds.";
        }
        List<String> platforms = settings.getTargetPlatforms() != null && !settings.getTargetPlatforms().isEmpty()
                ? settings.getTargetPlatforms()
                : List.of("Configured portals");
        return "Started AutoApply AI job search & apply across: " + String.join(", ", platforms)
                + " for queries " + settings.getQueries();
    }

    private String executeApplyJobCommand(Map<String, Object> cmd, SearchSettings settings, List<JobApplication> allJobs) {
        if (botOrchestratorService == null) {
            return null;
        }
        Long requestedId = null;
        if (cmd.get("jobId") != null) {
            try {
                requestedId = Long.parseLong(String.valueOf(cmd.get("jobId")).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        String target = cmd.get("target") != null ? String.valueOf(cmd.get("target")).trim() : "";
        List<JobApplication> candidates = findMatchingEligibleJobs(requestedId, target, settings, allJobs);
        if (candidates.isEmpty()) {
            // No stored pending job matched — kick off active search/apply with current filters instead
            return triggerBotStart(settings);
        }
        List<Long> queued = botOrchestratorService.applySelectedJobsAsync(candidates);
        if (queued.isEmpty()) {
            return "All matching jobs are already Applied.";
        }
        String names = candidates.stream()
                .limit(3)
                .map(j -> j.getTitle() + " @ " + j.getCompany())
                .collect(Collectors.joining(", "));
        return "Queued " + queued.size() + " selected job(s) [" + names
                + (candidates.size() > 3 ? ", ..." : "")
                + "] via multi-strategy auto-apply (escalates to Approvals if blocked).";
    }

    private List<JobApplication> findMatchingEligibleJobs(
            Long requestedId, String target, SearchSettings settings, List<JobApplication> allJobs) {
        if (requestedId != null) {
            return allJobs.stream()
                    .filter(j -> requestedId.equals(j.getId()) && !"Applied".equalsIgnoreCase(j.getStatus()))
                    .toList();
        }
        String tLower = target != null ? target.toLowerCase(Locale.ROOT).trim() : "";
        boolean applyAllPending = tLower.isBlank()
                || tLower.equals("pending")
                || tLower.equals("selected")
                || tLower.equals("approved")
                || tLower.equals("all");

        List<JobApplication> nonApplied = allJobs.stream()
                .filter(j -> !"Applied".equalsIgnoreCase(j.getStatus())
                        && !"Manual User Disapproval".equalsIgnoreCase(j.getStatus()))
                .filter(j -> jobSearchFilterService.evaluateTitleAndCard(
                        j.getPlatform(), null, j.getTitle(), "", settings).allowed())
                .toList();

        if (!applyAllPending) {
            List<JobApplication> matched = nonApplied.stream()
                    .filter(j -> (j.getCompany() != null && j.getCompany().toLowerCase(Locale.ROOT).contains(tLower))
                            || (j.getTitle() != null && j.getTitle().toLowerCase(Locale.ROOT).contains(tLower)))
                    .toList();
            if (!matched.isEmpty()) {
                return matched;
            }
        }
        return nonApplied.stream()
                .filter(j -> "Approval Needed".equalsIgnoreCase(j.getStatus())
                        || "Suggested".equalsIgnoreCase(j.getStatus()))
                .limit(5)
                .toList();
    }

    private String tryDeterministicActionFallback(
            String userMessage, SearchSettings settings, List<JobApplication> allJobs) {
        if (userMessage == null || userMessage.isBlank() || botOrchestratorService == null) {
            return null;
        }
        String trimmed = userMessage.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (QUESTION_ONLY_PATTERN.matcher(trimmed).find()
                && !lower.contains("apply") && !lower.contains("start") && !lower.contains("stop")) {
            return null;
        }

        if (lower.matches(".*\\bstop\\s+(?:the\\s+)?(?:bot|search|applying|automation)\\b.*")) {
            return botStateHolder != null && botStateHolder.isBotRunning()
                    ? (executeStopSafe())
                    : null;
        }
        if (lower.matches(".*\\bpause\\s+(?:the\\s+)?(?:bot|search|applying|automation)\\b.*")) {
            return executePauseSafe();
        }
        if (lower.matches(".*\\bresume\\s+(?:the\\s+)?(?:bot|search|applying|automation)\\b.*")) {
            return executeResumeSafe();
        }

        if (lower.matches(".*\\b(apply|apply\\s+to|retry)\\b.*\\b(pending|approved|approval|selected|queued|these|all)\\b.*")) {
            List<JobApplication> pending = findMatchingEligibleJobs(null, "pending", settings, allJobs);
            if (!pending.isEmpty()) {
                List<Long> queued = botOrchestratorService.applySelectedJobsAsync(pending);
                if (!queued.isEmpty()) {
                    return "Queued " + queued.size() + " pending job(s) for multi-strategy apply.";
                }
            }
        }

        // Check if user named an existing company or role in the apply queue/history
        if (lower.contains("apply")) {
            for (JobApplication job : allJobs) {
                if ("Applied".equalsIgnoreCase(job.getStatus())) {
                    continue;
                }
                String company = job.getCompany() != null ? job.getCompany().trim().toLowerCase(Locale.ROOT) : "";
                if (company.length() >= 3 && !company.equals("unknown company") && lower.contains(company)) {
                    List<JobApplication> targetList = List.of(job);
                    List<Long> queued = botOrchestratorService.applySelectedJobsAsync(targetList);
                    if (!queued.isEmpty()) {
                        return "Queued '" + job.getTitle() + " at " + job.getCompany() + "' for multi-strategy apply.";
                    }
                }
            }
        }

        if (lower.matches(".*\\b(start|run|begin|launch)\\s+(?:the\\s+)?(?:job\\s+)?(?:search|applying|apply|automation|bot)\\b.*")
                || lower.matches(".*\\bsearch\\s+and\\s+apply\\b.*")
                || lower.matches(".*\\bapply\\s+(?:for\\s+)?(?:matching\\s+)?jobs\\b.*")) {
            return triggerBotStart(settings);
        }

        return null;
    }

    private String executeStopSafe() {
        botOrchestratorService.stopBot();
        return "Stopped job search automation.";
    }

    private String executePauseSafe() {
        if (botStateHolder != null && botStateHolder.isBotRunning() && !botStateHolder.isBotPaused()) {
            botOrchestratorService.togglePause();
            return "Paused job search & auto-apply.";
        }
        return null;
    }

    private String executeResumeSafe() {
        if (botStateHolder != null && botStateHolder.isBotRunning() && botStateHolder.isBotPaused()) {
            botOrchestratorService.togglePause();
            return "Resumed job search & auto-apply.";
        }
        return null;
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
