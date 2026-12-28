package com.autoapply.automation;

import com.autoapply.ai.AiFormAnswerService;
import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.service.BotLogService;
import com.autoapply.service.ConfigurationService;
import com.autoapply.service.JobApplicationService;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.SelectOption;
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
            new VaultRule(List.of("full name", "your name", "candidate name", "applicant name", "first name", "last name"),
                    CandidateProfile::getFullName, ""),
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
            new VaultRule(List.of("experience", "years of experience", "total experience", "work experience", "exp in years"),
                    p -> p.getQaVault().getExperienceYears(), "1"),
            new VaultRule(List.of("notice period", "notice_period", "joining time"),
                    p -> p.getQaVault().getNoticePeriod(), "Immediate"),
            new VaultRule(List.of("current ctc", "current salary", "current compensation", "present ctc", "present salary"),
                    p -> p.getQaVault().getCurrentCtc(), "0"),
            new VaultRule(List.of("expected ctc", "expected salary", "expected compensation", "desired salary", "desired ctc"),
                    p -> p.getQaVault().getExpectedCtc(), "Negotiable"),
            new VaultRule(List.of("gender", "sex"),
                    p -> p.getQaVault().getGender(), "Decline to state"),
            new VaultRule(List.of("relocat", "willing to relocate", "open to relocation"),
                    p -> p.getQaVault().getWillingToRelocate(), "Yes"),
            new VaultRule(List.of("require sponsorship", "need sponsorship", "visa sponsorship"),
                    p -> p.getQaVault().getRequireSponsorship(), "No"),
            new VaultRule(List.of("work authorization", "authorized to work", "legally authorized", "visa", "sponsorship"),
                    p -> p.getQaVault().getWorkAuthorization(), "Yes")
    );

    private final ConfigurationService configurationService;
    private final AiFormAnswerService aiFormAnswerService;
    private final JobApplicationService jobApplicationService;
    private final BotLogService botLogService;

    public FormAutofillerService(
            ConfigurationService configurationService,
            AiFormAnswerService aiFormAnswerService,
            JobApplicationService jobApplicationService,
            BotLogService botLogService) {
        this.configurationService = configurationService;
        this.aiFormAnswerService = aiFormAnswerService;
        this.jobApplicationService = jobApplicationService;
        this.botLogService = botLogService;
    }

    public int autoFillForm(Page page, String jobTitle, String company, String jobUrl, String platform) {
        botLogService.info("AUTOFILL", "Smart Auto-Filler: Scanning form fields...");
        CandidateProfile profile = configurationService.getOrCreateProfile();
        int filledCount = 0;
        int doubtCount = 0;
        int maxSteps = 5;

        try {
            for (int step = 0; step < maxSteps; step++) {
                // 1. Visible text inputs
                List<Locator> textInputs = page.locator(
                        "input[type='text']:visible, input[type='email']:visible, " +
                                "input[type='tel']:visible, input[type='number']:visible, " +
                                "input[type='url']:visible, input:not([type]):visible"
                ).all();

                for (Locator field : textInputs) {
                    try {
                        String current = field.inputValue();
                        if (current != null && !current.isBlank()) {
                            continue;
                        }
                        String label = getFieldLabel(field, page);
                        if (label.isBlank()) {
                            continue;
                        }

                        Optional<String> vaultAnswer = matchVault(label, profile);
                        if (vaultAnswer.isPresent()) {
                            field.fill(vaultAnswer.get());
                            botLogService.info("AUTOFILL", "Auto-filled '" + label + "' from QA Vault");
                            filledCount++;
                            continue;
                        }

                        Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(label, jobTitle, company);
                        if (aiAnswer.isPresent()) {
                            field.fill(aiAnswer.get());
                            botLogService.info("AUTOFILL", "AI-filled '" + label + "' -> '" + aiAnswer.get() + "'");
                            filledCount++;
                            continue;
                        }

                        addFormDoubt(label, jobTitle, company, jobUrl, platform);
                        doubtCount++;
                    } catch (Exception ignored) {
                    }
                }

                // 2. Visible textareas
                List<Locator> textareas = page.locator("textarea:visible").all();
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

                        Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(label, jobTitle, company);
                        if (aiAnswer.isPresent()) {
                            ta.fill(aiAnswer.get());
                            botLogService.info("AUTOFILL", "AI-filled textarea '" + label + "'");
                            filledCount++;
                        } else {
                            addFormDoubt(label, jobTitle, company, jobUrl, platform);
                            doubtCount++;
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 3. Visible selects
                List<Locator> selects = page.locator("select:visible").all();
                for (Locator sel : selects) {
                    try {
                        String label = getFieldLabel(sel, page);
                        if (label.isBlank()) {
                            continue;
                        }
                        List<String> optionTexts = new ArrayList<>();
                        for (Locator opt : sel.locator("option").all()) {
                            String txt = opt.innerText();
                            String val = opt.getAttribute("value");
                            if (val != null && !val.isBlank() && txt != null && !txt.isBlank()) {
                                optionTexts.add(txt.trim());
                            }
                        }
                        if (optionTexts.isEmpty()) {
                            continue;
                        }

                        Optional<String> vaultAnswer = matchVault(label, profile);
                        if (vaultAnswer.isPresent()) {
                            String vLower = vaultAnswer.get().toLowerCase();
                            for (String optText : optionTexts) {
                                if (optText.toLowerCase().contains(vLower) || vLower.contains(optText.toLowerCase())) {
                                    sel.selectOption(new SelectOption().setLabel(optText));
                                    botLogService.info("AUTOFILL", "Auto-selected '" + optText + "' for '" + label + "'");
                                    filledCount++;
                                    break;
                                }
                            }
                            continue;
                        }

                        String optionsCsv = String.join(", ", optionTexts.subList(0, Math.min(optionTexts.size(), 15)));
                        Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(
                                "For the dropdown question '" + label + "', which option should I select? Options: [" + optionsCsv + "]. Reply with ONLY the exact option text.",
                                jobTitle, company);
                        if (aiAnswer.isPresent()) {
                            String aLower = aiAnswer.get().toLowerCase();
                            for (String optText : optionTexts) {
                                if (optText.toLowerCase().contains(aLower) || aLower.contains(optText.toLowerCase())) {
                                    sel.selectOption(new SelectOption().setLabel(optText));
                                    botLogService.info("AUTOFILL", "AI-selected '" + optText + "' for '" + label + "'");
                                    filledCount++;
                                    break;
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 4. Radio groups & checkboxes
                List<Locator> radioGroups = page.locator("fieldset:visible, div[role='radiogroup']:visible, div[role='group']:visible").all();
                for (Locator group : radioGroups) {
                    try {
                        Locator legend = group.locator("legend, label, span[class*='label']");
                        if (legend.count() == 0) {
                            continue;
                        }
                        String question = legend.first().innerText().trim();
                        if (question.isBlank()) {
                            continue;
                        }

                        List<Locator> options = group.locator("input[type='radio'], input[type='checkbox']").all();
                        if (options.isEmpty()) {
                            continue;
                        }

                        List<String> optionLabels = new ArrayList<>();
                        for (Locator opt : options) {
                            String optLabel = getFieldLabel(opt, page);
                            if (optLabel.isBlank()) {
                                try {
                                    optLabel = opt.locator("xpath=..").innerText().trim();
                                } catch (Exception ignored) {
                                }
                            }
                            optionLabels.add(optLabel.isBlank() ? "Unknown" : optLabel);
                        }

                        Optional<String> vaultAnswer = matchVault(question, profile);
                        if (vaultAnswer.isPresent()) {
                            String vLower = vaultAnswer.get().toLowerCase();
                            for (int i = 0; i < optionLabels.size(); i++) {
                                String lbl = optionLabels.get(i).toLowerCase();
                                if (lbl.contains(vLower) || vLower.contains(lbl)) {
                                    options.get(i).click();
                                    filledCount++;
                                    break;
                                }
                            }
                            continue;
                        }

                        String joinedLabels = String.join(", ", optionLabels.subList(0, Math.min(optionLabels.size(), 10)));
                        Optional<String> aiAnswer = aiFormAnswerService.answerFormQuestion(
                                question + " Options: [" + joinedLabels + "]", jobTitle, company);
                        if (aiAnswer.isPresent()) {
                            String aLower = aiAnswer.get().toLowerCase();
                            for (int i = 0; i < optionLabels.size(); i++) {
                                String lbl = optionLabels.get(i).toLowerCase();
                                if (lbl.contains(aLower) || aLower.contains(lbl)) {
                                    options.get(i).click();
                                    filledCount++;
                                    break;
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }

                // 5. Resume PDF upload
                String resumePathStr = profile.getResumePath();
                if (resumePathStr != null && !resumePathStr.isBlank()) {
                    Path resumePath = Paths.get(resumePathStr);
                    if (Files.exists(resumePath)) {
                        for (Locator fi : page.locator("input[type='file']:visible").all()) {
                            try {
                                fi.setInputFiles(resumePath);
                                botLogService.info("AUTOFILL", "Uploaded resume: " + resumePath.getFileName());
                                filledCount++;
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }

                // 6. Multi-step Next / Submit handling
                Locator submitBtn = page.locator(
                        "button:has-text('Submit application'), button:has-text('Submit'), " +
                                "button[aria-label='Submit application'], button:has-text('Send application')");
                Locator nextBtn = page.locator(
                        "button:has-text('Next'), button:has-text('Continue'), " +
                                "button[aria-label='Continue to next step'], button[aria-label='Next']");

                if (submitBtn.count() > 0) {
                    if (doubtCount == 0) {
                        botLogService.info("AUTOFILL", "All fields answered! Submitting application...");
                        try {
                            submitBtn.first().click();
                            PlaywrightBrowserManager.sleepSeconds(3);
                        } catch (Exception e) {
                            botLogService.warn("AUTOFILL", "Submit click notice: " + e.getMessage());
                        }
                    } else {
                        botLogService.warn("AUTOFILL", doubtCount + " question(s) need manual input in browser or Doubt Queue.");
                    }
                    break;
                } else if (nextBtn.count() > 0) {
                    botLogService.info("AUTOFILL", "Multi-step form: Clicking Next (step " + (step + 1) + ")...");
                    try {
                        nextBtn.first().click();
                        PlaywrightBrowserManager.sleepSeconds(2);
                    } catch (Exception e) {
                        break;
                    }
                } else {
                    break;
                }
            }
            botLogService.info("AUTOFILL", "Smart Auto-Filler complete: " + filledCount + " filled, " + doubtCount + " doubts.");
        } catch (Exception e) {
            botLogService.error("AUTOFILL", "Critical error during form auto-fill: " + e.getMessage());
        }
        return doubtCount;
    }

    public Optional<String> matchVault(String labelText, CandidateProfile profile) {
        if (labelText == null || labelText.isBlank()) {
            return Optional.empty();
        }
        String lower = labelText.toLowerCase().trim();
        for (VaultRule rule : VAULT_RULES) {
            for (String pattern : rule.patterns()) {
                if (lower.contains(pattern)) {
                    String val = rule.extractor().apply(profile);
                    String resolved = (val != null && !val.isBlank()) ? val : rule.fallback();
                    return resolved.isBlank() ? Optional.empty() : Optional.of(resolved);
                }
            }
        }
        return Optional.empty();
    }

    private String getFieldLabel(Locator field, Page page) {
        try {
            String aria = field.getAttribute("aria-label");
            if (aria != null && aria.trim().length() > 2) {
                return aria.trim();
            }
            String placeholder = field.getAttribute("placeholder");
            if (placeholder != null && placeholder.trim().length() > 2) {
                return placeholder.trim();
            }
            String fieldId = field.getAttribute("id");
            if (fieldId != null && !fieldId.isBlank()) {
                Locator labelEl = page.locator("label[for='" + fieldId + "']");
                if (labelEl.count() > 0) {
                    String txt = labelEl.first().innerText();
                    if (txt != null && !txt.isBlank()) {
                        return txt.trim();
                    }
                }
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
