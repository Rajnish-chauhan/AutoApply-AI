package com.autoapply.service;

import com.autoapply.domain.postgres.entity.SearchSettings;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic filter guard guaranteeing crawled and applied jobs strictly match
 * configured Job Search Filters (platforms, target queries, excluded keywords,
 * experience level, employment type, workplace mode, and locations).
 */
@Service
public class JobSearchFilterService {

    private static final Set<String> GENERIC_QUERY_STOPWORDS = Set.of(
            "developer", "engineer", "programmer", "specialist", "associate", "analyst",
            "consultant", "executive", "intern", "internship", "trainee", "fresher",
            "junior", "entry", "level", "role", "job", "jobs", "with", "and", "the", "for", "in"
    );

    private static final Set<String> DEV_ROLE_NOUNS = Set.of(
            "developer", "engineer", "sde", "swe", "coder", "programmer",
            "devops", "sdet", "fullstack", "backend", "frontend", "springboot"
    );

    private static final Set<String> DEV_STACK_TOKENS = Set.of(
            "software", "java", "spring", "react", "node", "python",
            "microservices", "api", "web"
    );

    private static final Set<String> HARD_NON_DEV_DOMAIN_TOKENS = Set.of(
            "cnc", "mechanical", "civil", "electrical", "chemical", "welder", "machinist",
            "lathe", "doctor", "physician", "nurse", "pharmacist", "medical", "accountant",
            "tax", "audit", "auditor", "recruiter", "recruitment", "hr", "sales", "marketing",
            "bpo", "telecaller", "teacher", "professor"
    );

    private static final Set<String> NON_DEV_BUSINESS_ROLES = Set.of(
            "consultant", "remediation", "advisor", "presales", "coordinator",
            "specialist", "support", "analyst", "manager", "executive", "associate"
    );

    private static final Pattern SENIOR_TITLE_PATTERN = Pattern.compile(
            "(?i)\\b(senior|sr\\.?|principal|staff|lead\\s+(?:i+|engineer|developer|software|full\\s*stack|backend|frontend)|tech\\s+lead|team\\s+lead|engineering\\s+manager|manager|director|head\\s+of|vp|vice\\s+president|chief|architect|iii|iv)\\b"
    );

    private static final Pattern FRESHER_TITLE_OVERRIDE_PATTERN = Pattern.compile(
            "(?i)\\b(fresher|freshers|intern|internship|trainee|graduate|junior|jr\\.?|entry[- ]?level|apprentice)\\b"
    );

    private static final Pattern INTERNSHIP_TITLE_PATTERN = Pattern.compile(
            "(?i)\\b(intern|internship|apprentice|trainee)\\b"
    );

    private static final Pattern PART_TIME_OR_CONTRACT_PATTERN = Pattern.compile(
            "(?i)\\b(part[- ]?time|freelance|contract|c2h|consultant)\\b"
    );

    private static final Pattern YEARS_RANGE_PATTERN = Pattern.compile(
            "(?i)(?:minimum|min\\.?|at\\s+least|requires?|experience\\s*[:\\-]?)?\\s*(\\d{1,2})\\s*(?:\\+|to|-|–)\\s*(?:\\d{1,2}\\s*)?(?:years?|yrs?)\\b"
    );

    private static final Pattern MIN_YEARS_REQUIRED_PATTERN = Pattern.compile(
            "(?i)(?:minimum|at\\s+least|min\\.?|requires?)\\s+(\\d{1,2})\\+?\\s*(?:years?|yrs?)\\b"
    );

    private static final Pattern FRESHERS_OPEN_PATTERN = Pattern.compile(
            "(?i)\\b(freshers?\\s+(?:can|are|may)\\s+apply|freshers?\\s+welcome|0\\s*[-–to]+\\s*[12]\\s*(?:years?|yrs?)|entry[- ]?level)\\b"
    );

    private static final Map<String, List<String>> CITY_ALIASES = Map.of(
            "bangalore", List.of("bangalore", "bengaluru"),
            "bengaluru", List.of("bengaluru", "bangalore"),
            "gurgaon", List.of("gurgaon", "gurugram"),
            "gurugram", List.of("gurugram", "gurgaon"),
            "delhi", List.of("delhi", "new delhi", "delhi ncr", "ncr", "noida", "gurgaon", "gurugram"),
            "delhi ncr", List.of("delhi ncr", "delhi", "new delhi", "noida", "gurgaon", "gurugram", "faridabad", "ghaziabad"),
            "mumbai", List.of("mumbai", "navi mumbai", "thane", "bombay"),
            "pune", List.of("pune", "pimpri", "chinchwad"),
            "hyderabad", List.of("hyderabad", "secunderabad"),
            "chennai", List.of("chennai", "madras")
    );

