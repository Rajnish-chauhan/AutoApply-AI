package com.autoapply.service;

import com.autoapply.domain.mongo.document.BotLogDocument;
import com.autoapply.domain.mongo.repository.BotLogDocumentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class BotLogService {

    private static final Logger log = LoggerFactory.getLogger(BotLogService.class);
    private static final String REDIS_LOGS_KEY = "autoapply:logs:recent";
    private static final int MAX_LOG_ENTRIES = 500;
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final java.util.regex.Pattern SECRET_TOKEN_PATTERN = java.util.regex.Pattern.compile(
            "(?i)(Bearer\\s+[A-Za-z0-9._-]+|sk-[A-Za-z0-9_-]{12,}|AIza[0-9A-Za-z_-]{16,}|gsk_[A-Za-z0-9]{16,}|([?&](?:key|api_key|token|password)=)[^&\\s]+)"
    );

    private final ConcurrentLinkedDeque<String> memoryRing = new ConcurrentLinkedDeque<>();
    private final CopyOnWriteArrayList<SseEmitter> sseEmitters = new CopyOnWriteArrayList<>();
    private final StringRedisTemplate redisTemplate;
    private final BotLogDocumentRepository botLogRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final boolean redisEnabled;

    public BotLogService(
            StringRedisTemplate redisTemplate,
            BotLogDocumentRepository botLogRepository,
            SimpMessagingTemplate messagingTemplate,
            @Value("${autoapply.redis.enabled:true}") boolean redisEnabled) {
        this.redisTemplate = redisTemplate;
        this.botLogRepository = botLogRepository;
        this.messagingTemplate = messagingTemplate;
        this.redisEnabled = redisEnabled;
    }

    public void info(String category, String message) {
        append("INFO", category, message);
    }

    public void warn(String category, String message) {
        append("WARN", category, message);
    }

    public void error(String category, String message) {
        append("ERROR", category, message);
    }

    public void log(String message) {
        append("INFO", "BOT", message);
    }

    public static String redactSecrets(String raw) {
        if (raw == null || raw.isBlank()) {
            return raw != null ? raw : "";
        }
        return SECRET_TOKEN_PATTERN.matcher(raw).replaceAll(mr -> {
            String prefix = mr.group(2);
            return prefix != null ? prefix + "[REDACTED]" : "[REDACTED]";
        });
    }

    private void append(String level, String category, String message) {
        String safeMessage = redactSecrets(message);
        String formatted = "[" + LocalDateTime.now().format(TS_FMT) + "] " + safeMessage;
        log.info("[{}] {}", category, safeMessage);

        memoryRing.addLast(formatted);
        while (memoryRing.size() > MAX_LOG_ENTRIES) {
            memoryRing.pollFirst();
        }

        if (redisEnabled) {
            try {
                redisTemplate.opsForList().rightPush(REDIS_LOGS_KEY, formatted);
                redisTemplate.opsForList().trim(REDIS_LOGS_KEY, -MAX_LOG_ENTRIES, -1);
            } catch (Exception ignored) {
                // Redis may be offline during isolated unit tests; memoryRing remains authoritative
            }
        }

        try {
            botLogRepository.save(new BotLogDocument(level, category, formatted));
        } catch (Exception ignored) {
            // Mongo persistence is best-effort for telemetry logs
        }

        try {
            messagingTemplate.convertAndSend("/topic/logs", formatted);
        } catch (Exception ignored) {
        }

        for (SseEmitter emitter : sseEmitters) {
            try {
                emitter.send(SseEmitter.event().name("log").data(formatted));
            } catch (Exception ex) {
                sseEmitters.remove(emitter);
            }
        }
    }

    public List<String> getRecentLogs(String searchQuery) {
        List<String> logs = new ArrayList<>();
        if (redisEnabled) {
            try {
                List<String> redisLogs = redisTemplate.opsForList().range(REDIS_LOGS_KEY, 0, -1);
                if (redisLogs != null && !redisLogs.isEmpty()) {
                    logs.addAll(redisLogs);
                }
            } catch (Exception ignored) {
            }
        }

        if (logs.isEmpty()) {
            logs.addAll(memoryRing);
        }

        if (logs.isEmpty()) {
            try {
                List<BotLogDocument> mongoLogs = botLogRepository.findTop200ByOrderByTimestampDesc();
                Collections.reverse(mongoLogs);
                mongoLogs.forEach(doc -> logs.add(doc.getMessage()));
            } catch (Exception ignored) {
            }
        }

        if (searchQuery == null || searchQuery.isBlank()) {
            return logs;
        }
        String q = searchQuery.trim().toLowerCase();
        return logs.stream()
                .filter(entry -> entry.toLowerCase().contains(q))
                .toList();
    }

    public void clearLogs() {
        memoryRing.clear();
        if (redisEnabled) {
            try {
                redisTemplate.delete(REDIS_LOGS_KEY);
            } catch (Exception ignored) {
            }
        }
        try {
            botLogRepository.deleteAll();
        } catch (Exception ignored) {
        }
    }

    public SseEmitter registerEmitter() {
        SseEmitter emitter = new SseEmitter(0L);
        sseEmitters.add(emitter);
        emitter.onCompletion(() -> sseEmitters.remove(emitter));
        emitter.onTimeout(() -> sseEmitters.remove(emitter));
        emitter.onError(e -> sseEmitters.remove(emitter));
        return emitter;
    }

    public void broadcastStatus(Object statusPayload) {
        try {
            messagingTemplate.convertAndSend("/topic/status", statusPayload);
        } catch (Exception ignored) {
        }
        for (SseEmitter emitter : sseEmitters) {
            try {
                emitter.send(SseEmitter.event().name("status").data(statusPayload));
            } catch (Exception ex) {
                sseEmitters.remove(emitter);
            }
        }
    }

    public void broadcastApplicationEvent(
            String outcome,
            String platform,
            String title,
            String company,
            Integer score,
            String reason,
            String url) {
        Map<String, Object> payload = Map.of(
                "outcome", outcome != null ? outcome : "INFO",
                "platform", platform != null ? platform : "Web Search",
                "title", title != null ? title : "",
                "company", company != null ? company : "",
                "score", score != null ? score : 0,
                "reason", reason != null ? reason : "",
                "url", url != null ? url : "");
        try {
            messagingTemplate.convertAndSend("/topic/applications", (Object) payload);
        } catch (Exception ignored) {
        }
        for (SseEmitter emitter : sseEmitters) {
            try {
                emitter.send(SseEmitter.event().name("application").data(payload));
            } catch (Exception ex) {
                sseEmitters.remove(emitter);
            }
        }
    }
}
