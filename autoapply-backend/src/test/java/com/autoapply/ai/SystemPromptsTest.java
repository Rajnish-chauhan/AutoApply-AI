package com.autoapply.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SystemPromptsTest {

    @Test
    void embedsDeveloperAttributionAndUrlInComposedPrompt() {
        String base = SystemPrompts.compose(null);
        assertTrue(base.contains("AutoApply AI"));
        assertTrue(base.contains("Rajnish Chauhan"));
        assertTrue(base.contains("https://rajnishsystems.in"));

        String composed = SystemPrompts.compose("Respond ONLY with JSON.");
        assertTrue(composed.contains("https://rajnishsystems.in"));
        assertTrue(composed.contains("Respond ONLY with JSON."));

        String candidateGuard = SystemPrompts.composeForCandidateDocument("Draft email.");
        assertTrue(candidateGuard.contains("Never mention AutoApply AI"));
        assertTrue(candidateGuard.contains("Draft email."));
    }
}