    public record FilterDecision(boolean allowed, String reason) {
        public static FilterDecision pass() {
            return new FilterDecision(true, "");
        }

        public static FilterDecision reject(String reason) {
            return new FilterDecision(false, reason);
        }
    }

    public boolean isPlatformEnabled(String platform, SearchSettings settings) {
        if (platform == null || platform.isBlank() || settings == null) {
            return true;
        }
        List<String> enabled = settings.getTargetPlatforms();
        if (enabled == null || enabled.isEmpty()) {
            return false;
        }
        return enabled.stream().anyMatch(p -> p != null && p.trim().equalsIgnoreCase(platform.trim()));
    }

    public FilterDecision evaluateTitleAndCard(
            String platform,
            String activeQuery,
            String jobTitle,
            String cardLocation,
            SearchSettings settings) {

        if (settings == null) {
            return FilterDecision.pass();
        }
        if (platform != null && !platform.isBlank() && !isPlatformEnabled(platform, settings)) {
            return FilterDecision.reject("Platform '" + platform + "' is not enabled in Job Search Filters.");
        }

        String title = jobTitle != null ? jobTitle.trim() : "";
        String excluded = findMatchedKeyword(title, settings.getSkipKeywords());
        if (excluded != null) {
            return FilterDecision.reject("Excluded by Job Search Filter keyword in title: '" + excluded + "'.");
        }

        if (!matchesConfiguredQueries(title, activeQuery, settings.getQueries())) {
            return FilterDecision.reject("Role title '" + title + "' does not match Target Queries filter.");
        }

        FilterDecision expDecision = checkExperienceTitleFilter(title, settings.getExperienceLevel());
        if (!expDecision.allowed()) {
            return expDecision;
        }

        FilterDecision typeDecision = checkJobTypeTitleFilter(title, settings.getJobType());
        if (!typeDecision.allowed()) {
            return typeDecision;
        }

        FilterDecision locDecision = checkLocationAndWorkModeFilter(cardLocation, title, settings);
        if (!locDecision.allowed()) {
            return locDecision;
        }

        return FilterDecision.pass();
    }

    public FilterDecision evaluateFullListing(
            String platform,
            String activeQuery,
            String jobTitle,
            String cardOrJobLocation,
            String description,
            SearchSettings settings) {

        FilterDecision cardCheck = evaluateTitleAndCard(platform, activeQuery, jobTitle, cardOrJobLocation, settings);
        if (!cardCheck.allowed()) {
            return cardCheck;
        }
        if (settings == null) {
            return FilterDecision.pass();
        }

        String desc = description != null ? description : "";
        String excluded = findMatchedKeyword(desc, settings.getSkipKeywords());
        if (excluded != null) {
            return FilterDecision.reject("Excluded by Job Search Filter keyword in description: '" + excluded + "'.");
        }

        String expLevel = settings.getExperienceLevel() != null ? settings.getExperienceLevel().trim() : "All";
        if ("Fresher".equalsIgnoreCase(expLevel) && !desc.isBlank()) {
            boolean explicitFresherOk = FRESHERS_OPEN_PATTERN.matcher(desc).find()
                    || FRESHER_TITLE_OVERRIDE_PATTERN.matcher(jobTitle != null ? jobTitle : "").find();
            if (!explicitFresherOk && requiresMinimumExperienceYears(desc, 3)) {
                return FilterDecision.reject("Job requires multi-year experience outside 'Fresher' filter.");
            }
        }

        return FilterDecision.pass();
    }

    static String findMatchedKeyword(String text, List<String> keywords) {
        if (text == null || text.isBlank() || keywords == null || keywords.isEmpty()) {
            return null;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String rawKw : keywords) {
            if (rawKw == null || rawKw.isBlank()) {
                continue;
            }
            String kw = rawKw.trim().toLowerCase(Locale.ROOT);
            boolean hasSpecialChars = kw.matches(".*[^a-z0-9\\s].*");
            String escaped = Pattern.quote(kw);
            Pattern p = hasSpecialChars
                    ? Pattern.compile("(?i)(?:^|[^a-z0-9])" + escaped + "(?:$|[^a-z0-9])")
                    : Pattern.compile("(?i)\\b" + escaped + "\\b");
            if (p.matcher(lower).find()) {
                return rawKw.trim();
            }
        }
        return null;
    }

