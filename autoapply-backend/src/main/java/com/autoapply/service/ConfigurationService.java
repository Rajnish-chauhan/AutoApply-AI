package com.autoapply.service;

import com.autoapply.domain.postgres.entity.CandidateProfile;
import com.autoapply.domain.postgres.entity.CandidateQaVault;
import com.autoapply.domain.postgres.entity.PlatformCredential;
import com.autoapply.domain.postgres.entity.SearchSettings;
import com.autoapply.domain.postgres.repository.CandidateProfileRepository;
import com.autoapply.domain.postgres.repository.PlatformCredentialRepository;
import com.autoapply.domain.postgres.repository.SearchSettingsRepository;
import com.autoapply.security.CryptoService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class ConfigurationService {

    public static final String CRED_INDEED = "indeed";
    public static final String CRED_NAUKRI = "naukri";
    public static final String CRED_LINKEDIN = "linkedin";
    public static final String CRED_SMTP = "smtp";
    public static final String CRED_CLOUD_AI_KEY = "cloud_ai_key";
    public static final String CRED_CLOUD_AI_BASIC = "cloud_ai_basic";

    private final CandidateProfileRepository profileRepository;
    private final SearchSettingsRepository settingsRepository;
    private final PlatformCredentialRepository credentialRepository;
    private final CryptoService cryptoService;
    private final String defaultOllamaBaseUrl;
    private final String defaultOllamaModel;

    public ConfigurationService(
            CandidateProfileRepository profileRepository,
            SearchSettingsRepository settingsRepository,
            PlatformCredentialRepository credentialRepository,
            CryptoService cryptoService,
            @Value("${spring.ai.ollama.base-url:http://127.0.0.1:11434}") String defaultOllamaBaseUrl,
            @Value("${spring.ai.ollama.chat.options.model:qwen2.5:7b}") String defaultOllamaModel) {
        this.profileRepository = profileRepository;
        this.settingsRepository = settingsRepository;
        this.credentialRepository = credentialRepository;
        this.cryptoService = cryptoService;
        this.defaultOllamaBaseUrl = defaultOllamaBaseUrl;
        this.defaultOllamaModel = defaultOllamaModel;
    }

    @Transactional
    public CandidateProfile getOrCreateProfile() {
        return profileRepository.findAll().stream()
                .findFirst()
                .orElseGet(() -> profileRepository.save(new CandidateProfile()));
    }

    @Transactional
    public CandidateProfile saveProfile(CandidateProfile updated) {
        CandidateProfile existing = getOrCreateProfile();
        existing.setFullName(updated.getFullName());
        existing.setEmail(updated.getEmail());
        existing.setPhone(updated.getPhone());
        existing.setCountryCode(updated.getCountryCode());
        existing.setLinkedinUrl(updated.getLinkedinUrl());
        existing.setGithubUrl(updated.getGithubUrl());
        existing.setPortfolioUrl(updated.getPortfolioUrl());
        existing.setResumePath(updated.getResumePath());
        existing.setSkills(updated.getSkills());
        if (updated.getQaVault() != null) {
            CandidateQaVault qa = existing.getQaVault() != null ? existing.getQaVault() : new CandidateQaVault();
            CandidateQaVault in = updated.getQaVault();
            qa.setExperienceYears(in.getExperienceYears());
            qa.setNoticePeriod(in.getNoticePeriod());
            qa.setCurrentCtc(in.getCurrentCtc());
            qa.setExpectedCtc(in.getExpectedCtc());
            qa.setWorkAuthorization(in.getWorkAuthorization());
            qa.setRequireSponsorship(in.getRequireSponsorship());
            qa.setWillingToRelocate(in.getWillingToRelocate());
            qa.setGender(in.getGender());
            existing.setQaVault(qa);
        }
        return profileRepository.save(existing);
    }

    @Transactional
    public SearchSettings getOrCreateSettings() {
        return settingsRepository.findAll().stream()
                .findFirst()
                .orElseGet(() -> {
                    SearchSettings initial = new SearchSettings();
                    initial.setOllamaBaseUrl(defaultOllamaBaseUrl);
                    initial.setOllamaModel(defaultOllamaModel);
                    return settingsRepository.save(initial);
                });
    }

    @Transactional
    public SearchSettings saveSettings(SearchSettings updated) {
        SearchSettings existing = getOrCreateSettings();
        existing.setQueries(updated.getQueries());
        existing.setSkipKeywords(updated.getSkipKeywords());
        existing.setPreferredLocations(updated.getPreferredLocations());
        existing.setTargetPlatforms(updated.getTargetPlatforms());
        existing.setMinScore(updated.getMinScore());
        existing.setMaxJobsPerQuery(updated.getMaxJobsPerQuery());
        existing.setExperienceLevel(updated.getExperienceLevel());
        existing.setJobType(updated.getJobType());
        existing.setLocationType(updated.getLocationType());
        existing.setLocationScope(updated.getLocationScope());
        existing.setAiProvider(updated.getAiProvider());
        existing.setOllamaBaseUrl(updated.getOllamaBaseUrl());
        existing.setOllamaModel(updated.getOllamaModel());
        existing.setCloudAiPreset(updated.getCloudAiPreset());
        existing.setCloudAiBaseUrl(updated.getCloudAiBaseUrl());
        existing.setCloudAiModel(updated.getCloudAiModel());
        existing.setCloudAiAuthType(updated.getCloudAiAuthType());
        existing.setSafeMode(updated.isSafeMode());
        existing.setDailyApplyCap(updated.getDailyApplyCap());
        existing.setMinDelaySeconds(updated.getMinDelaySeconds());
        existing.setMaxDelaySeconds(updated.getMaxDelaySeconds());
        return settingsRepository.save(existing);
    }

    @Transactional
    public void saveCredential(String key, String username, String rawSecret, String host, Integer port) {
        PlatformCredential cred = credentialRepository.findByCredentialKey(key)
                .orElseGet(() -> {
                    PlatformCredential c = new PlatformCredential();
                    c.setCredentialKey(key);
                    return c;
                });

        boolean changed = false;
        if (username != null) {
            String nextUser = username.trim();
            if (!nextUser.equals(cred.getUsername() != null ? cred.getUsername() : "")) {
                changed = true;
            }
            cred.setUsername(nextUser);
        }
        if (rawSecret != null && !rawSecret.isBlank()) {
            changed = true;
            cred.setEncryptedSecret(cryptoService.encrypt(rawSecret.trim()));
        }
        if (host != null) {
            String nextHost = host.trim();
            if (!nextHost.equals(cred.getHost() != null ? cred.getHost() : "")) {
                changed = true;
            }
            cred.setHost(nextHost);
        }
        if (port != null && !port.equals(cred.getPort())) {
            changed = true;
            cred.setPort(port);
        }
        if (changed) {
            cred.setVerified(false);
        }
        credentialRepository.save(cred);
    }

    @Transactional
    public void setCredentialVerified(String key, boolean verified) {
        credentialRepository.findByCredentialKey(key).ifPresent(cred -> {
            cred.setVerified(verified);
            credentialRepository.save(cred);
        });
    }

    public DecryptedCredential getCredential(String key) {
        return credentialRepository.findByCredentialKey(key)
                .map(c -> new DecryptedCredential(
                        c.getCredentialKey(),
                        c.getUsername() != null ? c.getUsername() : "",
                        cryptoService.decrypt(c.getEncryptedSecret()),
                        c.getHost() != null ? c.getHost() : "",
                        c.getPort(),
                        c.isVerified()))
                .orElse(new DecryptedCredential(key, "", "", "", null, false));
    }

    @Transactional
    public String executeChatCommand(Map<String, Object> cmd) {
        if (cmd == null || !cmd.containsKey("type")) {
            return null;
        }
        String type = String.valueOf(cmd.get("type"));
        String key = cmd.get("key") != null ? String.valueOf(cmd.get("key")) : "";
        Object valueObj = cmd.get("value");

        if ("append_query".equals(type) && valueObj != null) {
            SearchSettings settings = getOrCreateSettings();
            List<String> queries = new ArrayList<>(settings.getQueries());
            if (valueObj instanceof List<?> list) {
                for (Object item : list) {
                    String q = String.valueOf(item).trim();
                    if (!q.isBlank() && !queries.contains(q)) {
                        queries.add(q);
                    }
                }
            } else {
                String q = String.valueOf(valueObj).trim();
                if (!q.isBlank() && !queries.contains(q)) {
                    queries.add(q);
                }
            }
            settings.setQueries(queries);
            settingsRepository.save(settings);
            return "Added target job query: " + valueObj;
        }

        if ("update_qa_vault".equals(type) && valueObj != null) {
            CandidateProfile profile = getOrCreateProfile();
            CandidateQaVault qa = profile.getQaVault() != null ? profile.getQaVault() : new CandidateQaVault();
            profile.setQaVault(qa);
            String val = String.valueOf(valueObj).trim();
            switch (key) {
                case "expected_ctc", "expectedCtc" -> qa.setExpectedCtc(val);
                case "current_ctc", "currentCtc" -> qa.setCurrentCtc(val);
                case "experience_years", "experienceYears" -> qa.setExperienceYears(val);
                case "notice_period", "noticePeriod" -> qa.setNoticePeriod(val);
                case "work_authorization", "workAuthorization" -> qa.setWorkAuthorization(val);
                case "willing_to_relocate", "willingToRelocate" -> qa.setWillingToRelocate(val);
                default -> {
                    return null;
                }
            }
            profileRepository.save(profile);
            return "Updated QA Vault '" + key + "' to '" + val + "'";
        }

        return null;
    }

    public record DecryptedCredential(
            String key,
            String username,
            String secret,
            String host,
            Integer port,
            boolean verified) {
    }
}
