package com.jobpilot.service;

import com.jobpilot.domain.mysql.entity.RecruiterContact;
import com.jobpilot.domain.mysql.repository.RecruiterContactRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts recruiter emails, phone/WhatsApp numbers, and HR names from job postings,
 * then persists deduplicated CRM records into MySQL.
 */
@Service
public class ContactExtractorService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?:(?:\\+?\\d{1,3}[\\s-]?)?\\(?\\d{3,5}\\)?[\\s-]?\\d{3,5}[\\s-]?\\d{3,5})");
    private static final Pattern KEYWORD_PHONE_PATTERN = Pattern.compile(
            "(?:hr|recruiter|contact|call|whatsapp|ph|phone|mobile|reach us at|connect with)[\\s:\\-]*([+\\d\\s\\-()]{10,18})",
            Pattern.CASE_INSENSITIVE);
    private static final List<Pattern> HR_NAME_PATTERNS = List.of(
            Pattern.compile("(?:hr|recruiter|hiring manager|contact person)[\\s:\\-]*([A-Z][a-z]+(?:\\s+[A-Z][a-z]+){1,2})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("reach out to\\s+([A-Z][a-z]+(?:\\s+[A-Z][a-z]+){1,2})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("posted by\\s+([A-Z][a-z]+(?:\\s+[A-Z][a-z]+){1,2})", Pattern.CASE_INSENSITIVE)
    );
    private static final List<String> DUMMY_EMAIL_DOMAINS = List.of(
            "example.com", "schema.org", "sentry.io", "w3.org", "domain.com");

    private final RecruiterContactRepository recruiterContactRepository;
    private final BotLogService botLogService;

    public ContactExtractorService(
            RecruiterContactRepository recruiterContactRepository,
            BotLogService botLogService) {
        this.recruiterContactRepository = recruiterContactRepository;
        this.botLogService = botLogService;
    }

    public ExtractedContacts extract(String text) {
        if (text == null || text.isBlank()) {
            return new ExtractedContacts(List.of(), List.of(), List.of());
        }

        Set<String> emails = new LinkedHashSet<>();
        Matcher emailMatcher = EMAIL_PATTERN.matcher(text);
        while (emailMatcher.find()) {
            String candidate = emailMatcher.group();
            String lower = candidate.toLowerCase();
            boolean isDummy = DUMMY_EMAIL_DOMAINS.stream().anyMatch(lower::contains);
            if (!isDummy) {
                emails.add(candidate);
            }
        }

        Set<String> phones = new LinkedHashSet<>();
        Matcher phoneMatcher = PHONE_PATTERN.matcher(text);
        while (phoneMatcher.find()) {
            String raw = phoneMatcher.group().trim();
            String digits = raw.replaceAll("\\D", "");
            if (digits.length() >= 10 && digits.length() <= 13) {
                phones.add(raw);
            }
        }
        Matcher kwPhoneMatcher = KEYWORD_PHONE_PATTERN.matcher(text);
        while (kwPhoneMatcher.find()) {
            String raw = kwPhoneMatcher.group(1).trim();
            String digits = raw.replaceAll("\\D", "");
            if (digits.length() >= 10 && digits.length() <= 13) {
                phones.add(raw);
            }
        }

        Set<String> hrNames = new LinkedHashSet<>();
        for (Pattern pattern : HR_NAME_PATTERNS) {
            Matcher m = pattern.matcher(text);
            while (m.find()) {
                String name = m.group(1).trim();
                if (name.length() > 3) {
                    hrNames.add(name);
                }
            }
        }

        return new ExtractedContacts(
                new ArrayList<>(emails),
                new ArrayList<>(phones),
                new ArrayList<>(hrNames)
        );
    }

    @Transactional("mysqlTransactionManager")
    public Optional<RecruiterContact> extractAndSave(String company, String role, String platform, String url, String text) {
        ExtractedContacts extracted = extract(text);
        if (extracted.emails().isEmpty() && extracted.phones().isEmpty() && extracted.hrNames().isEmpty()) {
            return Optional.empty();
        }

        String email = extracted.emails().isEmpty() ? "" : extracted.emails().getFirst();
        String phone = extracted.phones().isEmpty() ? "" : extracted.phones().getFirst();
        String hrName = extracted.hrNames().isEmpty() ? "Hiring Manager" : extracted.hrNames().getFirst();

        String dedupSource = (url != null && !url.isBlank())
                ? "url:" + url
                : "comp:" + company + ":email:" + email + ":phone:" + phone;
        String dedupHash = sha256(dedupSource);

        if (recruiterContactRepository.existsByDedupHash(dedupHash)) {
            return recruiterContactRepository.findByDedupHash(dedupHash);
        }

        RecruiterContact contact = new RecruiterContact();
        contact.setCompany(company != null && !company.isBlank() ? company : "Unknown Company");
        contact.setRole(role != null && !role.isBlank() ? role : "Role");
        contact.setRecruiterName(hrName);
        contact.setEmail(email);
        contact.setPhone(phone);
        contact.setPlatform(platform);
        contact.setJobUrl(url);
        contact.setDedupHash(dedupHash);

        RecruiterContact saved = recruiterContactRepository.save(contact);
        botLogService.info("CONTACT", "RECRUITER CONTACT FOUND: " + saved.getCompany()
                + " (" + saved.getRole() + ") -> Email: '" + email + "', Phone: '" + phone + "'");
        return Optional.of(saved);
    }

    public String buildWhatsAppLink(String phone) {
        if (phone == null || phone.isBlank()) {
            return "";
        }
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() == 10) {
            digits = "91" + digits;
        }
        return digits.isBlank() ? "" : "https://wa.me/" + digits;
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    public record ExtractedContacts(List<String> emails, List<String> phones, List<String> hrNames) {
    }
}
