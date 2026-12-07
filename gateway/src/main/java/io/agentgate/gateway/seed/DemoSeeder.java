package io.agentgate.gateway.seed;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import io.agentgate.gateway.common.Clearance;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.identity.AgentRepository;
import io.agentgate.gateway.identity.AgentService;
import io.agentgate.gateway.policy.PolicyDocument;
import io.agentgate.gateway.policy.PolicyService;
import io.agentgate.gateway.policy.PolicyVersion;
import io.agentgate.gateway.registry.ToolService;

/**
 * First-start setup for the demo: three agents, the demo tools (imported from their OpenAPI file
 * and MCP server, exactly as an admin would) and the demo policy. Does nothing if data exists.
 */
@Component
@Profile("demo")
public class DemoSeeder {

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);

    private final DemoProperties demo;
    private final AgentRepository agentRepository;
    private final AgentService agents;
    private final ToolService tools;
    private final PolicyService policies;
    private final Json json;
    private final RestClient http;

    public DemoSeeder(DemoProperties demo, AgentRepository agentRepository, AgentService agents, ToolService tools,
                      PolicyService policies, Json json, RestClient.Builder builder) {
        this.demo = demo;
        this.agentRepository = agentRepository;
        this.agents = agents;
        this.tools = tools;
        this.policies = policies;
        this.json = json;
        this.http = builder.build();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        if (!demo.enabled()) return;
        seedAgents();
        seedTools();
        seedPolicy();
    }

    private void seedAgents() {
        if (agentRepository.count() > 0) return;
        agents.registerWithSecret("support-bot", "Customer support bot", Clearance.LOW, "support",
                require(demo.supportBotSecret(), "support-bot"));
        // Support handles many customers an hour, so its write cap is above the default of 20.
        agents.setLimits("support-bot", null, null, 60);
        agents.registerWithSecret("ops-bot", "Operations assistant", Clearance.MEDIUM, "operations",
                require(demo.opsBotSecret(), "ops-bot"));
        agents.registerWithSecret("analytics-bot", "Analytics agent", Clearance.HIGH, "analytics",
                require(demo.analyticsBotSecret(), "analytics-bot"));
        log.info("Demo agents registered: support-bot, ops-bot, analytics-bot");
    }

    private void seedTools() {
        if (tools.count() > 0) return;
        String base = demo.toolsBaseUrl();
        String spec = null;
        for (int attempt = 1; attempt <= 30 && spec == null; attempt++) {
            try {
                spec = http.get().uri(base + "/openapi.yaml").retrieve().body(String.class);
            } catch (RuntimeException e) {
                log.info("Waiting for demo tools at {} (attempt {}): {}", base, attempt, e.getMessage());
                sleep(2000);
            }
        }
        if (spec == null) {
            log.error("Demo tools not reachable; skipping tool import");
            return;
        }
        ToolService.ImportResult rest = tools.importOpenApi(spec, base, "support-platform", null);
        ToolService.ImportResult mcp = tools.registerMcpServer("kb", base + "/mcp", "Help-centre knowledge base",
                "help-centre", RiskLevel.LOW, "");
        log.info("Demo tools imported: REST {} and MCP {}", rest.created(), mcp.created());
    }

    private void seedPolicy() {
        if (policies.count() > 0) return;
        try (InputStream in = new ClassPathResource("policies/demo-policy.json").getInputStream()) {
            PolicyDocument doc = json.read(new String(in.readAllBytes(), StandardCharsets.UTF_8), PolicyDocument.class);
            PolicyVersion v = policies.createDraftInternal(doc, "Demo policy", "seeder");
            policies.activateInternal(v.getVersion(), "seeder");
            log.info("Demo policy version {} activated", v.getVersion());
        } catch (IOException e) {
            throw new IllegalStateException("Demo policy missing from the classpath", e);
        }
    }

    private static String require(String secret, String agent) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("Set AGENTGATE_DEMO_" + agent.toUpperCase().replace('-', '_') + "_SECRET");
        }
        return secret;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
