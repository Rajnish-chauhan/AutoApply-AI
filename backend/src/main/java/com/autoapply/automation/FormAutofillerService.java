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
import com.microsoft.playwright.options.SelectOption;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * 3-Layer Intelligent ATS Form Autofiller:
 * Layer 1: Instant Candidate QA Vault pattern matching
 * Layer 2: Spring AI dynamic question answering
 * Layer 3: Doubt Queue flagging for human-in-the-loop completion
 */
@Service
public class FormAutofillerService {

    private record VaultRule(List<String> patterns, Function<CandidateProfile, String> extractor, String fallback) {
    }

    private static final List<VaultRule> VAULT_RULES = List.of(
            new VaultRule(List.of("first name", "given name"),
                    p -> extractFirstName(p.getFullName()), ""),
            new VaultRule(List.of("last name", "surname", "family name"),
                    p -> extractLastName(p.getFullName()), ""),
            new VaultRule(List.of("full name", "your name", "candidate name", "applicant name"),
                    CandidateProfile::getFullName, ""),
            new VaultRule(List.of("country code", "dial code", "phone code"),
                    CandidateProfile::getCountryCode, "+91"),
            new VaultRule(List.of("email", "e-mail", "mail address"),
                    CandidateProfile::getEmail, ""),
            new VaultRule(List.of("phone", "mobile", "contact number", "cell"),
                    CandidateProfile::getPhone, ""),
            new VaultRule(List.of("linkedin", "linked in"),
                    CandidateProfile::getLinkedinUrl, ""),
            new VaultRule(List.of("github"),
                    CandidateProfile::getGithubUrl, ""),
            new VaultRule(List.of("portfolio", "website", "personal site"),
                    CandidateProfile::getPortfolioUrl, ""),
            new VaultRule(List.of("are you a fresher", "fresher", "entry level"),
                    p -> isCandidateFresher(p) ? "Yes" : "No", "Yes"),
            new VaultRule(List.of("years of experience", "total experience", "work experience", "exp in years", "relevant experience", "how many years of experience", "years of work"),
                    p -> p.getQaVault().getExperienceYears(), "0"),
            new VaultRule(List.of("last working day", "serving notice"),
                    p -> isImmediateNotice(p) ? "Immediate" : "", ""),
            new VaultRule(List.of("notice period", "notice_period", "joining time"),
                    p -> p.getQaVault().getNoticePeriod(), "Immediate"),
            new VaultRule(List.of("offer in hand", "another offer", "existing offer"),
                    p -> "No", "No"),
            new VaultRule(List.of("current/last ctc", "present/last ctc", "last ctc", "current ctc", "current salary", "current fixed", "current total", "current annual", "current package", "current compensation", "present ctc", "present salary"),
                    p -> p.getQaVault().getCurrentCtc(), "0"),
            new VaultRule(List.of("expected ctc", "expected salary", "expected gross", "expected fixed", "expected total", "expected annual", "expected package", "expected compensation", "desired salary", "desired ctc"),
                    p -> p.getQaVault().getExpectedCtc(), "Negotiable"),
            new VaultRule(List.of("gender", "sex"),
                    p -> p.getQaVault().getGender(), "Decline to state"),
            new VaultRule(List.of("relocat", "willing to relocate", "open to relocation",
                            "open to relocating", "willing to commute", "able to commute",
                            "comfortable commuting", "work onsite", "work on-site"),
                    p -> p.getQaVault().getWillingToRelocate(), "Yes"),
            new VaultRule(List.of("require sponsorship", "need sponsorship", "visa sponsorship"),
                    p -> p.getQaVault().getRequireSponsorship(), "No"),
            new VaultRule(List.of("work authorization", "authorized to work", "legally authorized", "visa", "sponsorship"),
                    p -> p.getQaVault().getWorkAuthorization(), "Yes"),
            new VaultRule(List.of("privacy policy", "terms and conditions", "terms of service", "i agree", "consent", "certify that", "acknowledge"),
                    p -> "Yes", "Yes")
    );

    private final ConfigurationService configurationService;
    private final AiFormAnswerService aiFormAnswerService;
    private final JobApplicationService jobApplicationService;
    private final BotLogService botLogService;
    private final ResumeParserService resumeParserService;

    public FormAutofillerService(
            ConfigurationService configurationService,
            AiFormAnswerService aiFormAnswerService,
            JobApplicationService jobApplicationService,
            BotLogService botLogService) {
        this(configurationService, aiFormAnswerService, jobApplicationService, botLogService, null);
    }

    @Autowired
    public FormAutofillerService(
            ConfigurationService configurationService,
            AiFormAnswerService aiFormAnswerService,
            JobApplicationService jobApplicationService,
            BotLogService botLogService,
            ResumeParserService resumeParserService) {
        this.configurationService = configurationService;
        this.aiFormAnswerService = aiFormAnswerService;
        this.jobApplicationService = jobApplicationService;
        this.botLogService = botLogService;
        this.resumeParserService = resumeParserService;
    }

    public record AutofillOutcome(
            boolean submitted,
            boolean humanInterventionRequired,
            int filledCount,
            int doubtCount,
            String summary) {
    }

    private static final String MODAL_CONTAINER_SELECTOR =
            "dialog:visible, [data-testid='dialog']:visible, [role='dialog']:visible, " +
                    "div.jobs-easy-apply-modal:visible, div[data-test-modal-id='easy-apply-modal']:visible, " +
                    "div.artdeco-modal:visible, div.chatbot_Drawer:visible, div[class*='chatbot_Drawer' i]:visible";

    private static final String SUBMIT_BUTTON_SELECTOR =
            "button[aria-label='Submit application']:visible, button[data-easy-apply-submit-button]:visible, " +
                    "button[data-live-test-easy-apply-submit-button]:visible, button[aria-label*='Submit' i]:visible, " +
                    "button:visible:has-text('Submit application'), button:visible:has-text('Submit your application'), " +
                    "button:visible:has-text('Save and Apply'), button:visible:has-text('Complete Application'), " +
                    "button:visible:has-text('Apply Now'), button:visible:has-text('Submit'), " +
                    "input[type='submit']:visible, button:visible:has-text('Send application')";

    private static final String NEXT_BUTTON_SELECTOR =
            "button[aria-label='Continue to next step']:visible, button[aria-label='Review your application']:visible, " +
                    "button[data-easy-apply-next-button]:visible, button[data-live-test-easy-apply-next-button]:visible, " +
                    "button[aria-label*='Continue' i]:visible, button[aria-label*='Review' i]:visible, " +
                    "button:visible:has-text('Next'), button:visible:has-text('Continue'), " +
                    "button:visible:has-text('Review your application'), button:visible:has-text('Review')";

    public int autoFillForm(Page page, String jobTitle, String company, String jobUrl, String platform) {
        return autoFillFormWithOutcome(page, jobTitle, company, jobUrl, platform).doubtCount();
    }