    static boolean matchesConfiguredQueries(String jobTitle, String activeQuery, List<String> configuredQueries) {
        if (jobTitle == null || jobTitle.isBlank()) {
            return false;
        }
        List<String> queriesToCheck = new ArrayList<>();
        if (configuredQueries != null) {
            queriesToCheck.addAll(configuredQueries);
        }
        if (activeQuery != null && !activeQuery.isBlank() && !queriesToCheck.contains(activeQuery)) {
            queriesToCheck.add(activeQuery);
        }
        if (queriesToCheck.isEmpty()) {
            return true;
        }

        String normalizedTitle = normalizeSearchTokens(jobTitle);
        Set<String> titleTokens = tokenSet(normalizedTitle);
        if (titleTokens.isEmpty()) {
            return true;
        }

        Set<String> querySpecificTokens = new LinkedHashSet<>();
        Set<String> queryAllTokens = new LinkedHashSet<>();
        boolean hasDevRoleQuery = false;

        for (String q : queriesToCheck) {
            if (q == null || q.isBlank()) {
                continue;
            }
            String normQ = normalizeSearchTokens(q);
            for (String tok : tokenSet(normQ)) {
                queryAllTokens.add(tok);
                if (!GENERIC_QUERY_STOPWORDS.contains(tok)) {
                    querySpecificTokens.add(tok);
                }
                if (DEV_ROLE_NOUNS.contains(tok) || "software".equals(tok)) {
                    hasDevRoleQuery = true;
                }
            }
        }

        if (querySpecificTokens.isEmpty()) {
            querySpecificTokens.addAll(queryAllTokens);
        }

        if (hasDevRoleQuery) {
            // Reject manufacturing/hardware/medical/finance/sales domains unless user explicitly queried them
            for (String tok : titleTokens) {
                if (HARD_NON_DEV_DOMAIN_TOKENS.contains(tok) && !queryAllTokens.contains(tok)) {
                    return false;
                }
            }

            boolean hasExplicitDevNoun = titleTokens.stream().anyMatch(DEV_ROLE_NOUNS::contains)
                    || (titleTokens.contains("development") && titleTokens.stream().anyMatch(DEV_STACK_TOKENS::contains));
            boolean hasDevStackToken = titleTokens.stream().anyMatch(DEV_STACK_TOKENS::contains);

            // Reject Consultant / Remediation / Analyst / Sales Coordinator titles unless paired with an explicit coding role noun
            boolean hasUnrequestedNonDevRole = titleTokens.stream()
                    .anyMatch(t -> NON_DEV_BUSINESS_ROLES.contains(t) && !queryAllTokens.contains(t));
            if (hasUnrequestedNonDevRole && !hasExplicitDevNoun) {
                return false;
            }

            if (hasExplicitDevNoun) {
                return true;
            }
            if (hasDevStackToken && titleTokens.stream().anyMatch(t -> querySpecificTokens.contains(t))) {
                return true;
            }
        }

        // Fallback for non-developer custom queries
        for (String tok : titleTokens) {
            if (querySpecificTokens.contains(tok) && !"ai".equals(tok) && !"data".equals(tok)) {
                return true;
            }
        }
        return false;
    }

    private FilterDecision checkExperienceTitleFilter(String title, String experienceLevel) {
        if (experienceLevel == null || experienceLevel.isBlank() || "All".equalsIgnoreCase(experienceLevel)) {
            return FilterDecision.pass();
        }
        String level = experienceLevel.trim();
        if ("Fresher".equalsIgnoreCase(level)) {
            if (SENIOR_TITLE_PATTERN.matcher(title).find() && !FRESHER_TITLE_OVERRIDE_PATTERN.matcher(title).find()) {
                return FilterDecision.reject("Senior/leadership role '" + title + "' excluded by 'Fresher' filter.");
            }
        } else if ("Mid".equalsIgnoreCase(level)) {
            if (Pattern.compile("(?i)\\b(director|vp|vice\\s+president|chief|head\\s+of)\\b").matcher(title).find()) {
                return FilterDecision.reject("Executive role '" + title + "' excluded by 'Mid' experience filter.");
            }
        } else if ("Senior".equalsIgnoreCase(level)) {
            if (FRESHER_TITLE_OVERRIDE_PATTERN.matcher(title).find() && !SENIOR_TITLE_PATTERN.matcher(title).find()) {
                return FilterDecision.reject("Entry-level/intern role '" + title + "' excluded by 'Senior' experience filter.");
            }
        }
        return FilterDecision.pass();
    }

    private FilterDecision checkJobTypeTitleFilter(String title, String jobType) {
        if (jobType == null || jobType.isBlank() || "All".equalsIgnoreCase(jobType)) {
            return FilterDecision.pass();
        }
        String jt = jobType.trim();
        if ("Full-time".equalsIgnoreCase(jt)) {
            if (INTERNSHIP_TITLE_PATTERN.matcher(title).find() || PART_TIME_OR_CONTRACT_PATTERN.matcher(title).find()) {
                return FilterDecision.reject("Role type in '" + title + "' excluded by 'Full-time' filter.");
            }
        } else if ("Internship".equalsIgnoreCase(jt)) {
            if (!INTERNSHIP_TITLE_PATTERN.matcher(title).find()) {
                return FilterDecision.reject("Non-internship title '" + title + "' excluded by 'Internship' filter.");
            }
        } else if ("Contract".equalsIgnoreCase(jt)) {
            if (!PART_TIME_OR_CONTRACT_PATTERN.matcher(title).find() && !title.toLowerCase(Locale.ROOT).contains("contract")) {
                return FilterDecision.reject("Non-contract title '" + title + "' excluded by 'Contract' filter.");
            }
        }
        return FilterDecision.pass();
    }

