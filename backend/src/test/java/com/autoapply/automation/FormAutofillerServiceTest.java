package com.autoapply.automation;

import com.autoapply.ai.AiFormAnswerService;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobApplicationService;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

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

    @Test
    void skipsImmediatelyWhenHumanVerificationGateAppearsDuringAutofill() {
        when(configurationService.getOrCreateProfile()).thenReturn(new CandidateProfile());
        Page gatedPage = mock(Page.class);
        when(gatedPage.isClosed()).thenReturn(false);
        when(gatedPage.url()).thenReturn("https://www.linkedin.com/checkpoint/challenge");

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                gatedPage, "Java Developer", "Acme", "https://linkedin.com/jobs/1", "LinkedIn");

        assertFalse(outcome.submitted());
        assertTrue(outcome.humanInterventionRequired());
        verify(jobApplicationService).saveOrUpdate(
                eq("https://linkedin.com/jobs/1"),
                eq("Java Developer"),
                eq("Acme"),
                eq("LinkedIn"),
                eq("Approval Needed"),
                anyString(),
                isNull(),
                contains("HUMAN INTERVENTION"),
                eq("manual_intervention"),
                isNull());
    }

    @Test
    void doesNotReportAppliedWhenSubmitAndNextButtonsAreAbsent() {
        when(configurationService.getOrCreateProfile()).thenReturn(new CandidateProfile());
        Page emptyFormPage = mock(Page.class);
        Locator zeroLocator = mock(Locator.class);
        lenient().when(zeroLocator.count()).thenReturn(0);
        lenient().when(zeroLocator.all()).thenReturn(java.util.List.of());
        lenient().when(emptyFormPage.isClosed()).thenReturn(false);
        lenient().when(emptyFormPage.url()).thenReturn("https://in.indeed.com/viewjob?jk=123");
        lenient().when(emptyFormPage.innerText("body")).thenReturn("Java Developer job description");
        lenient().when(emptyFormPage.locator(anyString())).thenReturn(zeroLocator);

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                emptyFormPage, "Java Developer", "Acme", "https://in.indeed.com/viewjob?jk=123", "Indeed");

        assertFalse(outcome.submitted());
        assertTrue(outcome.humanInterventionRequired());
        verify(jobApplicationService).saveOrUpdate(
                anyString(), anyString(), anyString(), anyString(),
                eq("Approval Needed"), anyString(), isNull(), anyString(), eq("manual_intervention"), isNull());
    }
}
