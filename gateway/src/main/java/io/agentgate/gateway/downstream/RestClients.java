package io.agentgate.gateway.downstream;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.registry.ToolDefinition;

/**
 * One RestClient per distinct timeout, built from Spring Boot's instrumented builder so that
 * every downstream request carries the trace context (C4). Shares one JDK HttpClient.
 */
@Component
public class RestClients {

    private final RestClient.Builder builder;
    private final Duration defaultTimeout;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    private final Map<Long, RestClient> byTimeout = new ConcurrentHashMap<>();

    public RestClients(RestClient.Builder builder, AgentGateProperties props) {
        this.builder = builder;
        this.defaultTimeout = props.downstream().defaultTimeout();
    }

    public RestClient forTool(ToolDefinition tool) {
        long timeoutMs = tool.timeoutMs() != null ? tool.timeoutMs() : defaultTimeout.toMillis();
        return forTimeout(timeoutMs);
    }

    public RestClient forTimeout(long timeoutMs) {
        return byTimeout.computeIfAbsent(timeoutMs, ms -> {
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
            factory.setReadTimeout(Duration.ofMillis(ms));
            return builder.clone().requestFactory(factory).build();
        });
    }
}