    public AutofillOutcome autoFillFormWithOutcome(Page page, String jobTitle, String company, String jobUrl, String platform) {
        botLogService.info("AUTOFILL", "Smart Auto-Filler: Scanning form fields...");
        CandidateProfile profile = configurationService.getOrCreateProfile();
        int filledCount = 0;
        int doubtCount = 0;
        int maxSteps = 15;
        String lastStepSignature = "";
        int sameStepAttempts = 0;

        try {
            if (page == null || page.isClosed()) {
                return new AutofillOutcome(false, false, filledCount, doubtCount, "Form tab closed");
            }

            Optional<AutofillOutcome> chatbotOutcome = handleNaukriChatbotIfPresent(
                    page, profile, jobTitle, company, platform);
            if (chatbotOutcome.isPresent()) {
                return chatbotOutcome.get();
            }

            for (int step = 0; step < maxSteps; step++) {
                if (page.isClosed()) {
                    return new AutofillOutcome(false, false, filledCount, doubtCount, "Form tab closed");
                }
                if (PlaywrightBrowserManager.isHumanGatePresent(page)
                        || PlaywrightBrowserManager.isPlatformSignedOut(page, platform)
                        || PlaywrightBrowserManager.isAccountCreationOrLoginRequired(page)) {
                    String msg = platform + " requested account sign-in or human verification during application.";
                    addHumanInterventionDoubt(msg, jobTitle, company, jobUrl, platform);
                    return new AutofillOutcome(false, true, filledCount, Math.max(doubtCount, 1), msg);
                }

                Locator scope = resolveFormScope(page);
                String pageContext = extractPageContext(page);
                boolean explicitRequiredOnly = stepHasExplicitRequiredIndicators(page, scope);

                // 1. Visible text inputs
                List<Locator> textInputs = queryInScope(page, scope,
                        "input[type='text']:visible, input[type='email']:visible, " +
                                "input[type='tel']:visible, input[type='number']:visible, " +
                                "input[type='url']:visible, input:not([type]):visible").all();

                for (Locator field : textInputs) {
                    try {
                        String label = getFieldLabel(field, page);
                        if (label.isBlank() || isNavigationSearchInput(field, label)) {
                            continue;
                        }
                        String lowerLbl = label.toLowerCase();
                        boolean required = isRequiredField(field, label);
                        if (explicitRequiredOnly && !required) {
                            continue;
                        }
                        if (!required && (lowerLbl.equals("photo") || lowerLbl.contains("profile photo") || lowerLbl.contains("headshot"))) {
                            continue;
                        }

                        String current = field.inputValue();
                        boolean hasInvalidPreFill = isCandidateFresher(profile)
                                && isTopicYearsExperienceQuestion(lowerLbl)
                                && current != null && current.trim().matches("\\d+(?:\\.\\d+)?")
                                && Double.parseDouble(current.trim()) > 1.0;
                        if (current != null && !current.isBlank() && !hasInvalidPreFill) {
                            continue;
                        }

                        Optional<String> deterministicTopicYears = resolveFresherTopicExperienceYears(label, profile);
                        if (deterministicTopicYears.isPresent()) {
                            fillTextInputWithAutocomplete(field, page, deterministicTopicYears.get());
                            botLogService.info("AUTOFILL", "Matched fresher experience '" + label + "' -> '" + deterministicTopicYears.get() + "'");
                            filledCount++;
                            humanFieldPause(page);
                            continue;
                        }

                        Optional<String> vaultAnswer = matchVault(label, profile);
                        if (vaultAnswer.isPresent()) {
                            String toFill = isNumericInputField(field, label)
                                    ? toNumericString(vaultAnswer.get())
                                    : vaultAnswer.get();
                            fillTextInputWithAutocomplete(field, page, toFill);
                            botLogService.info("AUTOFILL", "Auto-filled '" + label + "' from QA Vault");
                            filledCount++;
                            humanFieldPause(page);
                            continue;
                        }

                        Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(label, jobTitle, company, pageContext);
                        if (aiAnswer.isPresent()) {
                            String toFill = clampAnswerForField(field, label, aiAnswer.get(), profile);
                            fillTextInputWithAutocomplete(field, page, toFill);
                            botLogService.info("AUTOFILL", "AI-filled '" + label + "' -> '" + toFill + "'");
                            filledCount++;
                            humanFieldPause(page);
                            continue;
                        }

                        if (required) {
                            addFormDoubt(label, jobTitle, company, jobUrl, platform);
                            doubtCount++;
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 2. Visible textareas
                List<Locator> textareas = queryInScope(page, scope, "textarea:visible").all();
                for (Locator ta : textareas) {
                    try {
                        String current = ta.inputValue();
                        if (current != null && !current.isBlank()) {
                            continue;
                        }
                        String label = getFieldLabel(ta, page);
                        if (label.isBlank()) {
                            continue;
                        }
                        boolean required = isRequiredField(ta, label);
                        if (explicitRequiredOnly && !required) {
                            continue;
                        }

                        Optional<String> deterministicTopicYears = resolveFresherTopicExperienceYears(label, profile);
                        if (deterministicTopicYears.isPresent()) {
                            ta.fill(deterministicTopicYears.get());
                            botLogService.info("AUTOFILL", "Matched fresher textarea '" + label + "' -> '" + deterministicTopicYears.get() + "'");
                            filledCount++;
                            continue;
                        }

                        Optional<String> vaultAnswer = matchVault(label, profile);
                        if (vaultAnswer.isPresent()) {
                            ta.fill(vaultAnswer.get());
                            botLogService.info("AUTOFILL", "Auto-filled textarea '" + label + "' from QA Vault");
                            filledCount++;
                            continue;
                        }

                        Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(label, jobTitle, company, pageContext);
                        if (aiAnswer.isPresent()) {
                            String toFill = clampAnswerForField(ta, label, aiAnswer.get(), profile);
                            ta.fill(toFill);
                            botLogService.info("AUTOFILL", "AI-filled textarea '" + label + "'");
                            filledCount++;
                        } else if (required) {
                            addFormDoubt(label, jobTitle, company, jobUrl, platform);
                            doubtCount++;
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 3. Visible selects
                List<Locator> selects = queryInScope(page, scope, "select:visible").all();
                for (Locator sel : selects) {
                    try {
                        String label = getFieldLabel(sel, page);
                        if (label.isBlank() || isNavigationSearchInput(sel, label)) {
                            continue;
                        }
                        boolean required = isRequiredField(sel, label);
                        if (explicitRequiredOnly && !required) {
                            continue;
                        }
                        String currentSelVal = "";
                        String currentSelText = "";
                        try {
                            currentSelVal = sel.inputValue();
                            Object optTxt = sel.evaluate("el => (el.options && el.selectedIndex >= 0) ? (el.options[el.selectedIndex].text || '') : ''");
                            currentSelText = optTxt != null ? optTxt.toString() : "";
                        } catch (Exception ignored) {
                        }
                        if (currentSelVal != null && !currentSelVal.isBlank()
                                && !isPlaceholderOption(currentSelVal)
                                && !isPlaceholderOption(currentSelText)) {
                            continue;
                        }

                        List<String> optionTexts = new ArrayList<>();
                        for (Locator opt : sel.locator("option").all()) {
                            String txt = opt.innerText();
                            String val = opt.getAttribute("value");
                            if (val != null && !val.isBlank() && txt != null && !txt.isBlank() && !isPlaceholderOption(txt)) {
                                optionTexts.add(txt.trim());
                            }
                        }
                        if (optionTexts.isEmpty()) {
                            continue;
                        }

                        boolean matched = false;
                        Optional<String> vaultAnswer = matchVault(label, profile);
                        if (vaultAnswer.isPresent()) {
                            int idx = findBestOptionIndex(optionTexts, vaultAnswer.get());
                            if (idx >= 0) {
                                String optText = optionTexts.get(idx);
                                sel.selectOption(new SelectOption().setLabel(optText));
                                botLogService.info("AUTOFILL", "Auto-selected '" + optText + "' for '" + label + "'");
                                filledCount++;
                                matched = true;
                            }
                            if (matched) {
                                continue;
                            }
                        }

                        String optionsCsv = String.join(", ", optionTexts.subList(0, Math.min(optionTexts.size(), 15)));
                        Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(
                                "For the dropdown question '" + label + "', which option should I select? Options: [" + optionsCsv + "]. Reply with ONLY the exact option text.",
                                jobTitle, company, pageContext);
                        if (aiAnswer.isPresent()) {
                            int idx = findBestOptionIndex(optionTexts, aiAnswer.get());
                            if (idx >= 0) {
                                String optText = optionTexts.get(idx);
                                sel.selectOption(new SelectOption().setLabel(optText));
                                botLogService.info("AUTOFILL", "AI-selected '" + optText + "' for '" + label + "'");
                                filledCount++;
                                matched = true;
                            }
                        }
                        if (!matched && isRequiredField(sel, label)) {
                            addFormDoubt(label, jobTitle, company, jobUrl, platform);
                            doubtCount++;
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 4. Radio groups, ARIA radiogroups & checkboxes (handles LinkedIn SDUI div[role='radio'] and ungrouped radios)
                java.util.Set<String> handledRadioQuestions = new java.util.HashSet<>();
                List<Locator> radioGroups = queryInScope(page, scope,
                        "fieldset:visible, div[role='radiogroup']:visible, div[role='group']:visible, [role='radiogroup']:visible, fieldset, div[role='radiogroup']").all();
                for (Locator group : radioGroups) {
                    RadioOutcome radioOutcome = tryFillRadioGroup(
                            group, page, profile, jobTitle, company, jobUrl, platform, pageContext,
                            explicitRequiredOnly, false, handledRadioQuestions);
                    if (radioOutcome == RadioOutcome.FILLED) {
                        filledCount++;
                    } else if (radioOutcome == RadioOutcome.DOUBT) {
                        doubtCount++;
                    }
                }
                for (Locator group : collectUngroupedRadioGroups(page, scope)) {
                    RadioOutcome radioOutcome = tryFillRadioGroup(
                            group, page, profile, jobTitle, company, jobUrl, platform, pageContext,
                            explicitRequiredOnly, false, handledRadioQuestions);
                    if (radioOutcome == RadioOutcome.FILLED) {
                        filledCount++;
                    } else if (radioOutcome == RadioOutcome.DOUBT) {
                        doubtCount++;
                    }
                }

                // 4b. Standalone consent / required checkboxes outside fieldsets
                List<Locator> standaloneChecks = queryInScope(page, scope,
                        "input[type='checkbox']:not(fieldset input):not([role='radiogroup'] input)").all();
                for (Locator cb : standaloneChecks) {
                    try {
                        if (cb.isChecked()) {
                            continue;
                        }
                        String label = getFieldLabel(cb, page);
                        if (label.isBlank() || isNavigationSearchInput(cb, label)) {
                            continue;
                        }
                        String lower = label.toLowerCase();
                        if (lower.contains("follow ")) {
                            continue;
                        }
                        boolean required = isRequiredField(cb, label);
                        if (explicitRequiredOnly && !required) {
                            continue;
                        }
                        Optional<String> vaultAns = matchVault(label, profile);
                        if (vaultAns.isPresent() && "yes".equalsIgnoreCase(vaultAns.get())) {
                            selectRadioOrCheckbox(cb);
                            botLogService.info("AUTOFILL", "Checked consent box '" + label + "'");
                            filledCount++;
                        } else if (required) {
                            Optional<String> aiAns = aiFormAnswerService.answerFormQuestion(
                                    label + " (Should this checkbox be checked? Answer Yes or No)", jobTitle, company, pageContext);
                            if (aiAns.isPresent() && aiAns.get().toLowerCase().contains("yes")) {
                                selectRadioOrCheckbox(cb);
                                filledCount++;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 5. Resume PDF upload (skip if resume already attached or uploaded once in this step)
                String resumePathStr = profile.getResumePath();
                if (resumePathStr != null && !resumePathStr.isBlank() && !isResumeAlreadyAttachedInStep(page, scope)) {
                    Path resumePath = Paths.get(resumePathStr);
                    if (Files.exists(resumePath)) {
                        for (Locator fi : queryInScope(page, scope, "input[type='file']").all()) {
                            try {
                                String fiLabel = getFieldLabel(fi, page).toLowerCase();
                                if (fiLabel.contains("cover letter")
                                        || fiLabel.contains("photo")
                                        || fiLabel.contains("image")
                                        || fiLabel.contains("portfolio")
                                        || fiLabel.contains("certificate")
                                        || fiLabel.contains("transcript")) {
                                    continue;
                                }
                                fi.setInputFiles(resumePath);
                                botLogService.info("AUTOFILL", "Uploaded resume: " + resumePath.getFileName());
                                filledCount++;
                                break;
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }

                // 6. Multi-step Next / Submit handling (never block for human input)
                Locator submitBtn = queryInScope(page, scope, SUBMIT_BUTTON_SELECTOR);
                Locator nextBtn = queryInScope(page, scope, NEXT_BUTTON_SELECTOR);
                int submitCount = submitBtn.count();
                int nextCount = nextBtn.count();

                if (submitCount == 0 && nextCount == 0 && scope != null) {
                    Locator globalSubmit = page.locator(SUBMIT_BUTTON_SELECTOR);
                    Locator globalNext = page.locator(NEXT_BUTTON_SELECTOR);
                    if (globalSubmit.count() > 0 || globalNext.count() > 0) {
                        submitBtn = globalSubmit;
                        nextBtn = globalNext;
                        submitCount = submitBtn.count();
                        nextCount = nextBtn.count();
                    }
                }

                if (submitCount == 0 && nextCount == 0 && step > 0 && !isApplicationConfirmed(page)) {
                    PlaywrightBrowserManager.sleepSeconds(2);
                    scope = resolveFormScope(page);
                    submitBtn = queryInScope(page, scope, SUBMIT_BUTTON_SELECTOR);
                    nextBtn = queryInScope(page, scope, NEXT_BUTTON_SELECTOR);
                    submitCount = submitBtn.count();
                    nextCount = nextBtn.count();
                }

                if (submitCount > 0) {
                    if (doubtCount > 0) {
                        botLogService.warn("AUTOFILL", doubtCount + " question(s) need manual input — skipping wait and queueing in Approvals.");
                        return new AutofillOutcome(false, true, filledCount, doubtCount,
                                doubtCount + " unanswered form question(s) require human input");
                    }

                    return submitAndConfirm(page, submitBtn, jobTitle, company, jobUrl, platform, filledCount);
                } else if (nextCount > 0) {
                    if (doubtCount > 0) {
                        botLogService.warn("AUTOFILL", doubtCount + " question(s) need manual input before advancing — queueing and moving on.");
                        return new AutofillOutcome(false, true, filledCount, doubtCount,
                                doubtCount + " unanswered question(s) before Next step");
                    }
                    botLogService.info("AUTOFILL", "Multi-step form: Clicking Next (step " + (step + 1) + ")...");
                    String beforeSig = extractStepSignature(page, scope);
                    try {
                        nextBtn.first().scrollIntoViewIfNeeded();
                        nextBtn.first().click();
                        waitForStepTransition(page, beforeSig);
                        boolean recoveredAny = recoverInvalidNumericFields(page)
                                || attemptValidationErrorRecovery(page, profile, jobTitle, company, pageContext);
                        if (recoveredAny) {
                            Locator retryNext = queryInScope(page, resolveFormScope(page), NEXT_BUTTON_SELECTOR);
                            if (retryNext.count() > 0) {
                                retryNext.first().scrollIntoViewIfNeeded();
                                retryNext.first().click();
                                waitForStepTransition(page, beforeSig);
                            }
                        }
                        if (isApplicationConfirmed(page)) {
                            botLogService.info("AUTOFILL", "Application confirmation detected after Next (" + filledCount + " filled).");
                            return new AutofillOutcome(true, false, filledCount, 0, "Submitted cleanly");
                        }
                        String afterSig = extractStepSignature(page, resolveFormScope(page));
                        if (!afterSig.isBlank() && afterSig.equals(beforeSig)) {
                            attemptValidationErrorRecovery(page, profile, jobTitle, company, pageContext);
                            Locator retryAfterRepair = queryInScope(page, resolveFormScope(page), NEXT_BUTTON_SELECTOR);
                            if (retryAfterRepair.count() > 0) {
                                retryAfterRepair.first().scrollIntoViewIfNeeded();
                                retryAfterRepair.first().click();
                                waitForStepTransition(page, beforeSig);
                            }
                            if (isApplicationConfirmed(page)) {
                                botLogService.info("AUTOFILL", "Application confirmation detected after validation repair (" + filledCount + " filled).");
                                return new AutofillOutcome(true, false, filledCount, 0, "Submitted cleanly");
                            }
                            afterSig = extractStepSignature(page, resolveFormScope(page));
                        }
                        if (!afterSig.isBlank() && afterSig.equals(beforeSig)) {
                            sameStepAttempts++;
                            if (!lastStepSignature.equals(afterSig)) {
                                lastStepSignature = afterSig;
                            }
                            if (sameStepAttempts >= 2) {
                                String errorHint = extractVisibleValidationSummary(page, resolveFormScope(page));
                                String stuckMsg = errorHint.isBlank()
                                        ? "Form validation blocked advancing step (required field missing or invalid input)."
                                        : "Form validation blocked step: " + errorHint;
                                addHumanInterventionDoubt(stuckMsg, jobTitle, company, jobUrl, platform);
                                return new AutofillOutcome(false, true, filledCount, Math.max(doubtCount, 1), stuckMsg);
                            }
                        } else {
                            sameStepAttempts = 0;
                            lastStepSignature = afterSig;
                        }
                    } catch (Exception e) {
                        String msg = "Could not advance multi-step form automatically.";
                        addHumanInterventionDoubt(msg, jobTitle, company, jobUrl, platform);
                        return new AutofillOutcome(false, true, filledCount, 1, msg);
                    }
                } else {
                    if (isApplicationConfirmed(page)) {
                        botLogService.info("AUTOFILL", "One-click or instant confirmation detected (" + filledCount + " filled).");
                        return new AutofillOutcome(true, false, filledCount, 0, "Application submitted cleanly");
                    }
                    String msg = "No Submit or Next control detected — form requires manual completion.";
                    addHumanInterventionDoubt(msg, jobTitle, company, jobUrl, platform);
                    return new AutofillOutcome(false, true, filledCount, Math.max(doubtCount, 1), msg);
                }
            }

            if (isApplicationConfirmed(page)) {
                return new AutofillOutcome(true, false, filledCount, 0, "Application submitted cleanly");
            }
            String maxStepMsg = "Multi-step form exceeded " + maxSteps + " steps without reaching Submit confirmation.";
            addHumanInterventionDoubt(maxStepMsg, jobTitle, company, jobUrl, platform);
            return new AutofillOutcome(false, true, filledCount, Math.max(doubtCount, 1), maxStepMsg);
        } catch (Exception e) {
            botLogService.error("AUTOFILL", "Critical error during form auto-fill: " + e.getMessage());
            return new AutofillOutcome(false, true, filledCount, Math.max(doubtCount, 1), "Autofill exception: " + e.getMessage());
        }
    }

    private AutofillOutcome submitAndConfirm(
            Page page,
            Locator submitBtn,
            String jobTitle,
            String company,
            String jobUrl,
            String platform,
            int filledCount) {
        botLogService.info("AUTOFILL", "All required fields ready! Submitting application...");
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Locator currentSubmit = attempt == 0
                        ? submitBtn
                        : queryInScope(page, resolveFormScope(page), SUBMIT_BUTTON_SELECTOR);
                if (currentSubmit == null || (attempt > 0 && currentSubmit.count() == 0)) {
                    break;
                }
                currentSubmit.first().scrollIntoViewIfNeeded();
                currentSubmit.first().click();
                PlaywrightBrowserManager.sleepSeconds(3);
            } catch (Exception e) {
                botLogService.warn("AUTOFILL", "Submit click failed: " + e.getMessage());
                addHumanInterventionDoubt("Automatic submit click failed: " + e.getMessage(), jobTitle, company, jobUrl, platform);
                return new AutofillOutcome(false, true, filledCount, 1, "Submit button could not be triggered automatically");
            }

            if (PlaywrightBrowserManager.isHumanGatePresent(page)) {
                String msg = "Human verification gate appeared after clicking Submit.";
                addHumanInterventionDoubt(msg, jobTitle, company, jobUrl, platform);
                return new AutofillOutcome(false, true, filledCount, 1, msg);
            }

            boolean submitGone = false;
            try {
                Locator remaining = queryInScope(page, resolveFormScope(page), SUBMIT_BUTTON_SELECTOR);
                submitGone = page.isClosed() || remaining.count() == 0;
            } catch (Exception ignored) {
            }

            String bodyText = submitGone ? "" : safeBodyText(page);
            if (submitGone || isConfirmationBody(bodyText)) {
                botLogService.info("AUTOFILL", "Smart Auto-Filler submitted: " + filledCount + " filled, 0 doubts.");
                return new AutofillOutcome(true, false, filledCount, 0, "Submitted automatically");
            }

            if (attempt == 0 && isTransientSubmitErrorBody(bodyText)) {
                botLogService.warn("AUTOFILL", "Transient submit error reported by portal — dismissing toast and retrying once...");
                dismissTransientToasts(page);
                recoverInvalidNumericFields(page);
                PlaywrightBrowserManager.sleepSeconds(2);
                continue;
            }
            if (attempt == 0 && attemptValidationErrorRecovery(page, configurationService.getOrCreateProfile(), jobTitle, company, extractPageContext(page))) {
                botLogService.info("AUTOFILL", "Repaired validation error after Submit click — retrying Submit...");
                PlaywrightBrowserManager.sleepSeconds(1);
                continue;
            }
            break;
        }

        String msg = "Application form remained unsubmitted after clicking Submit (validation or confirmation needed).";
        addHumanInterventionDoubt(msg, jobTitle, company, jobUrl, platform);
        return new AutofillOutcome(false, true, filledCount, 1, msg);
    }

    private void fillTextInputWithAutocomplete(Locator field, Page page, String value) {
        field.fill(value);
        try {
            String autoComplete = field.getAttribute("aria-autocomplete");
            String role = field.getAttribute("role");
            boolean isTypeahead = "list".equalsIgnoreCase(autoComplete)
                    || "both".equalsIgnoreCase(autoComplete)
                    || "combobox".equalsIgnoreCase(role);
            if (!isTypeahead || page == null || page.isClosed()) {
                return;
            }
            Thread.sleep(600);
            Locator suggestions = page.locator(
                    "[role='listbox'] [role='option']:visible, " +
                            ".basic-typeahead__selectable:visible, " +
                            "[id*='typeahead'] li:visible, " +
                            "ul[role='listbox'] li:visible");
            int optCount = suggestions.count();
            if (optCount > 0) {
                List<Locator> optLocators = suggestions.all();
                List<String> optTexts = new ArrayList<>();
                for (Locator opt : optLocators) {
                    String txt = "";
                    try {
                        txt = opt.innerText();
                    } catch (Exception ignored) {
                    }
                    optTexts.add(txt != null ? txt.replaceAll("\\s+", " ").trim() : "");
                }
                int matchIdx = findBestOptionIndex(optTexts, value);
                if (matchIdx >= 0 && matchIdx < optLocators.size()) {
                    optLocators.get(matchIdx).click();
                } else {
                    String vLower = value != null ? value.toLowerCase().trim() : "";
                    for (int i = 0; i < optTexts.size(); i++) {
                        String optLower = optTexts.get(i).toLowerCase().replace(".", "").trim();
                        String targetClean = vLower.replace(".", "").trim();
                        if (!optLower.isBlank() && !targetClean.isBlank()
                                && (optLower.equals(targetClean) || optLower.startsWith(targetClean) || targetClean.startsWith(optLower))) {
                            optLocators.get(i).click();
                            break;
                        }
                    }
                }
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
        }
    }

    private static String safeBodyText(Page page) {
        if (page == null || page.isClosed()) {
            return "";
        }
        try {
            String body = page.innerText("body");
            return body != null ? body : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private static boolean isTransientSubmitErrorBody(String body) {
        if (body == null || body.isBlank()) {
            return false;
        }
        String lower = body.toLowerCase();
        return lower.contains("couldn't submit your application")
                || lower.contains("could not submit your application")
                || lower.contains("please try again");
    }

    private static boolean isConfirmationBody(String body) {
        if (body == null || body.isBlank()) {
            return false;
        }
        String lower = body.substring(0, Math.min(body.length(), 4000)).toLowerCase();
        return lower.contains("your application has been submitted")
                || lower.contains("your application was sent")
                || lower.contains("application submitted")
                || lower.contains("application sent")
                || lower.contains("application received")
                || lower.contains("we have received your application")
                || lower.contains("thank you for applying")
                || lower.contains("thanks for applying")
                || lower.contains("successfully applied")
                || lower.contains("you have applied")
                || lower.contains("you've applied")
                || lower.contains("already applied");
    }

    Optional<AutofillOutcome> handleNaukriChatbotIfPresent(
            Page page,
            CandidateProfile profile,
            String jobTitle,
            String company,
            String platform) {
        if (page == null || page.isClosed() || !"Naukri".equalsIgnoreCase(platform)) {
            return Optional.empty();
        }
        try {
            Locator drawer = page.locator("div.chatbot_Drawer:visible, div[class*='chatbot_Drawer' i]:visible, div[class*='chatbot' i]:visible");
            if (drawer.count() == 0) {
                return Optional.empty();
            }
            botLogService.info("AUTOFILL", "Naukri questionnaire chatbot drawer detected — answering step-by-step...");
            Locator bot = drawer.first();
            int filled = 0;
            for (int turn = 0; turn < 10; turn++) {
                if (page.isClosed() || isApplicationConfirmed(page) || drawer.count() == 0) {
                    return Optional.of(new AutofillOutcome(true, false, filled, 0, "Submitted via Naukri chatbot"));
                }
                String rawDrawerText = "";
                try {
                    rawDrawerText = bot.innerText(new Locator.InnerTextOptions().setTimeout(2500));
                } catch (Exception ignored) {
                }
                final String drawerText = rawDrawerText;
                if (isConfirmationBody(drawerText)) {
                    return Optional.of(new AutofillOutcome(true, false, filled, 0, "Submitted via Naukri chatbot"));
                }

                final String promptQuestion = extractChatbotLastQuestion(bot, drawerText);
                Locator chips = bot.locator(
                        "input[type='radio']:visible, .ssrc__label:visible, [class*='chip' i]:visible, " +
                                "li[role='option']:visible, .chatbot_Chip:visible");
                if (chips.count() > 0 && !promptQuestion.isBlank()) {
                    List<String> optLabels = new ArrayList<>();
                    List<Locator> chipList = chips.all();
                    for (Locator c : chipList) {
                        String t = extractOptionLabel(c, page);
                        if (!t.isBlank()) {
                            optLabels.add(t);
                        }
                    }
                    if (!optLabels.isEmpty()) {
                        Optional<String> answer = matchVault(promptQuestion, profile)
                                .or(() -> aiFormAnswerService.answerFormQuestion(
                                        promptQuestion + " Options: [" + String.join(", ", optLabels) + "]. Reply ONLY with exact chosen option.",
                                        jobTitle, company, drawerText));
                        int idx = answer.map(a -> findBestOptionIndex(optLabels, a)).orElse(0);
                        if (idx < 0) idx = 0;
                        selectRadioOrCheckbox(chipList.get(Math.min(idx, chipList.size() - 1)));
                        filled++;
                    }
                } else {
                    Locator textInput = bot.locator(
                            "input[type='text']:visible, input[type='number']:visible, input:not([type]):visible, " +
                                    "textarea:visible, div.textArea[contenteditable='true']:visible, [contenteditable='true']:visible");
                    if (textInput.count() > 0) {
                        Locator activeInput = textInput.first();
                        String q = promptQuestion.isBlank() ? getFieldLabel(activeInput, page) : promptQuestion;
                        Optional<String> answer = resolveFresherTopicExperienceYears(q, profile)
                                .or(() -> matchVault(q, profile))
                                .or(() -> aiFormAnswerService.answerFormQuestion(q, jobTitle, company, drawerText));
                        if (answer.isPresent()) {
                            String val = clampAnswerForField(activeInput, q, answer.get(), profile);
                            try {
                                activeInput.click(new Locator.ClickOptions().setTimeout(2500));
                            } catch (Exception ignored) {
                            }
                            activeInput.fill(val);
                            filled++;
                        }
                    }
                }

                Locator saveBtn = bot.locator(
                        "button.sendMsg:visible, div.sendMsg:visible, div.chatbot_SendMessage:visible, " +
                                "button:visible:has-text('Save'), div[class*='save' i]:visible, " +
                                "button:visible:has-text('Submit'), button:visible:has-text('Send')");
                if (saveBtn.count() > 0) {
                    saveBtn.first().click(new Locator.ClickOptions().setTimeout(3000));
                    Thread.sleep(1500);
                } else {
                    break;
                }
            }
            if (isApplicationConfirmed(page) || drawer.count() == 0) {
                return Optional.of(new AutofillOutcome(true, false, filled, 0, "Submitted via Naukri chatbot"));
            }
        } catch (Exception ignored) {
        }
        return Optional.empty();
    }

    private String extractChatbotLastQuestion(Locator bot, String fallbackText) {
        try {
            Locator msgs = bot.locator(".botMsg:visible, [class*='botMsg' i]:visible, li.botItem:visible");
            if (msgs.count() > 0) {
                String txt = msgs.last().innerText(new Locator.InnerTextOptions().setTimeout(2000));
                if (txt != null && !txt.isBlank()) {
                    return txt.replaceAll("\\s+", " ").trim();
                }
            }
        } catch (Exception ignored) {
        }
        if (fallbackText != null && !fallbackText.isBlank()) {
            String[] lines = fallbackText.split("\\R");
            for (int i = lines.length - 1; i >= 0; i--) {
                String line = lines[i].trim();
                if (line.length() > 3 && !line.equalsIgnoreCase("save") && !line.equalsIgnoreCase("submit")) {
                    return line;
                }
            }
        }
        return "";
    }

    private void humanFieldPause(Page page) {
        if (page == null || page.isClosed()) {
            return;
        }
        try {
            if (page.context() == null) {
                return;
            }
            Thread.sleep(java.util.concurrent.ThreadLocalRandom.current().nextInt(180, 420));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
        }
    }

    private boolean isNonQuestionSubmitSection(String question, List<String> optionLabels) {
        if (question == null) {
            return false;
        }
        String lower = question.trim().toLowerCase();
        if (lower.matches("^(?:\\d+\\.?\\s*)?(?:submit(?:\\s+application)?|review(?:\\s+application)?|apply\\s+now|finish)\\b.*")) {
            return true;
        }
        return optionLabels != null && !optionLabels.isEmpty()
                && optionLabels.stream().allMatch(o -> "unknown".equalsIgnoreCase(o) || o.toLowerCase().contains("submit"));
    }

    private String extractVisibleValidationSummary(Page page, Locator scope) {
        try {
            Locator errs = queryInScope(page, scope,
                    ".artdeco-inline-feedback--error:visible, [role='alert']:visible, .fb-dash-form-element__error:visible, [class*='error-message' i]:visible");
            if (errs.count() > 0) {
                String t = errs.first().innerText(new Locator.InnerTextOptions().setTimeout(1500));
                if (t != null && !t.isBlank()) {
                    String collapsed = t.replaceAll("\\s+", " ").trim();
                    return collapsed.length() > 140 ? collapsed.substring(0, 140) : collapsed;
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private boolean attemptValidationErrorRecovery(
            Page page,
            CandidateProfile profile,
            String jobTitle,
            String company,
            String pageContext) {
        if (page == null || page.isClosed()) {
            return false;
        }
        boolean recovered = false;
        Locator scope = resolveFormScope(page);
        try {
            // 1. Repair invalid text/number/location inputs using exact portal validation feedback
            Locator invalidInputs = queryInScope(page, scope,
                    "input[aria-invalid='true']:visible, textarea[aria-invalid='true']:visible");
            for (Locator field : invalidInputs.all()) {
                try {
                    String label = getFieldLabel(field, page);
                    if (label.isBlank() || isNavigationSearchInput(field, label)) {
                        continue;
                    }
                    String currentVal = "";
                    try {
                        currentVal = field.inputValue();
                    } catch (Exception ignored) {
                    }
                    String errText = extractNearestFieldError(field);
                    if ((label.toLowerCase().contains("city") || label.toLowerCase().contains("location"))
                            && resumeParserService != null) {
                        String fullLoc = resumeParserService.extractCandidateLocationFromResume();
                        if (fullLoc != null && !fullLoc.isBlank()) {
                            fillTextInputWithAutocomplete(field, page, fullLoc);
                            botLogService.info("AUTOFILL", "Recovered location typeahead '" + label + "' -> '" + fullLoc + "'");
                            recovered = true;
                            continue;
                        }
                    }
                    String repairPrompt = "Previous value '" + currentVal + "' for '" + label
                            + "' failed portal validation with error: '" + errText
                            + "'. Provide ONLY a valid corrected answer fitting this format.";
                    Optional<String> repaired = resolveFresherTopicExperienceYears(label, profile)
                            .or(() -> matchVault(label, profile))
                            .or(() -> aiFormAnswerService.answerFormQuestion(repairPrompt, jobTitle, company, pageContext));
                    if (repaired.isPresent()) {
                        String nextVal = clampAnswerForField(field, label, repaired.get(), profile);
                        fillTextInputWithAutocomplete(field, page, nextVal);
                        botLogService.info("AUTOFILL", "Validation recovery updated '" + label + "' -> '" + nextVal + "'");
                        recovered = true;
                    }
                } catch (Exception ignored) {
                }
            }

            // 2. Force-fill any remaining unanswered radio/checkbox groups on a blocked step
            java.util.Set<String> recoveryHandled = new java.util.HashSet<>();
            List<Locator> recoveryGroups = new ArrayList<>(queryInScope(page, scope,
                    "fieldset:visible, div[role='radiogroup']:visible, div[role='group']:visible, [role='radiogroup']:visible").all());
            recoveryGroups.addAll(collectUngroupedRadioGroups(page, scope));
            for (Locator group : recoveryGroups) {
                if (tryFillRadioGroup(group, page, profile, jobTitle, company, "", "", pageContext,
                        false, true, recoveryHandled) == RadioOutcome.FILLED) {
                    recovered = true;
                }
            }

            // 3. Check any unchecked required consent / confirmation checkbox that blocked submit
            for (Locator cb : queryInScope(page, scope, "input[type='checkbox']:visible").all()) {
                try {
                    if (cb.isChecked()) {
                        continue;
                    }
                    String label = getFieldLabel(cb, page);
                    if (label.isBlank() || label.toLowerCase().contains("follow ")) {
                        continue;
                    }
                    if ("true".equalsIgnoreCase(cb.getAttribute("aria-invalid"))
                            || isRequiredField(cb, label)
                            || label.toLowerCase().contains("agree")
                            || label.toLowerCase().contains("consent")
                            || label.toLowerCase().contains("confirm")
                            || label.toLowerCase().contains("terms")) {
                        selectRadioOrCheckbox(cb);
                        recovered = true;
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return recovered;
    }

    private String extractNearestFieldError(Locator field) {
        try {
            Object err = field.evaluate("el => {" +
                    "const box = el.closest('[class*=\"Question\"], .ia-Questions-item, .fb-dash-form-element, [data-test-form-element], fieldset, div') || el.parentElement;" +
                    "if (!box) return '';" +
                    "const e = box.querySelector('[role=\"alert\"], .artdeco-inline-feedback--error, [class*=\"error\" i]');" +
                    "return e ? (e.innerText || '') : '';" +
                    "}");
            return err != null ? err.toString().replaceAll("\\s+", " ").trim() : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private void dismissTransientToasts(Page page) {
        try {
            Locator dismiss = page.locator("button[aria-label='Dismiss']:visible, .artdeco-toast-item__dismiss:visible");
            for (Locator btn : dismiss.all()) {
                try {
                    btn.click();
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private Locator resolveFormScope(Page page) {
        try {
            Locator dialogs = page.locator(MODAL_CONTAINER_SELECTOR);
            if (dialogs != null && dialogs.count() > 0) {
                // First pass: prefer the dialog actively holding Submit/Next controls
                // (avoids latching onto a secondary nav/jump-menu dialog).
                for (Locator d : dialogs.all()) {
                    try {
                        if (d.locator(SUBMIT_BUTTON_SELECTOR + ", " + NEXT_BUTTON_SELECTOR).count() > 0) {
                            return d;
                        }
                    } catch (Exception ignored) {
                    }
                }
                for (Locator d : dialogs.all()) {
                    try {
                        if (d.locator("input:visible, select:visible, textarea:visible").count() > 0) {
                            return d;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            Locator forms = page.locator("main form:visible, form:visible");
            if (forms != null && forms.count() > 0) {
                for (Locator f : forms.all()) {
                    try {
                        if (f.locator(SUBMIT_BUTTON_SELECTOR + ", " + NEXT_BUTTON_SELECTOR).count() > 0) {
                            return f;
                        }
                    } catch (Exception ignored) {
                    }
                }
                for (Locator f : forms.all()) {
                    try {
                        if (f.locator("input:visible, select:visible, textarea:visible").count() > 0) {
                            return f;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            Locator main = page.locator("main:visible");
            if (main != null && main.count() > 0) {
                Locator mainFirst = main.first();
                boolean mainHasAction = mainFirst.locator(SUBMIT_BUTTON_SELECTOR + ", " + NEXT_BUTTON_SELECTOR).count() > 0;
                boolean pageHasAction = page.locator(SUBMIT_BUTTON_SELECTOR + ", " + NEXT_BUTTON_SELECTOR).count() > 0;
                // If actions rendered outside <main> (React overlay portal without <dialog>/<form>),
                // return null so queryInScope uses full-page lookup instead of background <main>.
                if (mainHasAction || !pageHasAction) {
                    return mainFirst;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private Locator queryInScope(Page page, Locator scope, String selector) {
        return scope != null ? scope.locator(selector) : page.locator(selector);
    }

    private void selectRadioOrCheckbox(Locator control) {
        try {
            control.scrollIntoViewIfNeeded();
        } catch (Exception ignored) {
        }
        try {
            String role = control.getAttribute("role");
            if ("radio".equalsIgnoreCase(role) || "checkbox".equalsIgnoreCase(role)) {
                control.click(new Locator.ClickOptions().setForce(true));
            } else {
                control.check(new Locator.CheckOptions().setForce(true));
            }
        } catch (Exception e) {
            try {
                control.click(new Locator.ClickOptions().setForce(true));
            } catch (Exception ignored) {
            }
        }
        // Verify selection in real DOM and activate custom-styled label/SDUI option if hidden input stayed unchecked
        try {
            control.evaluate("el => {" +
                    "const role = (el.getAttribute && el.getAttribute('role') || '').toLowerCase();" +
                    "if (role === 'radio' || role === 'checkbox') {" +
                    "  if (el.getAttribute('aria-checked') === 'true') return true;" +
                    "  const inner = el.querySelector ? el.querySelector('input[type=\"radio\"], input[type=\"checkbox\"]') : null;" +
                    "  if (inner && inner.checked) return true;" +
                    "  if (el.click) el.click();" +
                    "  if (inner && !inner.checked && inner.click) inner.click();" +
                    "  return el.getAttribute('aria-checked') === 'true' || Boolean(inner && inner.checked);" +
                    "}" +
                    "if (el.checked) return true;" +
                    "const root = el.getRootNode ? el.getRootNode() : document;" +
                    "let lbl = null;" +
                    "if (el.id && root && root.querySelector) {" +
                    "  try { lbl = root.querySelector('label[for=\"' + CSS.escape(el.id) + '\"]'); } catch (ignored) {}" +
                    "}" +
                    "if (!lbl && el.closest) {" +
                    "  lbl = el.closest('label, .fb-text-selectable__option, [data-test-text-selectable-option], [role=\"radio\"], [role=\"checkbox\"]');" +
                    "}" +
                    "if (lbl && lbl !== el && lbl.click) lbl.click();" +
                    "if (!el.checked) {" +
                    "  if (el.click) el.click();" +
                    "  if (!el.checked) {" +
                    "    el.checked = true;" +
                    "    el.dispatchEvent(new Event('input', { bubbles: true }));" +
                    "    el.dispatchEvent(new Event('change', { bubbles: true }));" +
                    "  }" +
                    "}" +
                    "return Boolean(el.checked);" +
                    "}");
        } catch (Exception ignored) {
        }
    }

    private boolean isPlaceholderOption(String text) {
        String lower = text == null ? "" : text.trim().toLowerCase();
        return lower.isBlank()
                || lower.equals("select an option")
                || lower.equals("select")
                || lower.startsWith("-- select")
                || lower.startsWith("choose ");
    }

    static boolean isApplicationConfirmed(Page page) {
        return isConfirmationBody(safeBodyText(page));
    }

    private boolean isNavigationSearchInput(Locator field, String label) {
        String lowerLabel = label == null ? "" : label.toLowerCase().trim();
        if (lowerLabel.equals("what")
                || lowerLabel.equals("where")
                || lowerLabel.equals("search")
                || lowerLabel.equals("language")
                || lowerLabel.contains("select language")
                || lowerLabel.startsWith("search jobs")
                || lowerLabel.startsWith("filter by")
                || lowerLabel.equals("tap to toggle setting")
                || lowerLabel.contains("job title, keywords")
                || lowerLabel.contains("city, state, zip")
                || lowerLabel.contains("enter skills")
                || lowerLabel.contains("enter location")) {
            return true;
        }
        try {
            String id = field.getAttribute("id");
            String name = field.getAttribute("name");
            String type = field.getAttribute("type");
            if ("search".equalsIgnoreCase(type)) {
                return true;
            }
            if (id != null) {
                String lowerId = id.toLowerCase();
                if (lowerId.contains("text-input-what")
                        || lowerId.contains("text-input-where")
                        || lowerId.contains("qsb-keyword")
                        || lowerId.contains("qsb-location")
                        || lowerId.contains("global-nav-typeahead")
                        || lowerId.contains("jobs-search-box")) {
                    return true;
                }
            }
            if ("q".equalsIgnoreCase(name) || "l".equalsIgnoreCase(name)) {
                return true;
            }
            Boolean insideNav = (Boolean) field.evaluate(
                    "el => Boolean(el.closest('header, nav, [role=\"search\"], [role=\"banner\"]')" +
                            " || (el.closest('footer') && !el.closest('dialog, [role=\"dialog\"], [data-testid=\"dialog\"], .jobs-easy-apply-modal')))");
            if (Boolean.TRUE.equals(insideNav)) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean isRequiredField(Locator field, String label) {
        if (label != null && (label.contains("*") || label.toLowerCase().contains("(required)"))) {
            return true;
        }
        try {
            if (field.getAttribute("required") != null
                    || "true".equalsIgnoreCase(field.getAttribute("aria-required"))) {
                return true;
            }
            Object requiredDom = field.evaluate("el => {" +
                    "const lbl = el.closest('label');" +
                    "if (lbl && /\\*|\\brequired\\b/i.test(lbl.innerText || '')) return true;" +
                    "if (el.id) {" +
                    "  try { const forLbl = document.querySelector('label[for=\"' + CSS.escape(el.id) + '\"]'); if (forLbl && /\\*|\\brequired\\b/i.test(forLbl.innerText || '')) return true; } catch (ignored) {}" +
                    "}" +
                    "const box = el.closest('[class*=\"Question\"], .ia-Questions-item, .fb-dash-form-element, [data-test-form-element], fieldset, [role=\"radiogroup\"], [role=\"group\"]');" +
                    "if (box && (/\\*/.test(box.innerText || '') || /answer this question to continue|this field is required|please make a selection/i.test(box.innerText || ''))) return true;" +
                    "let cur = el.parentElement;" +
                    "for (let i = 0; i < 3 && cur; i++) {" +
                    "  const tag = (cur.tagName || '').toUpperCase();" +
                    "  if (tag === 'FORM' || tag === 'DIALOG' || cur.getAttribute('role') === 'dialog'" +
                    "      || cur.querySelectorAll('fieldset, [role=\"radiogroup\"]').length > 1" +
                    "      || cur.querySelectorAll('input:not([type=\"hidden\"]):not([type=\"radio\"]):not([type=\"checkbox\"]), select, textarea').length > 1) break;" +
                    "  if (/\\*/.test(cur.innerText || '') || /this field is required|please make a selection/i.test(cur.innerText || '')) return true;" +
                    "  cur = cur.parentElement;" +
                    "}" +
                    "return false;" +
                    "}");
            return Boolean.TRUE.equals(requiredDom);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean stepHasExplicitRequiredIndicators(Page page, Locator scope) {
        try {
            if (queryInScope(page, scope, "[required], [aria-required='true'], .artdeco-text-input--required").count() > 0) {
                return true;
            }
            String text = extractStepSignature(page, scope);
            if (text != null) {
                String lower = text.toLowerCase();
                if (lower.contains("(*)") || lower.contains("* are required") || lower.contains("indicates required")
                        || lower.contains("answer this question to continue")) {
                    return true;
                }
            }
            return queryInScope(page, scope, "label:has-text('*'), legend:has-text('*')").count() > 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isResumeAlreadyAttachedInStep(Page page, Locator scope) {
        try {
            Locator resumeIndicators = queryInScope(page, scope,
                    "button:visible:has-text('CV options'), button:visible:has-text('Replace'), " +
                            "button[aria-label*='Remove' i]:visible, .jobs-document-upload__attachment:visible");
            if (resumeIndicators.count() > 0) {
                return true;
            }
            String sig = extractStepSignature(page, scope).toLowerCase();
            return sig.contains("cv options") || (sig.contains(".pdf") && sig.contains("uploaded"));
        } catch (Exception ignored) {
            return false;
        }
    }

    static boolean isTopicYearsExperienceQuestion(String lowerLabel) {
        if (lowerLabel == null || lowerLabel.isBlank()) {
            return false;
        }
        return (lowerLabel.contains("how many years") || lowerLabel.contains("years of"))
                && lowerLabel.contains("experience");
    }

    Optional<String> resolveFresherTopicExperienceYears(String label, CandidateProfile profile) {
        if (label == null || label.isBlank() || !isCandidateFresher(profile)) {
            return Optional.empty();
        }
        String lower = label.toLowerCase();
        if (!isTopicYearsExperienceQuestion(lower)) {
            return Optional.empty();
        }
        // Generic total work experience -> 0 for fresher
        if (lower.contains("total") || lower.contains("overall") || lower.contains("work experience do you have")) {
            return Optional.of("0");
        }
        String topic = lower
                .replaceAll(".*?(?:how many years of|years of)\\s+", "")
                .replaceAll("\\s+(?:experience|work experience).*$", "")
                .replaceAll("[^a-z0-9+.# ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (topic.isBlank()) {
            return Optional.of("0");
        }
        StringBuilder corpus = new StringBuilder();
        if (profile != null && profile.getSkills() != null) {
            corpus.append(String.join(" ", profile.getSkills())).append(' ');
        }
        if (resumeParserService != null) {
            corpus.append(resumeParserService.getResumeSummarySnippet(5200));
        }
        String corpusLower = corpus.toString().toLowerCase();
        if (corpusLower.isBlank()) {
            return Optional.empty();
        }
        boolean matched = topicMatchesResumeCorpus(topic, corpusLower);
        return Optional.of(matched ? "1" : "0");
    }

    private static boolean topicMatchesResumeCorpus(String topic, String corpusLower) {
        if (corpusLower.contains(topic)) {
            return true;
        }
        if (topic.equals("sql") && (corpusLower.contains("postgresql") || corpusLower.contains("mysql") || corpusLower.contains("sql"))) {
            return true;
        }
        if (topic.contains("spring") && corpusLower.contains("spring boot")) {
            return true;
        }
        if (topic.matches(".*\\b(?:ai|gen\\s*ai|genai|artificial intelligence|llm)\\b.*")
                && (corpusLower.contains("spring ai") || corpusLower.contains("genai") || corpusLower.contains("rag"))) {
            return true;
        }
        String[] tokens = topic.split("\\s+");
        if (tokens.length == 1 && tokens[0].length() >= 3) {
            return corpusLower.contains(tokens[0]);
        }
        return false;
    }

    private String clampAnswerForField(Locator field, String label, String answer, CandidateProfile profile) {
        if (answer == null) {
            return "";
        }
        String resolved = answer.trim();
        String lower = label != null ? label.toLowerCase() : "";
        if (lower.contains("(y/n)") || lower.contains("yes/no")) {
            if (resolved.toLowerCase().startsWith("n")) {
                return "No";
            }
            return "Yes";
        }
        if (isNumericInputField(field, label)) {
            resolved = toNumericString(resolved);
            if (isCandidateFresher(profile) && lower.contains("experience")) {
                try {
                    if (Double.parseDouble(resolved) > 1.0) {
                        resolved = "1";
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return resolved;
    }

    private void addHumanInterventionDoubt(String summary, String jobTitle, String company, String jobUrl, String platform) {
        String desc = "Skipped automatic waiting for '" + jobTitle + "' at '" + company + "' (" + platform + ").\n\nReason: "
                + summary + "\n\nYou can review and submit manually from Approvals when ready.";
        jobApplicationService.saveOrUpdate(
                jobUrl, jobTitle, company, platform,
                "Approval Needed", desc,
                null, "HUMAN INTERVENTION: " + summary, "manual_intervention", null
        );
        botLogService.warn("DOUBT", "SKIPPED FOR HUMAN REVIEW: " + jobTitle + " at " + company + " — " + summary);
    }

    public Optional<String> matchVault(String labelText, CandidateProfile profile) {
        if (labelText == null || labelText.isBlank()) {
            return Optional.empty();
        }
        String lower = labelText.toLowerCase().trim();
        String normalizedLabel = lower.replace("*", "").replace("(required)", "").trim();
        if (normalizedLabel.equals("title") || normalizedLabel.equals("salutation")
                || normalizedLabel.equals("prefix") || normalizedLabel.equals("name prefix")
                || normalizedLabel.equals("honorific")) {
            String gender = profile != null && profile.getQaVault() != null && profile.getQaVault().getGender() != null
                    ? profile.getQaVault().getGender().toLowerCase()
                    : "";
            return Optional.of(gender.contains("female") ? "Ms" : "Mr");
        }
        vaultLoop:
        for (VaultRule rule : VAULT_RULES) {
            for (String pattern : rule.patterns()) {
                if (lower.contains(pattern)) {
                    String val = profile != null ? rule.extractor().apply(profile) : null;
                    String resolved = (val != null && !val.isBlank()) ? val : rule.fallback();
                    if (resolved.isBlank()) {
                        break vaultLoop;
                    }
                    if (pattern.contains("notice") && (lower.contains("remaining days") || lower.contains("in days"))) {
                        return Optional.of(toNumericString(resolved));
                    }
                    return Optional.of(resolved);
                }
            }
        }
        if (resumeParserService != null) {
            if (lower.contains("linkedin") || lower.contains("linked in")) {
                String resumeLinkedin = resumeParserService.extractLinkedinFromResume();
                if (!resumeLinkedin.isBlank()) {
                    return Optional.of(resumeLinkedin);
                }
            }
            if (lower.contains("github")) {
                String resumeGithub = resumeParserService.extractGithubFromResume();
                if (!resumeGithub.isBlank()) {
                    return Optional.of(resumeGithub);
                }
            }
            if (lower.contains("portfolio") || lower.contains("website") || lower.contains("personal site")) {
                String resumePortfolio = resumeParserService.extractPortfolioFromResume();
                if (!resumePortfolio.isBlank()) {
                    return Optional.of(resumePortfolio);
                }
            }
            if (lower.contains("email") || lower.contains("e-mail") || lower.contains("mail address")) {
                String resumeEmail = resumeParserService.extractEmailFromResume();
                if (!resumeEmail.isBlank()) {
                    return Optional.of(resumeEmail);
                }
            }
            if (lower.contains("phone") || lower.contains("mobile") || lower.contains("contact number") || lower.contains("cell")) {
                String resumePhone = resumeParserService.extractPhoneFromResume();
                if (!resumePhone.isBlank()) {
                    return Optional.of(resumePhone);
                }
            }
        }
        if (resumeParserService != null
                && !lower.contains("ctc")
                && !lower.contains("salary")
                && (lower.contains("current city")
                || lower.contains("current location")
                || lower.contains("your location")
                || lower.contains("home city")
                || lower.contains("city of residence")
                || lower.contains("where are you located")
                || lower.equals("city")
                || lower.startsWith("city*")
                || lower.contains("preferred location")
                || lower.contains("preferred work location")
                || lower.contains("preferred city"))) {
            String resumeCity = resumeParserService.extractCandidateCityFromResume();
            if (resumeCity != null && !resumeCity.isBlank()) {
                return Optional.of(resumeCity);
            }
        }
        return Optional.empty();
    }

    private void waitForStepTransition(Page page, String beforeSig) {
        for (int i = 0; i < 6; i++) {
            try {
                Thread.sleep(650);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            if (page == null || page.isClosed() || isApplicationConfirmed(page)) {
                return;
            }
            String currentSig = extractStepSignature(page, resolveFormScope(page));
            if (i >= 2 && !currentSig.isBlank() && !currentSig.equals(beforeSig)) {
                return;
            }
        }
    }

    private static boolean isNumericInputField(Locator field, String label) {
        try {
            String type = field.getAttribute("type");
            if ("number".equalsIgnoreCase(type)) {
                return true;
            }
        } catch (Exception ignored) {
        }
        if (label == null) {
            return false;
        }
        String lower = label.toLowerCase();
        return lower.contains("how many years")
                || lower.contains("years of experience")
                || lower.contains("total experience")
                || lower.contains("notice period in days")
                || lower.contains("remaining days")
                || lower.contains("(in days)")
                || lower.contains("(days)")
                || lower.contains("whole number")
                || lower.contains("numeric");
    }

    private static boolean isImmediateNotice(CandidateProfile p) {
        if (p == null || p.getQaVault() == null || p.getQaVault().getNoticePeriod() == null) {
            return true;
        }
        return p.getQaVault().getNoticePeriod().trim().toLowerCase().contains("immediate");
    }

    private boolean isRadioGroupAlreadyChecked(Locator group) {
        try {
            if (group.locator("input[type='radio']:checked, input[type='checkbox']:checked").count() > 0) {
                return true;
            }
            if (group.locator("[role='radio'][aria-checked='true'], [role='checkbox'][aria-checked='true']").count() > 0) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private List<Locator> resolveGroupOptions(Locator group) {
        try {
            Locator roleOpts = group.locator("[role='radio'], [role='checkbox']");
            if (roleOpts.count() > 0) {
                return roleOpts.all();
            }
        } catch (Exception ignored) {
        }
        try {
            return group.locator("input[type='radio'], input[type='checkbox']").all();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private String extractOptionLabel(Locator opt, Page page) {
        try {
            String role = opt.getAttribute("role");
            if ("radio".equalsIgnoreCase(role) || "checkbox".equalsIgnoreCase(role)) {
                String txt = opt.innerText();
                if (txt != null && !txt.isBlank()) {
                    return txt.replaceAll("\\s+", " ").trim();
                }
            }
            String id = opt.getAttribute("id");
            if (id != null && !id.isBlank()) {
                Locator lbl = page.locator("label[for='" + id + "']");
                if (lbl.count() > 0) {
                    String txt = lbl.first().innerText();
                    if (txt != null && !txt.isBlank()) {
                        return txt.replaceAll("\\s+", " ").trim();
                    }
                }
            }
            Object closestTxt = opt.evaluate("el => {" +
                    "const roleEl = el.closest('[role=\"radio\"], [role=\"checkbox\"], label');" +
                    "if (roleEl && (roleEl.innerText || '').trim()) return roleEl.innerText;" +
                    "return (el.parentElement && el.parentElement.innerText) ? el.parentElement.innerText : '';" +
                    "}");
            if (closestTxt != null && !closestTxt.toString().isBlank()) {
                return closestTxt.toString().replaceAll("\\s+", " ").trim();
            }
            String aria = opt.getAttribute("aria-label");
            if (aria != null && !aria.isBlank()) {
                return aria.trim();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private enum RadioOutcome {
        FILLED, DOUBT, SKIPPED
    }

    private RadioOutcome tryFillRadioGroup(
            Locator group,
            Page page,
            CandidateProfile profile,
            String jobTitle,
            String company,
            String jobUrl,
            String platform,
            String pageContext,
            boolean explicitRequiredOnly,
            boolean recoveryMode,
            java.util.Set<String> handledQuestions) {
        try {
            if (isRadioGroupAlreadyChecked(group)) {
                return RadioOutcome.SKIPPED;
            }

            List<Locator> options = resolveGroupOptions(group);
            if (options.isEmpty()) {
                return RadioOutcome.SKIPPED;
            }

            List<String> optionLabels = new ArrayList<>();
            for (Locator opt : options) {
                String optLabel = extractOptionLabel(opt, page);
                optionLabels.add(optLabel.isBlank() ? "Unknown" : optLabel);
            }

            String question = extractGroupQuestion(group, page, options, optionLabels);
            if (!question.isBlank() && isNonQuestionSubmitSection(question, optionLabels)) {
                return RadioOutcome.SKIPPED;
            }
            if (question.isBlank()) {
                if (!recoveryMode) {
                    return RadioOutcome.SKIPPED;
                }
                question = "Select valid option";
            }

            String normKey = question.toLowerCase(java.util.Locale.ROOT)
                    .replaceAll("\\s+", " ")
                    .trim() + "|" + options.size();
            if (handledQuestions != null && !handledQuestions.add(normKey)) {
                return RadioOutcome.SKIPPED;
            }

            boolean required = isRequiredField(group, question) || isGroupRequiredError(group);
            if (explicitRequiredOnly && !recoveryMode && !required) {
                return RadioOutcome.SKIPPED;
            }

            Optional<String> vaultAnswer = matchVault(question, profile);
            if (vaultAnswer.isPresent()
                    && trySelectMatchingOption(options, optionLabels, vaultAnswer.get(), question)) {
                return RadioOutcome.FILLED;
            }

            String joinedLabels = String.join(", ", optionLabels.subList(0, Math.min(optionLabels.size(), 10)));
            Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(
                    question + " Options: [" + joinedLabels + "]. Choose ONLY the best option for this candidate and job.",
                    jobTitle, company, pageContext);
            if (aiAnswer.isPresent()
                    && trySelectMatchingOption(options, optionLabels, aiAnswer.get(), question)) {
                return RadioOutcome.FILLED;
            }

            if (!recoveryMode && required) {
                addFormDoubt(question, jobTitle, company, jobUrl, platform);
                return RadioOutcome.DOUBT;
            }
        } catch (Exception ignored) {
        }
        return RadioOutcome.SKIPPED;
    }

    private List<Locator> collectUngroupedRadioGroups(Page page, Locator scope) {
        List<Locator> fallbackGroups = new ArrayList<>();
        try {
            List<Locator> radios = queryInScope(page, scope, "input[type='radio'], [role='radio']").all();
            java.util.Set<String> seenKeys = new java.util.HashSet<>();
            for (Locator radio : radios) {
                try {
                    Object keyObj = radio.evaluate("el => {" +
                            "const style = window.getComputedStyle ? window.getComputedStyle(el) : null;" +
                            "if (style && (style.display === 'none' || style.visibility === 'hidden')) return 'SKIP';" +
                            "if (el.closest('[aria-hidden=\"true\"], [hidden]')) return 'SKIP';" +
                            "if (el.checked || el.getAttribute('aria-checked') === 'true') return 'CHECKED';" +
                            "const name = el.getAttribute('name') || '';" +
                            "const root = el.closest('form, [role=\"dialog\"], dialog') || document;" +
                            "if (name) {" +
                            "  const sameName = [];" +
                            "  for (const r of root.querySelectorAll('input[type=\"radio\"], [role=\"radio\"]')) {" +
                            "    if (r.getAttribute('name') === name) {" +
                            "      if (r.checked || r.getAttribute('aria-checked') === 'true') return 'CHECKED';" +
                            "      sameName.push(r);" +
                            "    }" +
                            "  }" +
                            "  if (sameName.length >= 1) {" +
                            "    let cur = el.parentElement;" +
                            "    for (let d = 0; d < 5 && cur; d++) {" +
                            "      const tag = (cur.tagName || '').toUpperCase();" +
                            "      if (tag === 'FORM' || tag === 'DIALOG' || cur.getAttribute('role') === 'dialog' || cur === root) break;" +
                            "      if (sameName.every(r => cur.contains(r))) {" +
                            "        if (!cur.dataset.aaRadioKey) cur.dataset.aaRadioKey = 'aa-rg-' + Math.random().toString(36).slice(2, 9);" +
                            "        return cur.dataset.aaRadioKey;" +
                            "      }" +
                            "      cur = cur.parentElement;" +
                            "    }" +
                            "  }" +
                            "}" +
                            "let cur = el.parentElement;" +
                            "for (let d = 0; d < 4 && cur; d++) {" +
                            "  const tag = (cur.tagName || '').toUpperCase();" +
                            "  if (tag === 'FORM' || tag === 'DIALOG' || cur.getAttribute('role') === 'dialog' || cur === root) break;" +
                            "  const sibs = cur.querySelectorAll('input[type=\"radio\"], [role=\"radio\"]');" +
                            "  if (sibs.length >= 2 && sibs.length <= 12) {" +
                            "    for (const r of sibs) { if (r.checked || r.getAttribute('aria-checked') === 'true') return 'CHECKED'; }" +
                            "    if (!cur.dataset.aaRadioKey) cur.dataset.aaRadioKey = 'aa-rg-' + Math.random().toString(36).slice(2, 9);" +
                            "    return cur.dataset.aaRadioKey;" +
                            "  }" +
                            "  cur = cur.parentElement;" +
                            "}" +
                            "return 'SKIP';" +
                            "}");
                    if (keyObj == null) {
                        continue;
                    }
                    String key = keyObj.toString();
                    if ("SKIP".equals(key) || "CHECKED".equals(key) || !seenKeys.add(key)) {
                        continue;
                    }
                    fallbackGroups.add(queryInScope(page, scope, "[data-aa-radio-key='" + key + "']").first());
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return fallbackGroups;
    }

    private String extractGroupQuestion(Locator group, Page page, List<Locator> options, List<String> optionLabels) {
        try {
            String groupAria = group.getAttribute("aria-label");
            if (groupAria != null && groupAria.trim().length() > 2) {
                return groupAria.trim();
            }
            String labelledBy = group.getAttribute("aria-labelledby");
            if (labelledBy != null && !labelledBy.isBlank()) {
                Locator lEl = page.locator("#" + labelledBy.trim().split("\\s+")[0]);
                if (lEl.count() > 0) {
                    String txt = lEl.first().innerText().trim();
                    if (!txt.isBlank()) {
                        return txt;
                    }
                }
            }
            Locator legend = group.locator("legend, span[class*='label']");
            if (legend.count() > 0) {
                String txt = legend.first().innerText().trim();
                if (!txt.isBlank() && optionLabels.stream().noneMatch(o -> o.equalsIgnoreCase(txt))) {
                    return txt;
                }
            }
            for (Locator opt : options) {
                String optAria = opt.getAttribute("aria-label");
                if (optAria != null && optAria.trim().length() > 2
                        && optionLabels.stream().noneMatch(o -> o.equalsIgnoreCase(optAria.trim()))) {
                    return optAria.trim();
                }
            }
            Locator firstLabel = group.locator("label");
            if (firstLabel.count() > 0) {
                String txt = firstLabel.first().innerText().trim();
                if (!txt.isBlank() && (txt.endsWith("*") || txt.endsWith("?")
                        || optionLabels.stream().noneMatch(o -> o.equalsIgnoreCase(txt)))) {
                    return txt;
                }
            }
            Object prevText = group.evaluate("(el, optsStr) => {" +
                    "const optLabels = new Set();" +
                    "(optsStr || '').split('|||').forEach(s => {" +
                    "  const full = s.trim().toLowerCase();" +
                    "  if (full) optLabels.add(full);" +
                    "  s.split(/\\r?\\n/).forEach(part => { const p = part.trim().toLowerCase(); if (p) optLabels.add(p); });" +
                    "});" +
                    "const isNoise = line => {" +
                    "  const l = line.toLowerCase().trim();" +
                    "  if (!l || l.length < 2 || optLabels.has(l)) return true;" +
                    "  return l === '*' || l === 'required' || l === '(required)'" +
                    "    || l.startsWith('this field is required')" +
                    "    || l.startsWith('please make a selection')" +
                    "    || l.startsWith('please select an option')" +
                    "    || l.startsWith('select an option')" +
                    "    || l.startsWith('answer this question')" +
                    "    || l.startsWith('fields marked with')" +
                    "    || l === 'additional' || l === 'additional questions' || l === 'screening questions';" +
                    "};" +
                    "const pickQuestion = txt => {" +
                    "  if (!txt) return '';" +
                    "  const lines = txt.split(/\\r?\\n/).map(s => s.trim()).filter(l => !isNoise(l));" +
                    "  if (!lines.length) return '';" +
                    "  for (let i = lines.length - 1; i >= 0; i--) {" +
                    "    if (lines[i].includes('?') || lines[i].includes('*')) return lines[i];" +
                    "  }" +
                    "  return lines[lines.length - 1];" +
                    "};" +
                    "const ownQ = pickQuestion(el.innerText || '');" +
                    "if (ownQ) return ownQ;" +
                    "let cur = el;" +
                    "for (let depth = 0; depth < 5 && cur; depth++) {" +
                    "  const tag = (cur.tagName || '').toUpperCase();" +
                    "  const role = (cur.getAttribute && cur.getAttribute('role')) || '';" +
                    "  if (tag === 'FORM' || tag === 'DIALOG' || role === 'dialog' || tag === 'BODY') break;" +
                    "  if (depth > 0 && cur.querySelectorAll && cur.querySelectorAll('fieldset, [role=\"radiogroup\"]').length > 1) break;" +
                    "  let sib = cur.previousElementSibling;" +
                    "  while (sib) {" +
                    "    const sibText = (sib.innerText || '').trim();" +
                    "    if (sibText) {" +
                    "      const hasInputs = sib.querySelector && sib.querySelector('input, select, textarea, [role=\"radiogroup\"], [role=\"radio\"], fieldset');" +
                    "      if (!hasInputs) { const q = pickQuestion(sibText); if (q) return q; }" +
                    "      break;" +
                    "    }" +
                    "    sib = sib.previousElementSibling;" +
                    "  }" +
                    "  const parent = cur.parentElement;" +
                    "  if (!parent) break;" +
                    "  const pTag = (parent.tagName || '').toUpperCase();" +
                    "  const pRole = (parent.getAttribute && parent.getAttribute('role')) || '';" +
                    "  if (pTag === 'FORM' || pTag === 'DIALOG' || pRole === 'dialog' || pTag === 'BODY') break;" +
                    "  if (parent.querySelectorAll && parent.querySelectorAll('fieldset, [role=\"radiogroup\"]').length > 1) break;" +
                    "  const rawP = parent.innerText || '';" +
                    "  const ownT = cur.innerText || '';" +
                    "  const stripped = (ownT && rawP.includes(ownT)) ? rawP.substring(0, rawP.indexOf(ownT)) : rawP.replace(ownT, '');" +
                    "  const q = pickQuestion(stripped);" +
                    "  if (q) return q;" +
                    "  cur = parent;" +
                    "}" +
                    "return '';" +
                    "}", String.join("|||", optionLabels));
            if (prevText != null && !prevText.toString().isBlank()) {
                return prevText.toString().replaceAll("\\s+", " ").trim();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private boolean isGroupRequiredError(Locator group) {
        try {
            Object txt = group.evaluate("el => {" +
                    "let out = el.innerText || '';" +
                    "let cur = el.parentElement;" +
                    "for (let i = 0; i < 3 && cur; i++) {" +
                    "  const tag = (cur.tagName || '').toUpperCase();" +
                    "  if (tag === 'FORM' || tag === 'DIALOG' || cur.getAttribute('role') === 'dialog' || cur.querySelectorAll('fieldset, [role=\"radiogroup\"]').length > 1) break;" +
                    "  out = cur.innerText || out;" +
                    "  cur = cur.parentElement;" +
                    "}" +
                    "return out.toLowerCase();" +
                    "}");
            if (txt == null) {
                return false;
            }
            String lower = txt.toString();
            return lower.contains("this field is required")
                    || lower.contains("please make a selection")
                    || lower.contains("please select an option")
                    || lower.contains("answer this question")
                    || lower.contains("*");
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean trySelectMatchingOption(List<Locator> options, List<String> optionLabels, String desired, String question) {
        int bestIdx = findBestOptionIndex(optionLabels, desired);
        if (bestIdx >= 0) {
            selectRadioOrCheckbox(options.get(bestIdx));
            botLogService.info("AUTOFILL", "Selected '" + optionLabels.get(bestIdx) + "' for '" + question + "'");
            return true;
        }
        return false;
    }

    static int findBestOptionIndex(List<String> optionLabels, String desired) {
        if (optionLabels == null || optionLabels.isEmpty() || desired == null || desired.isBlank()) {
            return -1;
        }
        String dLower = desired.toLowerCase().trim();
        // Pass 1: exact case-insensitive match
        for (int i = 0; i < optionLabels.size(); i++) {
            if (optionLabels.get(i).trim().equalsIgnoreCase(dLower)) {
                return i;
            }
        }
        // Pass 2: direct substring / word match before approximate synonym fallback
        for (int i = 0; i < optionLabels.size(); i++) {
            if (matchesDirectOption(optionLabels.get(i), desired)) {
                return i;
            }
        }
        // Pass 3: semantic / numeric approximate fallback (e.g. "Immediate" -> "Less than 30 days")
        for (int i = 0; i < optionLabels.size(); i++) {
            if (matchesOption(optionLabels.get(i), desired)) {
                return i;
            }
        }
        return -1;
    }

    private String extractStepSignature(Page page, Locator scope) {
        try {
            Locator target = scope != null ? scope : page.locator("body");
            if (target.count() == 0) {
                return "";
            }
            String txt = target.first().innerText();
            if (txt == null) {
                return "";
            }
            String collapsed = txt.replaceAll("\\s+", " ").trim();
            return collapsed.length() > 260 ? collapsed.substring(0, 260) : collapsed;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static boolean isCandidateFresher(CandidateProfile p) {
        if (p == null || p.getQaVault() == null) {
            return true;
        }
        String exp = p.getQaVault().getExperienceYears();
        return exp == null || exp.isBlank() || "0".equals(exp.trim()) || "0.0".equals(exp.trim())
                || exp.toLowerCase().contains("fresher");
    }

    private static boolean matchesDirectOption(String optionText, String desiredValue) {
        if (optionText == null || desiredValue == null) {
            return false;
        }
        String opt = optionText.toLowerCase().trim();
        String desired = desiredValue.toLowerCase().trim();
        if (opt.isBlank() || desired.isBlank()) {
            return false;
        }
        if (opt.equals(desired)) {
            return true;
        }
        if ("yes".equals(desired) || "no".equals(desired)) {
            return opt.matches(".*\\b" + desired + "\\b.*");
        }
        if (desired.matches("\\d+")) {
            return opt.matches(".*\\b" + java.util.regex.Pattern.quote(desired) + "\\b.*");
        }
        if ("immediate".equals(desired)) {
            return opt.contains("immediate") || opt.matches(".*\\b0\\s*days?\\b.*");
        }
        return opt.contains(desired) || desired.contains(opt);
    }

    static boolean matchesOption(String optionText, String desiredValue) {
        if (matchesDirectOption(optionText, desiredValue)) {
            return true;
        }
        if (optionText == null || desiredValue == null) {
            return false;
        }
        String opt = optionText.toLowerCase().trim();
        String desired = desiredValue.toLowerCase().trim();
        if (opt.isBlank() || desired.isBlank()) {
            return false;
        }
        if ("0".equals(desired)) {
            return opt.contains("fresher")
                    || opt.contains("entry")
                    || opt.contains("no experience")
                    || opt.contains("less than 1")
                    || opt.contains("< 1")
                    || opt.contains("<1")
                    || opt.matches(".*\\b0\\s*[-to]+\\s*1\\b.*")
                    || opt.matches(".*\\b0\\b.*");
        }
        if ("immediate".equals(desired)) {
            return opt.contains("now")
                    || opt.contains("less than 15")
                    || opt.contains("within 15")
                    || opt.contains("less than 30")
                    || opt.contains("within 30")
                    || opt.contains("0-15");
        }
        return false;
    }

    private String extractPageContext(Page page) {
        try {
            if (page == null || page.isClosed()) {
                return "";
            }
            Locator jobDesc = page.locator(".jobs-description, [class*='description'], main:visible");
            String txt = jobDesc.count() > 0 ? jobDesc.first().innerText() : page.innerText("body");
            if (txt == null || txt.isBlank()) {
                return "";
            }
            String collapsed = txt.replaceAll("\\s+", " ").trim();
            return collapsed.length() > 1800 ? collapsed.substring(0, 1800) : collapsed;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String extractFirstName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "";
        }
        String[] parts = fullName.trim().split("\\s+");
        return parts[0];
    }

    private static String extractLastName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "";
        }
        String[] parts = fullName.trim().split("\\s+", 2);
        return parts.length > 1 ? parts[1].trim() : parts[0];
    }

    private static String toNumericString(String raw) {
        if (raw == null || raw.isBlank()) {
            return "0";
        }
        String trimmed = raw.trim();
        if (trimmed.matches("-?\\d+(\\.\\d+)?")) {
            return trimmed;
        }
        String lower = trimmed.toLowerCase();
        if (lower.contains("immediate") || lower.contains("now") || lower.contains("none") || lower.contains("nil")) {
            return "0";
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(trimmed);
        if (m.find()) {
            String num = m.group(1);
            if (lower.contains("month")) {
                try {
                    return String.valueOf((int) Math.round(Double.parseDouble(num) * 30));
                } catch (NumberFormatException ignored) {
                }
            }
            if (lower.contains("week")) {
                try {
                    return String.valueOf((int) Math.round(Double.parseDouble(num) * 7));
                } catch (NumberFormatException ignored) {
                }
            }
            return num;
        }
        return "0";
    }

    private boolean recoverInvalidNumericFields(Page page) {
        try {
            Locator activeScope = resolveFormScope(page);
            Locator inputs = queryInScope(page, activeScope,
                    "input:visible:not([type='radio']):not([type='checkbox']):not([type='hidden']):not([type='file'])");
            boolean fixedAny = false;
            for (Locator input : inputs.all()) {
                try {
                    Object hasError = input.evaluate("el => {" +
                            "if (el.getAttribute('aria-invalid') === 'true') return true;" +
                            "const descId = el.getAttribute('aria-describedby');" +
                            "if (descId) {" +
                            "  const descEl = document.getElementById(descId);" +
                            "  if (descEl && /invalid|valid number|whole number|decimal|numeric/i.test(descEl.innerText || '')) return true;" +
                            "}" +
                            "const parent = el.closest('div, fieldset') || el.parentElement;" +
                            "return Boolean(parent && /invalid input|valid number|whole number|decimal/i.test(parent.innerText || ''));" +
                            "}");
                    if (!Boolean.TRUE.equals(hasError)) {
                        continue;
                    }
                    String current = input.inputValue();
                    if (current == null || current.isBlank() || current.trim().matches("-?\\d+(\\.\\d+)?")) {
                        continue;
                    }
                    String coerced = toNumericString(current);
                    input.fill(coerced);
                    botLogService.info("AUTOFILL", "Coerced field value '" + current + "' -> '" + coerced + "' after numeric validation prompt.");
                    fixedAny = true;
                } catch (Exception ignored) {
                }
            }
            return fixedAny;
        } catch (Exception ignored) {
            return false;
        }
    }

    private String getFieldLabel(Locator field, Page page) {
        try {
            String aria = field.getAttribute("aria-label");
            if (aria != null && aria.trim().length() > 2) {
                return aria.trim();
            }
            String labelledBy = field.getAttribute("aria-labelledby");
            if (labelledBy != null && !labelledBy.isBlank()) {
                StringBuilder combined = new StringBuilder();
                for (String idToken : labelledBy.trim().split("\\s+")) {
                    try {
                        Locator lEl = page.locator("#" + idToken);
                        if (lEl.count() > 0) {
                            String t = lEl.first().innerText();
                            if (t != null && !t.isBlank()) {
                                if (!combined.isEmpty()) combined.append(" ");
                                combined.append(t.trim());
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (combined.length() > 2) {
                    return combined.toString().replaceAll("\\s+", " ").trim();
                }
            }
            String fieldId = field.getAttribute("id");
            if (fieldId != null && !fieldId.isBlank()) {
                Locator labelEl = page.locator("label[for='" + fieldId + "']");
                if (labelEl.count() > 0) {
                    String txt = labelEl.first().innerText();
                    if (txt != null && !txt.isBlank()) {
                        return txt.replaceAll("\\s+", " ").trim();
                    }
                }
            }
            Object domLabel = field.evaluate("el => {" +
                    "const lbl = el.closest('label');" +
                    "if (lbl && (lbl.innerText || '').trim()) return lbl.innerText;" +
                    "const box = el.closest('[class*=\"Question\"], .ia-Questions-item, .fb-dash-form-element, [data-test-form-element]');" +
                    "if (box) {" +
                    "  const qEl = box.querySelector('label, legend, [class*=\"question-text\"], [id*=\"label\"], h3, h4, span');" +
                    "  if (qEl && (qEl.innerText || '').trim()) return qEl.innerText;" +
                    "}" +
                    "return '';" +
                    "}");
            if (domLabel != null && !domLabel.toString().isBlank()) {
                String cleaned = domLabel.toString().replaceAll("\\s+", " ").trim();
                if (cleaned.length() > 2) {
                    return cleaned;
                }
            }
            String placeholder = field.getAttribute("placeholder");
            if (placeholder != null && placeholder.trim().length() > 2) {
                return placeholder.trim();
            }
            String name = field.getAttribute("name");
            if (name != null && !name.isBlank()) {
                String cleaned = name.replace("_", " ").replace("-", " ").trim();
                if (cleaned.length() > 2) {
                    return cleaned;
                }
            }
            String title = field.getAttribute("title");
            if (title != null && title.trim().length() > 2) {
                return title.trim();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private void addFormDoubt(String question, String jobTitle, String company, String jobUrl, String platform) {
        String desc = "The application form for '" + jobTitle + "' at '" + company
                + "' asked a question the bot could not answer automatically.\n\nQuestion: "
                + question + "\n\nPlease answer this in the portal window, then approve the job from the Doubt Queue to continue.";
        jobApplicationService.saveOrUpdate(
                jobUrl, jobTitle, company, platform,
                "Approval Needed", desc,
                null, "FORM QUESTION: " + question, "form_question", null
        );
        botLogService.warn("DOUBT", "FORM DOUBT: Cannot auto-answer '" + question + "' for " + jobTitle + " at " + company);
    }
}
