package com.autoapply.ai;

import com.autoapply.automation.BotOrchestratorService;
import com.autoapply.automation.BotStateHolder;
import com.autoapply.automation.JobScraperService;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiRagAssistantServiceTest {

    @Mock
    private DynamicAiClientFactory aiClientFactory;
    @Mock
    private ConfigurationService configurationService;
    @Mock
    private ResumeParserService resumeParserService;
    @Mock
    private JobApplicationRepository jobApplicationRepository;
    @Mock
    private BotLogService botLogService;
    @Mock
    private JobScraperService jobScraperService;
    @Mock
    private AiChatMessageDocumentRepository chatRepository;
    @Mock
    private BotOrchestratorService botOrchestratorService;

    @Test
    void enforcesJobSearchDomainWithoutBlockingValidJobQueries() {
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("Write a python script to scrape websites"));
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("Generate a Java algorithm for binary search"));
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("Build a react todo app"));
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("What is the capital of France?"));
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("Tell me a joke about cats"));

        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Search Java Spring Boot Developer jobs in India"));
        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Summarize my resume and fresher experience"));
        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Write an outreach email for Deloitte"));
        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("How many pending jobs, skipped jobs, and total jobs do I have?"));
        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Who are you and who developed you?"));
    }

    @Test
    void blocksSpuriousMutatingCommandsOnReadOnlyStatsQueries() {
        assertFalse(AiRagAssistantService.isActionCommandAllowedForMessage("pause_apply", "How many pending and skipped jobs?"));
        assertFalse(AiRagAssistantService.isActionCommandAllowedForMessage("apply_job", "How many pending jobs do I have?"));
        assertTrue(AiRagAssistantService.isActionCommandAllowedForMessage("apply_job", "Apply to Scoutit"));
        assertTrue(AiRagAssistantService.isActionCommandAllowedForMessage("start_apply", "Start job search"));
    }

    @Test
    void executesStartApplyAndSelectedJobApplyCommandsReliably() {
        BotStateHolder stateHolder = new BotStateHolder();
        AiRagAssistantService assistant = new AiRagAssistantService(
                aiClientFactory,
                configurationService,
                resumeParserService,
                jobApplicationRepository,
                botLogService,
                jobScraperService,
                chatRepository,
                JsonMapper.builder().build(),
                botOrchestratorService,
                stateHolder,
                new LocationHierarchyService(),
                new JobSearchFilterService());

        CandidateProfile profile = new CandidateProfile();
        profile.setFullName("Rajnish Chauhan");
        profile.setSkills(List.of("Java", "Spring Boot"));
        SearchSettings settings = new SearchSettings();
        settings.setQueries(List.of("Java Backend Developer"));
        settings.setTargetPlatforms(List.of("LinkedIn", "Indeed"));

        JobApplication pending = new JobApplication();
        pending.setId(42L);
        pending.setCompany("Scoutit");
        pending.setTitle("Software Engineer");
        pending.setPlatform("LinkedIn");
        pending.setStatus("Approval Needed");
        pending.setUrl("https://www.linkedin.com/jobs/view/42");

        when(configurationService.getOrCreateProfile()).thenReturn(profile);
        when(configurationService.getOrCreateSettings()).thenReturn(settings);
        when(resumeParserService.extractResumeText()).thenReturn("Java Spring Boot fresher developer in Noida");
        when(resumeParserService.extractCandidateLocationFromResume()).thenReturn("Noida, India");
        when(botLogService.getRecentLogs(null)).thenReturn(List.of());
        when(jobApplicationRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(pending));
        when(jobScraperService.fastScrapeJobs(anyString(), anyString(), anyInt(), anyInt(), anyBoolean(), any()))
                .thenReturn(List.of());

        when(aiClientFactory.callWithRetry(anyString(), anyString()))
                .thenReturn("Starting apply now [COMMAND: {\"type\": \"apply_job\", \"jobId\": 42}]");
        when(botOrchestratorService.applySelectedJobsAsync(anyList())).thenReturn(List.of(42L));

        AiRagAssistantService.RagChatResponse applyResp = assistant.chat("default", "Apply to Scoutit");
        assertEquals(1, applyResp.executedCommands().size());
        assertTrue(applyResp.executedCommands().getFirst().contains("Queued 1 selected job"));
        verify(botOrchestratorService).applySelectedJobsAsync(argThat(list -> list.size() == 1 && Long.valueOf(42L).equals(list.getFirst().getId())));

        // Even if model forgets [COMMAND], deterministic fallback starts job search when clearly asked
        when(aiClientFactory.callWithRetry(anyString(), anyString())).thenReturn("Starting job search across your platforms.");
        when(botOrchestratorService.startBot()).thenReturn(true);

        AiRagAssistantService.RagChatResponse startResp = assistant.chat("default", "Start job search and apply matching jobs");
        assertEquals(1, startResp.executedCommands().size());
        assertTrue(startResp.executedCommands().getFirst().contains("Started AutoApply AI job search"));
        verify(botOrchestratorService).startBot();
    }
}