    private FilterDecision checkLocationAndWorkModeFilter(String cardLocation, String title, SearchSettings settings) {
        String locType = settings.getLocationType() != null ? settings.getLocationType().trim() : "All";
        String combinedLoc = ((cardLocation != null ? cardLocation : "") + " " + (title != null ? title : "")).toLowerCase(Locale.ROOT);

        if ("Remote".equalsIgnoreCase(locType)) {
            boolean mentionsOnSiteOnly = combinedLoc.contains("on-site") || combinedLoc.contains("onsite") || combinedLoc.contains("in-person");
            boolean mentionsRemote = combinedLoc.contains("remote") || combinedLoc.contains("work from home") || combinedLoc.contains("wfh");
            if (mentionsOnSiteOnly && !mentionsRemote) {
                return FilterDecision.reject("On-site role excluded by 'Remote' workplace filter.");
            }
        } else if ("On-site".equalsIgnoreCase(locType)) {
            boolean mentionsRemote = combinedLoc.contains("remote") || combinedLoc.contains("work from home");
            boolean mentionsOnSite = combinedLoc.contains("on-site") || combinedLoc.contains("onsite");
            if (mentionsRemote && !mentionsOnSite) {
                return FilterDecision.reject("Remote role excluded by 'On-site' workplace filter.");
            }
        }

        if ("Custom Cities & States".equalsIgnoreCase(settings.getLocationScope())
                && settings.getPreferredLocations() != null
                && !settings.getPreferredLocations().isEmpty()
                && cardLocation != null && !cardLocation.isBlank()) {
            String cardLower = cardLocation.toLowerCase(Locale.ROOT).trim();
            if ((cardLower.contains("remote") || cardLower.contains("work from home"))
                    && !"On-site".equalsIgnoreCase(locType)) {
                return FilterDecision.pass();
            }
            if (matchesAnyPreferredLocation(cardLower, settings.getPreferredLocations())) {
                return FilterDecision.pass();
            }
            // Broad country-only labels on cards (e.g. "India") shouldn't auto-reject before JD inspection
            if ("india".equals(cardLower) || "united states".equals(cardLower) || "pan india".equals(cardLower)) {
                return FilterDecision.pass();
            }
            return FilterDecision.reject("Location '" + cardLocation.trim() + "' is outside selected Target Locations filter.");
        }

        return FilterDecision.pass();
    }

    static boolean matchesAnyPreferredLocation(String candidateLocationLower, List<String> preferredLocations) {
        if (candidateLocationLower == null || candidateLocationLower.isBlank()) {
            return true;
        }
        for (String pref : preferredLocations) {
            if (pref == null || pref.isBlank()) {
                continue;
            }
            for (String segment : pref.split(",")) {
                String term = segment.trim().toLowerCase(Locale.ROOT);
                if (term.isBlank() || term.equals("all cities") || term.equals("all states")
                        || term.equals("india") || term.equals("united states")) {
                    continue;
                }
                List<String> aliases = CITY_ALIASES.getOrDefault(term, List.of(term));
                for (String alias : aliases) {
                    if (candidateLocationLower.contains(alias)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static boolean requiresMinimumExperienceYears(String description, int thresholdYears) {
        if (description == null || description.isBlank()) {
            return false;
        }
        Matcher m1 = YEARS_RANGE_PATTERN.matcher(description);
        while (m1.find()) {
            try {
                int yrs = Integer.parseInt(m1.group(1));
                if (yrs >= thresholdYears && yrs <= 25) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        Matcher m2 = MIN_YEARS_REQUIRED_PATTERN.matcher(description);
        while (m2.find()) {
            try {
                int yrs = Integer.parseInt(m2.group(1));
                if (yrs >= thresholdYears && yrs <= 25) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return false;
    }

    private static String normalizeSearchTokens(String raw) {
        return raw.toLowerCase(Locale.ROOT)
                .replace("full-stack", "fullstack")
                .replace("full stack", "fullstack")
                .replace("spring boot", "springboot")
                .replace("enginner", "engineer")
                .replaceAll("[^a-z0-9+.# ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static Set<String> tokenSet(String normalized) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String part : normalized.split("\\s+")) {
            if (part.length() >= 2) {
                tokens.add(part);
            }
        }
        return tokens;
    }
}
