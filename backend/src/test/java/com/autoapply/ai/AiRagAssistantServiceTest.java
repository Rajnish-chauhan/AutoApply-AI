package com.autoapply.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AiRagAssistantServiceTest {

    @Test
    void enforcesJobSearchDomainWithoutBlockingValidJobQueries() {
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("Write a python script to scrape websites"));
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("Generate a Java algorithm for binary search"));
        assertTrue(AiRagAssistantService.isOffTopicNonJobRequest("Build a react todo app"));

        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Search Java Spring Boot Developer jobs in India"));
        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Summarize my resume and fresher experience"));
        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Write an outreach email for Deloitte"));
        assertFalse(AiRagAssistantService.isOffTopicNonJobRequest("Who are you and who developed you?"));
    }
}
