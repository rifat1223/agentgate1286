package io.agentgate.gateway.downstream;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.registry.ToolDefinition;
import io.agentgate.gateway.registry.ToolKind;

class DownstreamAdaptersTest {

    private static ToolDefinition getOrder() {
        return new ToolDefinition("get_order", "", ToolKind.REST, RiskLevel.LOW, null, Map.of(), false, true, "GET",
                "http://demo:8081", "/orders/{orderId}", List.of("customerId"), List.of(), null, null, null, null, null, null);
    }

    @Test
    void buildsUriWithPathAndQueryValues() {
        URI uri = RestToolAdapter.buildUri(getOrder(), Map.of("orderId", "O5001", "customerId", "C1001"));
        assertThat(uri.toString()).isEqualTo("http://demo:8081/orders/O5001?customerId=C1001");
    }

    @Test
    void encodesValuesSoTheyCannotChangeThePath() {
        URI uri = RestToolAdapter.buildUri(getOrder(), Map.of("orderId", "../admin", "customerId", "C1&x=1"));
        assertThat(uri.getRawPath()).isEqualTo("/orders/..%2Fadmin");
        assertThat(uri.getRawQuery()).isEqualTo("customerId=C1%26x%3D1");
    }

    @Test
    void readsLastEventFromSseResponse() {
        String sse = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":1,\ndata: \"result\":{}}\n\n";
        assertThat(McpClient.lastSseData(sse)).isEqualTo("{\"jsonrpc\":\"2.0\",\"id\":1,\n\"result\":{}}");
    }
}
