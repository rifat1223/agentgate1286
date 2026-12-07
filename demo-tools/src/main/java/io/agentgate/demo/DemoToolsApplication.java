package io.agentgate.demo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * A fake "support system" that plays the role of the downstream tools behind AgentGate.
 * It exposes plain REST endpoints (described by /openapi.yaml) and a small MCP server at /mcp.
 * It is a test double, not part of the product, so it has no security of its own: it is only
 * reachable on the internal Docker network.
 */
@SpringBootApplication
public class DemoToolsApplication {
    public static void main(String[] args) {
        SpringApplication.run(DemoToolsApplication.class, args);
    }
}
