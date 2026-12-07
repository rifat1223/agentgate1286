package io.agentgate.gateway.common;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import jakarta.annotation.PreDestroy;

/**
 * Sends HMAC-signed webhooks (approval requests, alerts) on a virtual thread with up to 3 attempts.
 * Header X-AgentGate-Signature = "sha256=" + hex(HMAC-SHA256(secret, timestamp + "." + body)).
 */
@Component
public class WebhookSender {

    private static final Logger log = LoggerFactory.getLogger(WebhookSender.class);

    private final AgentGateProperties.Webhook config;
    private final Json json;
    private final RestClient client;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public WebhookSender(AgentGateProperties props, Json json, RestClient.Builder builder) {
        this.config = props.webhook();
        this.json = json;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory();
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = builder.clone().requestFactory(factory).build();
    }

    public boolean enabled() {
        return config.url() != null && !config.url().isBlank();
    }

    public void send(String type, Map<String, Object> payload) {
        if (!enabled()) return;
        String body = json.write(Map.of("type", type, "data", payload));
        executor.submit(() -> deliver(type, body));
    }

    private void deliver(String type, String body) {
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String signature = "sha256=" + sign(config.secret(), timestamp + "." + body);
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                client.post().uri(config.url())
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-AgentGate-Event", type)
                        .header("X-AgentGate-Timestamp", timestamp)
                        .header("X-AgentGate-Signature", signature)
                        .body(body)
                        .retrieve()
                        .toBodilessEntity();
                return;
            } catch (RuntimeException e) {
                log.warn("Webhook {} attempt {} failed: {}", type, attempt, e.getMessage());
                try {
                    Thread.sleep(500L * attempt * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        log.error("Webhook {} dropped after 3 attempts", type);
    }

    public static String sign(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
