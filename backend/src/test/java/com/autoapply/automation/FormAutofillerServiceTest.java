package com.autoapply.automation;

import com.autoapply.ai.AiFormAnswerService;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobApplicationService;
import com.autoapply.service.ResumeParserService;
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

    @Test
    void matchesLinkedInSduiFieldsAccurately() {
        CandidateProfile profile = new CandidateProfile();
        profile.setFullName("Rajnish Chauhan");
        profile.setCountryCode("+91");
        profile.setPhone("9876543210");
        CandidateQaVault qa = profile.getQaVault();
        qa.setCurrentCtc("4.5");
        qa.setNoticePeriod("Immediate");

        assertEquals(Optional.of("Rajnish"), formAutofillerService.matchVault("First name*", profile));
        assertEquals(Optional.of("Chauhan"), formAutofillerService.matchVault("Last name*", profile));
        assertEquals(Optional.of("+91"), formAutofillerService.matchVault("Phone country code*", profile));
        assertEquals(Optional.of("4.5"), formAutofillerService.matchVault("What is your current/last CTC ?", profile));
        assertEquals(Optional.of("0"), formAutofillerService.matchVault(
                "Are you an immediate joiner ? If not, please specify your official notice period and remaining days, if serving.",
                profile));

        qa.setNoticePeriod("15 Days");
        assertEquals(Optional.of("15 Days"), formAutofillerService.matchVault("Notice Period", profile));
        assertEquals(Optional.of("15"), formAutofillerService.matchVault("Notice period in days*", profile));
    }

    @Test
    void autofillsAndSubmitsLinkedInNativeDialogWithoutFormTag() {
        CandidateProfile profile = new CandidateProfile();
        profile.setEmail("rajnish@example.com");
        profile.setCountryCode("+91");
        profile.setPhone("9876543210");
        profile.getQaVault().setNoticePeriod("Immediate");
        when(configurationService.getOrCreateProfile()).thenReturn(profile);

        Page page = mock(Page.class);
        when(page.isClosed()).thenReturn(false);
        when(page.url()).thenReturn("https://www.linkedin.com/jobs/view/4462509397/apply/");
        when(page.innerText("body")).thenReturn("Apply to Deloitte");

        Locator zeroLoc = mock(Locator.class);
        lenient().when(zeroLoc.count()).thenReturn(0);
        lenient().when(zeroLoc.all()).thenReturn(java.util.List.of());

        Locator nativeDialog = mock(Locator.class);
        Locator submitBtn = mock(Locator.class);
        Locator submitBtnFirst = mock(Locator.class);
        Locator noticeInput = mock(Locator.class);
        Locator textInputs = mock(Locator.class);

        lenient().when(page.locator(anyString())).thenReturn(zeroLoc);
        when(page.locator(argThat((String s) -> s != null && s.contains("dialog:visible")))).thenReturn(nativeDialog);
        lenient().when(nativeDialog.count()).thenReturn(1);
        lenient().when(nativeDialog.all()).thenReturn(java.util.List.of(nativeDialog));
        lenient().when(nativeDialog.locator(anyString())).thenReturn(zeroLoc);

        when(nativeDialog.locator(argThat((String s) -> s != null && s.startsWith("button[aria-label='Submit application']"))))
                .thenReturn(submitBtn);
        when(submitBtn.count()).thenReturn(1, 1, 0, 0);
        when(submitBtn.first()).thenReturn(submitBtnFirst);

        when(nativeDialog.locator(argThat((String s) -> s != null && s.startsWith("input[type='text']:visible"))))
                .thenReturn(textInputs);
        when(textInputs.all()).thenReturn(java.util.List.of(noticeInput));
        lenient().when(noticeInput.getAttribute("aria-label")).thenReturn(
                "Are you an immediate joiner ? If not, please specify your official notice period and remaining days, if serving.");
        lenient().when(noticeInput.inputValue()).thenReturn("");
        lenient().when(noticeInput.evaluate(anyString())).thenReturn(Boolean.FALSE);

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                page, "Full Stack Developer", "Deloitte", "https://www.linkedin.com/jobs/view/4462509397", "LinkedIn");

        assertTrue(outcome.submitted(), () -> "Expected submitted=true but got: " + outcome);
        assertFalse(outcome.humanInterventionRequired(), () -> "Unexpected human intervention: " + outcome);
        verify(noticeInput).fill("0");
        verify(submitBtnFirst).click();
    }

    @Test
    void handlesFresherExperienceZeroAndResumeFirstLocationCleanly() {
        ResumeParserService resumeParser = mock(ResumeParserService.class);
        when(resumeParser.extractCandidateCityFromResume()).thenReturn("Noida");

        FormAutofillerService serviceWithResume = new FormAutofillerService(
                configurationService, aiFormAnswerService, jobApplicationService, botLogService, resumeParser);

        CandidateProfile fresher = new CandidateProfile();
        fresher.getQaVault().setExperienceYears("0");
        fresher.getQaVault().setExpectedCtc("4.5");

        assertEquals(Optional.of("0"), serviceWithResume.matchVault("Years of experience", fresher));
        assertEquals(Optional.of("Yes"), serviceWithResume.matchVault("Are you a fresher?", fresher));
        assertEquals(Optional.of("Noida"), serviceWithResume.matchVault("Current City*", fresher));
        assertEquals(Optional.of("Noida"), serviceWithResume.matchVault("Preferred Work Location*", fresher));

        assertTrue(FormAutofillerService.matchesOption("Fresher (0-1 years)", "0"));
        assertTrue(FormAutofillerService.matchesOption("0", "0"));
        assertFalse(FormAutofillerService.matchesOption("10+ years", "0"));
        assertFalse(FormAutofillerService.matchesOption("20+ years", "0"));
        assertTrue(FormAutofillerService.matchesOption("Immediate Joiner", "Immediate"));
        assertEquals(Optional.of("0"), serviceWithResume.matchVault("Current fixed salary", fresher));
        assertEquals(Optional.of("4.5"), serviceWithResume.matchVault("Expected gross fixed", fresher));
    }

    @Test
    void selectsLinkedInSduiDivRoleRadioWhenLegendElementIsAbsent() {
        CandidateProfile profile = new CandidateProfile();
        profile.getQaVault().setNoticePeriod("Immediate");
        when(configurationService.getOrCreateProfile()).thenReturn(profile);

        Page page = mock(Page.class);
        lenient().when(page.isClosed()).thenReturn(false);
        lenient().when(page.url()).thenReturn("https://www.linkedin.com/jobs/view/4482852792/apply/");
        lenient().when(page.innerText("body")).thenReturn("Apply to Beghou");

        Locator zeroLoc = mock(Locator.class);
        lenient().when(zeroLoc.count()).thenReturn(0);
        lenient().when(zeroLoc.all()).thenReturn(java.util.List.of());
        lenient().when(page.locator(anyString())).thenReturn(zeroLoc);

        Locator nativeDialog = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.contains("dialog:visible")))).thenReturn(nativeDialog);
        lenient().when(nativeDialog.count()).thenReturn(1);
        lenient().when(nativeDialog.all()).thenReturn(java.util.List.of(nativeDialog));
        lenient().when(nativeDialog.locator(anyString())).thenReturn(zeroLoc);

        Locator submitBtn = mock(Locator.class);
        Locator submitFirst = mock(Locator.class);
        when(nativeDialog.locator(argThat((String s) -> s != null && s.startsWith("button[aria-label='Submit application']"))))
                .thenReturn(submitBtn);
        when(submitBtn.count()).thenReturn(1, 1, 0, 0);
        when(submitBtn.first()).thenReturn(submitFirst);

        // LinkedIn 2026 SDUI fieldset: NO <legend>, options are <div role="radio" aria-label="Notice Period">
        Locator radioGroup = mock(Locator.class);
        Locator groups = mock(Locator.class);
        when(nativeDialog.locator(argThat((String s) -> s != null && s.startsWith("fieldset:visible")))).thenReturn(groups);
        when(groups.all()).thenReturn(java.util.List.of(radioGroup));
        lenient().when(radioGroup.locator(anyString())).thenReturn(zeroLoc);

        Locator roleRadios = mock(Locator.class);
        Locator optLess30 = mock(Locator.class);
        Locator optImmediate = mock(Locator.class);
        when(radioGroup.locator("[role='radio'], [role='checkbox']")).thenReturn(roleRadios);
        when(roleRadios.count()).thenReturn(2);
        when(roleRadios.all()).thenReturn(java.util.List.of(optLess30, optImmediate));

        lenient().when(optLess30.getAttribute("role")).thenReturn("radio");
        lenient().when(optLess30.getAttribute("aria-label")).thenReturn("Notice Period");
        lenient().when(optLess30.innerText()).thenReturn("Less than 30 days");

        lenient().when(optImmediate.getAttribute("role")).thenReturn("radio");
        lenient().when(optImmediate.getAttribute("aria-label")).thenReturn("Notice Period");
        lenient().when(optImmediate.innerText()).thenReturn("Immediate Joiner");

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                page, "Full Stack Developer", "Beghou", "https://www.linkedin.com/jobs/view/4482852792", "LinkedIn");

        assertTrue(outcome.submitted(), () -> "Expected submitted=true but got: " + outcome);
        verify(optImmediate, atLeastOnce()).click(any());
        verify(optLess30, never()).click(any());
        verify(submitFirst).click();
    }

    @Test
    void doesNotHijackTopicExperienceQuestionsWithZeroExperienceYears() {
        CandidateProfile profile = new CandidateProfile();
        profile.getQaVault().setExperienceYears("0");

        assertEquals(Optional.empty(),
                formAutofillerService.matchVault("Do you have experience in the area of AI Agents / Bots / Gen AI?", profile));
        assertEquals(Optional.of("0"),
                formAutofillerService.matchVault("How many years of work experience do you have?", profile));
    }

    @Test
    void retriesTransientLinkedInSubmitErrorToastAndSucceeds() {
        CandidateProfile profile = new CandidateProfile();
        when(configurationService.getOrCreateProfile()).thenReturn(profile);

        Page page = mock(Page.class);
        lenient().when(page.isClosed()).thenReturn(false);
        lenient().when(page.url()).thenReturn("https://www.linkedin.com/jobs/view/4500000001/apply/");
        when(page.innerText("body")).thenReturn(
                "Review your application",
                "We couldn't submit your application. Please try again.");

        Locator zeroLoc = mock(Locator.class);
        lenient().when(zeroLoc.count()).thenReturn(0);
        lenient().when(zeroLoc.all()).thenReturn(java.util.List.of());
        lenient().when(page.locator(anyString())).thenReturn(zeroLoc);

        Locator submitBtn = mock(Locator.class);
        Locator submitFirst = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.startsWith("button[aria-label='Submit application']"))))
                .thenReturn(submitBtn);
        when(submitBtn.count()).thenReturn(1, 1, 1, 0);
        when(submitBtn.first()).thenReturn(submitFirst);

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                page, "Backend Engineer", "Blue Machines AI", "https://www.linkedin.com/jobs/view/4500000001", "LinkedIn");

        assertTrue(outcome.submitted(), () -> "Expected retry after transient toast to succeed, got: " + outcome);
        verify(submitFirst, times(2)).click();
    }

    @Test
    void extractsProfileLinksAndCoercesNoticeOptionsFromResumeWhenProfileBlanksThem() {
        ResumeParserService resumeParserService = mock(ResumeParserService.class);
        when(resumeParserService.extractLinkedinFromResume()).thenReturn("https://www.linkedin.com/in/rajnishchauhandeveloper");
        when(resumeParserService.extractGithubFromResume()).thenReturn("https://github.com/Rajnish-chauhan");
        when(resumeParserService.extractPortfolioFromResume()).thenReturn("https://rajnishsystems.in");

        FormAutofillerService serviceWithResume = new FormAutofillerService(
                configurationService, aiFormAnswerService, jobApplicationService, botLogService, resumeParserService);

        CandidateProfile blankLinksProfile = new CandidateProfile();
        blankLinksProfile.setLinkedinUrl("");
        blankLinksProfile.setGithubUrl("");
        blankLinksProfile.setPortfolioUrl("");

        assertEquals(Optional.of("https://www.linkedin.com/in/rajnishchauhandeveloper"),
                serviceWithResume.matchVault("LinkedIn profile URL*", blankLinksProfile));
        assertEquals(Optional.of("https://github.com/Rajnish-chauhan"),
                serviceWithResume.matchVault("GitHub link", blankLinksProfile));
        assertEquals(Optional.of("https://rajnishsystems.in"),
                serviceWithResume.matchVault("Personal website / portfolio", blankLinksProfile));

        assertTrue(FormAutofillerService.matchesOption("Less than 30 days", "Immediate"));
        assertTrue(FormAutofillerService.matchesOption("Yes, I can relocate", "Yes"));
        assertFalse(FormAutofillerService.matchesOption("Noida", "No"));
    }

    @Test
    void resolvesFresherSkillExperienceYearsToOneOrZeroWithoutHallucination() {
        ResumeParserService resumeParserService = mock(ResumeParserService.class);
        when(resumeParserService.getResumeSummarySnippet(5200)).thenReturn(
                "Java Backend Developer using Java 21, Spring Boot, PostgreSQL, Spring AI, AWS EC2, Docker, React.");

        FormAutofillerService serviceWithResume = new FormAutofillerService(
                configurationService, aiFormAnswerService, jobApplicationService, botLogService, resumeParserService);

        CandidateProfile fresher = new CandidateProfile();
        fresher.setSkills(java.util.List.of("Java", "Spring Boot", "PostgreSQL", "AWS"));
        fresher.getQaVault().setExperienceYears("0");

        assertEquals(Optional.of("1"),
                serviceWithResume.resolveFresherTopicExperienceYears("How many years of AWS experience do you have? *", fresher));
        assertEquals(Optional.of("1"),
                serviceWithResume.resolveFresherTopicExperienceYears("How many years of SQL experience do you have? *", fresher));
        assertEquals(Optional.of("0"),
                serviceWithResume.resolveFresherTopicExperienceYears("How many years of Ruby on Rails experience do you have? *", fresher));
        assertEquals(Optional.of("0"),
                serviceWithResume.resolveFresherTopicExperienceYears("How many years of Managing Engineering team experience do you have? *", fresher));
    }

    @Test
    void skipsOptionalFieldsWhenStepMarksRequiredAndOverwritesStaleSixYearFresherPrefill() {
        ResumeParserService resumeParserService = mock(ResumeParserService.class);
        when(resumeParserService.getResumeSummarySnippet(anyInt())).thenReturn("Java Spring Boot AWS SQL Developer");
        FormAutofillerService serviceWithResume = new FormAutofillerService(
                configurationService, aiFormAnswerService, jobApplicationService, botLogService, resumeParserService);

        CandidateProfile fresher = new CandidateProfile();
        fresher.setSkills(java.util.List.of("Java", "Spring Boot", "SQL", "AWS"));
        fresher.getQaVault().setExperienceYears("0");
        when(configurationService.getOrCreateProfile()).thenReturn(fresher);

        Page page = mock(Page.class);
        lenient().when(page.isClosed()).thenReturn(false);
        lenient().when(page.url()).thenReturn("https://smartapply.indeed.com/beta/indeedapply/form/questions");
        lenient().when(page.innerText("body")).thenReturn("Fields marked with (*) are required.");

        Locator zeroLoc = mock(Locator.class);
        lenient().when(zeroLoc.count()).thenReturn(0);
        lenient().when(zeroLoc.all()).thenReturn(java.util.List.of());
        lenient().when(page.locator(anyString())).thenReturn(zeroLoc);

        Locator reqMarkers = mock(Locator.class);
        when(reqMarkers.count()).thenReturn(1);
        when(page.locator(contains("[required], [aria-required='true']"))).thenReturn(reqMarkers);

        Locator awsInput = mock(Locator.class);
        Locator sqlInput = mock(Locator.class);
        Locator optionalCompInput = mock(Locator.class);
        Locator textInputs = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.startsWith("input[type='text']:visible")))).thenReturn(textInputs);
        when(textInputs.all()).thenReturn(java.util.List.of(awsInput, sqlInput, optionalCompInput));

        lenient().when(awsInput.getAttribute("aria-label")).thenReturn("How many years of AWS experience do you have? *");
        lenient().when(awsInput.inputValue()).thenReturn("6");
        lenient().when(awsInput.evaluate(anyString())).thenReturn(Boolean.FALSE);

        lenient().when(sqlInput.getAttribute("aria-label")).thenReturn("How many years of SQL experience do you have? *");
        lenient().when(sqlInput.inputValue()).thenReturn("");
        lenient().when(sqlInput.evaluate(anyString())).thenReturn(Boolean.FALSE);

        lenient().when(optionalCompInput.getAttribute("aria-label")).thenReturn("Are you comfortable with the given compensation range? (Y/N)");
        lenient().when(optionalCompInput.inputValue()).thenReturn("");
        lenient().when(optionalCompInput.evaluate(anyString())).thenReturn(Boolean.FALSE);

        Locator submitBtn = mock(Locator.class);
        Locator submitFirst = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.startsWith("button[aria-label='Submit application']"))))
                .thenReturn(submitBtn);
        when(submitBtn.count()).thenReturn(1, 0);
        when(submitBtn.first()).thenReturn(submitFirst);

        FormAutofillerService.AutofillOutcome outcome = serviceWithResume.autoFillFormWithOutcome(
                page, "Software Engineer", "Acme", "https://in.indeed.com/viewjob?jk=123", "Indeed");

        assertTrue(outcome.submitted(), () -> "Expected submit after filling mandatory questions cleanly: " + outcome);
        verify(awsInput).fill("1");
        verify(sqlInput).fill("1");
        verify(optionalCompInput, never()).fill(anyString());
    }

    @Test
    void handlesNaukriChatbotDrawerAndClicksSaveUntilConfirmed() {
        CandidateProfile profile = new CandidateProfile();
        profile.getQaVault().setExpectedCtc("6");
        when(configurationService.getOrCreateProfile()).thenReturn(profile);

        Page page = mock(Page.class);
        lenient().when(page.isClosed()).thenReturn(false);
        lenient().when(page.url()).thenReturn("https://www.naukri.com/job-listings-swe-123");
        when(page.innerText("body")).thenReturn("Apply now", "You have successfully applied to this job");

        Locator zeroLoc = mock(Locator.class);
        lenient().when(zeroLoc.count()).thenReturn(0);
        lenient().when(zeroLoc.all()).thenReturn(java.util.List.of());
        lenient().when(page.locator(anyString())).thenReturn(zeroLoc);

        Locator drawer = mock(Locator.class);
        Locator bot = mock(Locator.class);
        lenient().when(bot.locator(anyString())).thenReturn(zeroLoc);
        when(page.locator(contains("div.chatbot_Drawer:visible"))).thenReturn(drawer);
        when(drawer.count()).thenReturn(1, 1, 0);
        when(drawer.first()).thenReturn(bot);
        lenient().when(bot.innerText()).thenReturn("What is your expected CTC?");
        lenient().when(bot.innerText(any())).thenReturn("What is your expected CTC?");

        Locator botMsg = mock(Locator.class);
        Locator lastMsg = mock(Locator.class);
        when(bot.locator(contains(".botMsg:visible"))).thenReturn(botMsg);
        when(botMsg.count()).thenReturn(1);
        when(botMsg.last()).thenReturn(lastMsg);
        lenient().when(lastMsg.innerText()).thenReturn("What is your expected CTC?");
        lenient().when(lastMsg.innerText(any())).thenReturn("What is your expected CTC?");

        Locator input = mock(Locator.class);
        Locator inputFirst = mock(Locator.class);
        when(bot.locator(contains("input[type='text']:visible"))).thenReturn(input);
        when(input.count()).thenReturn(1);
        when(input.first()).thenReturn(inputFirst);

        Locator saveBtn = mock(Locator.class);
        Locator saveFirst = mock(Locator.class);
        when(bot.locator(contains("button.sendMsg:visible"))).thenReturn(saveBtn);
        when(saveBtn.count()).thenReturn(1);
        when(saveBtn.first()).thenReturn(saveFirst);

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                page, "Software Engineer", "Tyloones Software", "https://www.naukri.com/job-listings-swe-123", "Naukri");

        assertTrue(outcome.submitted(), "Naukri chatbot submission should succeed cleanly");
        verify(inputFirst).fill("6");
        verify(saveFirst).click(any());
    }

    @Test
    void answersNestedLinkedInSduiRelocationRadioQuestionFromQaVaultAndSubmits() {
        CandidateProfile profile = new CandidateProfile();
        profile.getQaVault().setWillingToRelocate("Yes");
        when(configurationService.getOrCreateProfile()).thenReturn(profile);

        assertEquals(Optional.of("Yes"),
                formAutofillerService.matchVault("Are you currently in Mumbai or willing to relocate to Mumbai?*", profile));
        assertEquals(Optional.of("Yes"),
                formAutofillerService.matchVault("Are you willing to commute to Bengaluru?", profile));

        Page page = mock(Page.class);
        lenient().when(page.isClosed()).thenReturn(false);
        lenient().when(page.url()).thenReturn("https://www.linkedin.com/jobs/view/4511223344/apply/");
        lenient().when(page.innerText("body")).thenReturn("Apply to Sia");

        Locator zeroLoc = mock(Locator.class);
        lenient().when(zeroLoc.count()).thenReturn(0);
        lenient().when(zeroLoc.all()).thenReturn(java.util.List.of());
        lenient().when(page.locator(anyString())).thenReturn(zeroLoc);

        Locator nativeDialog = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.contains("dialog:visible")))).thenReturn(nativeDialog);
        lenient().when(nativeDialog.count()).thenReturn(1);
        lenient().when(nativeDialog.all()).thenReturn(java.util.List.of(nativeDialog));
        lenient().when(nativeDialog.locator(anyString())).thenReturn(zeroLoc);

        Locator submitBtn = mock(Locator.class);
        Locator submitFirst = mock(Locator.class);
        when(nativeDialog.locator(argThat((String s) -> s != null && s.startsWith("button[aria-label='Submit application']"))))
                .thenReturn(submitBtn);
        when(submitBtn.count()).thenReturn(1, 1, 0, 0);
        when(submitBtn.first()).thenReturn(submitFirst);

        // LinkedIn SDUI modal where question sits in outer div above [role='radiogroup']
        Locator radioGroup = mock(Locator.class);
        Locator groups = mock(Locator.class);
        when(nativeDialog.locator(argThat((String s) -> s != null && s.startsWith("fieldset:visible")))).thenReturn(groups);
        when(groups.all()).thenReturn(java.util.List.of(radioGroup));
        lenient().when(radioGroup.locator(anyString())).thenReturn(zeroLoc);
        lenient().when(radioGroup.evaluate(anyString(), any()))
                .thenReturn("Are you currently in Mumbai or willing to relocate to Mumbai?*");

        Locator nativeRadios = mock(Locator.class);
        Locator optYes = mock(Locator.class);
        Locator optNo = mock(Locator.class);
        when(radioGroup.locator("input[type='radio'], input[type='checkbox']")).thenReturn(nativeRadios);
        lenient().when(nativeRadios.count()).thenReturn(2);
        when(nativeRadios.all()).thenReturn(java.util.List.of(optYes, optNo));

        lenient().when(optYes.evaluate(anyString())).thenReturn("Yes");
        lenient().when(optYes.innerText()).thenReturn("Yes");
        lenient().when(optNo.evaluate(anyString())).thenReturn("No");
        lenient().when(optNo.innerText()).thenReturn("No");

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                page, "Java Developer", "Sia", "https://www.linkedin.com/jobs/view/4511223344", "LinkedIn");

        assertTrue(outcome.submitted(), () -> "Expected submitted=true but got: " + outcome);
        assertFalse(outcome.humanInterventionRequired(), () -> "Unexpected human intervention: " + outcome);
        verify(optYes).check(any());
        verify(optNo, never()).check(any());
        verify(optNo, never()).click(any());
        verify(submitFirst).click();
    }

    @Test
    void fillsSalutationTitleAsMrOrMsAndSelectsMatchingComboboxOptionInsteadOfDoctor() {
        CandidateProfile maleProfile = new CandidateProfile();
        maleProfile.getQaVault().setGender("Male");
        assertEquals(Optional.of("Mr"), formAutofillerService.matchVault("Title *", maleProfile));
        assertEquals(Optional.of("Mr"), formAutofillerService.matchVault("Salutation", maleProfile));

        CandidateProfile femaleProfile = new CandidateProfile();
        femaleProfile.getQaVault().setGender("Female");
        assertEquals(Optional.of("Ms"), formAutofillerService.matchVault("Title*", femaleProfile));

        when(configurationService.getOrCreateProfile()).thenReturn(maleProfile);

        Page page = mock(Page.class);
        lenient().when(page.isClosed()).thenReturn(false);
        lenient().when(page.url()).thenReturn("https://careers.example.com/apply");
        lenient().when(page.innerText("body")).thenReturn("General Information");

        Locator zeroLoc = mock(Locator.class);
        lenient().when(zeroLoc.count()).thenReturn(0);
        lenient().when(zeroLoc.all()).thenReturn(java.util.List.of());
        lenient().when(page.locator(anyString())).thenReturn(zeroLoc);

        Locator titleInput = mock(Locator.class);
        Locator inputs = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.startsWith("input[type='text']:visible"))))
                .thenReturn(inputs);
        when(inputs.all()).thenReturn(java.util.List.of(titleInput));
        lenient().when(titleInput.getAttribute("aria-label")).thenReturn("Title *");
        lenient().when(titleInput.getAttribute("role")).thenReturn("combobox");
        lenient().when(titleInput.inputValue()).thenReturn("");
        lenient().when(titleInput.evaluate(anyString())).thenReturn(Boolean.FALSE);

        Locator suggestions = mock(Locator.class);
        Locator doctorOpt = mock(Locator.class);
        Locator mrOpt = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.startsWith("[role='listbox'] [role='option']"))))
                .thenReturn(suggestions);
        when(suggestions.count()).thenReturn(2);
        when(suggestions.all()).thenReturn(java.util.List.of(doctorOpt, mrOpt));
        lenient().when(doctorOpt.innerText()).thenReturn("Doctor");
        lenient().when(mrOpt.innerText()).thenReturn("Mr");

        Locator submitBtn = mock(Locator.class);
        Locator submitFirst = mock(Locator.class);
        when(page.locator(argThat((String s) -> s != null && s.startsWith("button[aria-label='Submit application']"))))
                .thenReturn(submitBtn);
        when(submitBtn.count()).thenReturn(1, 0);
        when(submitBtn.first()).thenReturn(submitFirst);

        FormAutofillerService.AutofillOutcome outcome = formAutofillerService.autoFillFormWithOutcome(
                page, "Software Engineer", "Acme", "https://careers.example.com/apply", "Indeed");

        assertTrue(outcome.submitted(), () -> "Expected submitted=true but got: " + outcome);
        verify(titleInput).fill("Mr");
        verify(mrOpt).click();
        verify(doctorOpt, never()).click();
    }
}
