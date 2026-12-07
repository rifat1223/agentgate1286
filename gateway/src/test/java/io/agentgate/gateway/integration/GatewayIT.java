package io.agentgate.gateway.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.sun.net.httpserver.HttpServer;

import io.agentgate.gateway.approval.ApprovalRequest;
import io.agentgate.gateway.approval.ApprovalService;
import io.agentgate.gateway.approval.ApprovalStatus;
import io.agentgate.gateway.audit.AuditQueryService;
import io.agentgate.gateway.audit.AuditWriter;
import io.agentgate.gateway.common.Clearance;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.identity.AgentService;
import io.agentgate.gateway.killswitch.KillSwitch;
import io.agentgate.gateway.killswitch.KillSwitchScope;
import io.agentgate.gateway.killswitch.KillSwitchService;
import io.agentgate.gateway.policy.PolicyDocument;
import io.agentgate.gateway.policy.PolicyService;
import io.agentgate.gateway.registry.ToolService;

/**
 * End-to-end through the real Spring context and a real PostgreSQL (Testcontainers), with a tiny
 * JDK HTTP server standing in for the downstream system. Covers FR1-FR8 on one path and the QA3
 * tamper check.
 */
@Testcontainers
@SpringBootTest
class GatewayIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    static HttpServer downstream;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String spoolFile;
        try {
            downstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            spoolFile = Files.createTempDirectory("agentgate-it").resolve("spool.ndjson").toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        downstream.createContext("/orders/", exchange -> respond(exchange.getResponseBody(), exchange,
                "{\"orderId\":\"O5001\",\"email\":\"customer1@example.com\",\"phone\":\"01711000137\"}"));
        downstream.createContext("/refunds", exchange -> respond(exchange.getResponseBody(), exchange,
                "{\"refundId\":\"R9001\"}"));
        downstream.start();
        registry.add("agentgate.security.admin-password", () -> "it");
        registry.add("agentgate.security.approver-password", () -> "it");
        registry.add("agentgate.security.auditor-password", () -> "it");
        registry.add("agentgate.webhook.secret", () -> "it");
        registry.add("agentgate.approval.timeout", () -> "20s");
        registry.add("agentgate.audit.spool-file", () -> spoolFile);
    }

    private static void respond(OutputStream body, com.sun.net.httpserver.HttpExchange exchange, String json)
            throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        body.write(bytes);
        body.close();
    }

    @AfterAll
    static void stopDownstream() {
        if (downstream != null) downstream.stop(0);
    }

    @Autowired WebApplicationContext context;
    @Autowired AgentService agents;
    @Autowired ToolService tools;
    @Autowired PolicyService policies;
    @Autowired ApprovalService approvals;
    @Autowired KillSwitchService killSwitches;
    @Autowired AuditQueryService audit;
    @Autowired AuditWriter auditWriter;
    @Autowired JdbcTemplate jdbc;
    @Autowired Json json;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void governsCallsEndToEnd() throws Exception {
        // FR2: register an agent, FR1: import tools from OpenAPI, FR3: activate a policy
        agents.registerWithSecret("it-bot", "IT bot", Clearance.LOW, "qa", "it-secret");
        String base = "http://127.0.0.1:" + downstream.getAddress().getPort();
        tools.importOpenApi(spec(base), null, "qa", null);
        PolicyDocument doc = json.read("""
                {"rules":[
                  {"id":"own-order","effect":"ALLOW","agent":"it-bot","tool":"get_order",
                   "conditions":[{"arg":"customerId","op":"EQUALS_USER"}]},
                  {"id":"small-refund","effect":"ALLOW","agent":"it-bot","tool":"issue_refund",
                   "conditions":[{"arg":"customerId","op":"EQUALS_USER"},{"arg":"amount","op":"LTE","value":2000}]}
                ]}""", PolicyDocument.class);
        policies.activateInternal(policies.createDraftInternal(doc, "it", "it").getVersion(), "it");

        String token = token("it-bot", "it-secret");
        assertThat(token("it-bot", "wrong")).isNull();

        // tools/list shows only what the policy could allow
        Map<String, Object> list = mcp(token, null, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}");
        assertThat(list.toString()).contains("get_order").contains("issue_refund").doesNotContain("delete_customer");

        // Own order: allowed, and personal data is redacted for a LOW-clearance agent (FR5)
        Map<String, Object> own = call(token, "C1001", "get_order", "{\"orderId\":\"O5001\",\"customerId\":\"C1001\"}");
        assertThat(own.get("isError")).isEqualTo(false);
        assertThat(own.toString()).contains("[REDACTED:email]").doesNotContain("customer1@example.com");

        // Another customer's order: denied by default (FR3)
        Map<String, Object> other = call(token, "C1001", "get_order", "{\"orderId\":\"O5004\",\"customerId\":\"C1002\"}");
        assertThat(other.get("isError")).isEqualTo(true);
        assertThat(other.toString()).contains("POLICY_DENIED");

        // Smuggled argument: rejected by the schema guard (FR5)
        Map<String, Object> smuggled = call(token, "C1001", "get_order",
                "{\"orderId\":\"O5001\",\"customerId\":\"C1001\",\"admin\":true}");
        assertThat(smuggled.toString()).contains("SCHEMA_INVALID");

        // High-risk refund: held until a human approves (FR4)
        CompletableFuture<Map<String, Object>> held = CompletableFuture.supplyAsync(() -> call(token, "C1001",
                "issue_refund", "{\"orderId\":\"O5001\",\"customerId\":\"C1001\",\"amount\":1500}"));
        ApprovalRequest pending = waitForPending();
        asUser("approver", "ROLE_APPROVER", () -> approvals.approve(pending.getId(), null, "approver", "ok"));
        Map<String, Object> refund = held.get(15, TimeUnit.SECONDS);
        assertThat(refund.get("isError")).isEqualTo(false);
        assertThat(refund.toString()).contains("R9001");

        // Kill switch on the tool blocks the next call at once (FR8)
        KillSwitch ks = asUser("admin", "ROLE_ADMIN",
                () -> killSwitches.activate(KillSwitchScope.TOOL, "get_order", "incident", "admin"));
        assertThat(call(token, "C1001", "get_order", "{\"orderId\":\"O5001\",\"customerId\":\"C1001\"}").toString())
                .contains("KILL_SWITCH");
        asUser("admin", "ROLE_ADMIN", () -> killSwitches.deactivate(ks.getId(), "admin"));

        // FR7 / QA3: every call is in the chain, and editing a row is detected
        assertThat(auditWriter.flush(5000)).isTrue();
        AuditQueryService.VerifyReport ok = audit.verify();
        assertThat(ok.valid()).isTrue();
        assertThat(ok.rowsChecked()).isGreaterThanOrEqualTo(5); // five tool calls above
        assertThat(audit.explain(1).get("summary").toString()).contains("it-bot");

        jdbc.update("update audit_log set arguments = '{\"orderId\":\"O9999\"}' where seq = 2");
        AuditQueryService.VerifyReport tampered = audit.verify();
        assertThat(tampered.valid()).isFalse();
        assertThat(tampered.firstBadSeq()).isEqualTo(2L);
    }

    private ApprovalRequest waitForPending() throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            List<ApprovalRequest> pending = approvals.list(ApprovalStatus.PENDING, PageRequest.of(0, 10)).getContent();
            if (!pending.isEmpty()) return pending.get(0);
            Thread.sleep(100);
        }
        throw new AssertionError("No pending approval appeared");
    }

    private static <T> T asUser(String name, String role, java.util.function.Supplier<T> action) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(name, "n/a", role));
        try {
            return action.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String token(String clientId, String secret) throws Exception {
        String body = mvc.perform(post("/oauth2/token").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials").param("client_id", clientId)
                        .param("client_secret", secret))
                .andReturn().getResponse().getContentAsString();
        Object token = json.readMap(body).get("access_token");
        return token == null ? null : token.toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String token, String user, String tool, String argumentsJson) {
        String request = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                + "\",\"arguments\":" + argumentsJson + "}}";
        try {
            return (Map<String, Object>) mcp(token, user, request).get("result");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> mcp(String token, String user, String request) throws Exception {
        var builder = post("/mcp").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(request);
        if (user != null) builder = builder.header("X-AgentGate-User", user);
        return json.readMap(mvc.perform(builder).andReturn().getResponse().getContentAsString());
    }

    private static String spec(String base) {
        return """
                openapi: 3.0.3
                info: { title: it, version: "1" }
                servers: [ { url: "%s" } ]
                paths:
                  /orders/{orderId}:
                    get:
                      operationId: get_order
                      x-agentgate-risk: low
                      parameters:
                        - { name: orderId, in: path, required: true, schema: { type: string, pattern: "^O[0-9]{4}$" } }
                        - { name: customerId, in: query, required: true, schema: { type: string, pattern: "^C[0-9]{4}$" } }
                  /refunds:
                    post:
                      operationId: issue_refund
                      x-agentgate-risk: high
                      requestBody:
                        content:
                          application/json:
                            schema:
                              type: object
                              required: [orderId, customerId, amount]
                              properties:
                                orderId: { type: string }
                                customerId: { type: string }
                                amount: { type: number, minimum: 1 }
                """.formatted(base);
    }
}
