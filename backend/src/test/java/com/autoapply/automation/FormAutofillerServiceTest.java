package com.autoapply.automation;

import com.autoapply.ai.AiFormAnswerService;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobApplicationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(MockitoExtension.class)
class FormAutofillerServiceTest {

    @Mock
    private ConfigurationService configurationService;
    @Mock
    private AiFormAnswerService aiFormAnswerService;
    @Mock
    private JobApplicationService jobApplicationService;
    @Mock
    private BotLogService botLogService;

    @InjectMocks
    private FormAutofillerService formAutofillerService;

    @Test
    void matchesQaVaultFieldsDeterministically() {
        CandidateProfile profile = new CandidateProfile();
        profile.setFullName("Rajnish Chauhan");
        profile.setEmail("rajnish@example.com");
        CandidateQaVault qa = profile.getQaVault();
        qa.setExperienceYears("3.5");
        qa.setExpectedCtc("18");
        qa.setNoticePeriod("15 Days");

        assertEquals(Optional.of("Rajnish Chauhan"), formAutofillerService.matchVault("Full Name", profile));
        assertEquals(Optional.of("3.5"), formAutofillerService.matchVault("Total Years of Experience", profile));
        assertEquals(Optional.of("18"), formAutofillerService.matchVault("Expected CTC (LPA)", profile));
        assertEquals(Optional.of("15 Days"), formAutofillerService.matchVault("Notice Period", profile));
        assertEquals(Optional.empty(), formAutofillerService.matchVault("Describe your proudest system architecture decision", profile));
    }
}
