package io.agentgate.gateway.alert;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import io.agentgate.gateway.common.WebhookSender;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Raises operational alerts (limit breaches, kill switch use). An alert is logged, counted as a
 * metric, stored and sent as a webhook. The same alert for the same subject is raised at most
 * once a minute so a flood of blocked calls does not become a flood of alerts.
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);
    private static final Duration DEDUP_WINDOW = Duration.ofMinutes(1);

    private final AlertRepository repository;
    private final WebhookSender webhooks;
    private final MeterRegistry meters;
    private final Clock clock;
    private final Map<String, Instant> lastRaised = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public AlertService(AlertRepository repository, WebhookSender webhooks, MeterRegistry meters, Clock clock) {
        this.repository = repository;
        this.webhooks = webhooks;
        this.meters = meters;
        this.clock = clock;
    }

    public void raise(String type, String subject, String message) {
        Instant now = clock.instant();
        String key = type + "|" + subject;
        Instant previous = lastRaised.get(key);
        if (previous != null && Duration.between(previous, now).compareTo(DEDUP_WINDOW) < 0) return;
        lastRaised.put(key, now);

        log.warn("ALERT type={} subject={} message={}", type, subject, message);
        meters.counter("agentgate.alerts", "type", type).increment();
        // Stored off the caller's thread: a breach must not slow down the call that caused it.
        executor.submit(() -> {
            try {
                repository.save(new Alert(type, subject, message, now));
            } catch (RuntimeException e) {
                log.error("Could not store alert (database down?): {}", e.getMessage());
            }
        });
        webhooks.send("alert." + type, Map.of("subject", subject, "message", message, "at", now.toString()));
    }

    public Page<Alert> list(Pageable pageable) {
        return repository.findAll(pageable);
    }
}
