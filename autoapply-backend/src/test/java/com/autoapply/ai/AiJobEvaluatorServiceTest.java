package com.autoapply.ai;

import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class AiJobEvaluatorServiceTest {

    @Mock
    private DynamicAiClientFactory aiClientFactory;
    @Mock
    private ConfigurationService configurationService;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private BotLogService botLogService;

    @Test
    void parsesMarkdownWrappedJsonEvaluationCleanly() {
        AiJobEvaluatorService service = new AiJobEvaluatorService(
                aiClientFactory, configurationService, redisTemplate, JsonMapper.builder().build(), botLogService);

        String llmReply = """
                Here is the evaluation result:
                ```json
                {
                  "score": 88,
                  "is_match": true,
                  "reason": "Strong alignment with Java, Spring Boot, and React requirements.",
                  "should_approve": false
                }
                ```
                """;

        AiJobEvaluatorService.JobEvaluationResult result = service.parseEvaluationJson(llmReply, 70);
        assertEquals(88, result.score());
        assertTrue(result.isMatch());
        assertFalse(result.shouldApprove());
        assertTrue(result.reason().contains("Spring Boot"));
    }

    @Test
    void fallsBackToDoubtQueueOnMalformedReply() {
        AiJobEvaluatorService service = new AiJobEvaluatorService(
                aiClientFactory, configurationService, redisTemplate, JsonMapper.builder().build(), botLogService);

        AiJobEvaluatorService.JobEvaluationResult result = service.parseEvaluationJson("Not valid JSON at all", 70);
        assertEquals(50, result.score());
        assertFalse(result.isMatch());
        assertTrue(result.shouldApprove());
    }
}
