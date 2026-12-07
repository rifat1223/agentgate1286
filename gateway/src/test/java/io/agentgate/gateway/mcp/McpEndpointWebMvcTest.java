package io.agentgate.gateway.mcp;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.common.ToolResult;
import io.agentgate.gateway.config.SecurityConfig;
import io.agentgate.gateway.pipeline.ApprovalMode;
import io.agentgate.gateway.pipeline.CallRecorder;
import io.agentgate.gateway.pipeline.ToolCallPipeline;
import io.agentgate.gateway.pipeline.ToolCallService;
import io.agentgate.gateway.registry.ToolDefinition;
import io.agentgate.gateway.registry.ToolKind;

/** Web slice test: MCP JSON-RPC handling and security on /mcp, with the pipeline mocked. */
@WebMvcTest(McpEndpoint.class)
@Import({SecurityConfig.class, Json.class})
@EnableConfigurationProperties(AgentGateProperties.class)
@TestPropertySource(properties = {
        "agentgate.security.admin-password=test", "agentgate.security.approver-password=test",
        "agentgate.security.auditor-password=test", "agentgate.webhook.secret=test"})
class McpEndpointWebMvcTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ToolCallService calls;

    @MockitoBean
    JwtDecoder jwtDecoder;

    private static final String CALL = """
            {"jsonrpc":"2.0","id":7,"method":"tools/call",
             "params":{"name":"get_order","arguments":{"orderId":"O5001","customerId":"C1001"}}}""";

    @Test
    void rejectsCallsWithoutAToken() throws Exception {
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content(CALL))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsTokensWithoutAgentScope() throws Exception {
        mvc.perform(post("/mcp").with(jwt()).contentType(MediaType.APPLICATION_JSON).content(CALL))
                .andExpect(status().isForbidden());
    }

    @Test
    void forwardsToolCallsToThePipeline() throws Exception {
        when(calls.call(any(), eq("support-bot"), eq("C1001"), eq("get_order"), anyMap(), eq(ApprovalMode.WAIT)))
                .thenReturn(new ToolCallPipeline.PipelineResult(ToolResult.text("order O5001"), "call-1",
                        new CallRecorder.Recorded("SUCCESS", 25, 3)));

        mvc.perform(post("/mcp").with(agent()).header("X-AgentGate-User", "C1001")
                        .contentType(MediaType.APPLICATION_JSON).content(CALL))
                .andExpect(status().isOk())
                .andExpect(header().string("X-AgentGate-Overhead-Ms", "3"))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.result.isError").value(false))
                .andExpect(jsonPath("$.result.content[0].text").value("order O5001"))
                .andExpect(jsonPath("$.result._meta['agentgate/callId']").value("call-1"));
    }

    @Test
    void listsOnlyVisibleTools() throws Exception {
        when(calls.visibleTools("support-bot")).thenReturn(List.of(new ToolDefinition("get_order", "Look up", ToolKind.REST,
                RiskLevel.LOW, "support", Map.of("type", "object"), false, true, "GET", "http://x", "/o", List.of(),
                List.of(), null, null, null, null, null, null)));

        mvc.perform(post("/mcp").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"))
                .andExpect(jsonPath("$.result.tools[0].name").value("get_order"))
                .andExpect(jsonPath("$.result.tools[0].annotations.readOnlyHint").value(true));
    }

    @Test
    void answersParseErrorsAndBatchesWithJsonRpcErrors() throws Exception {
        mvc.perform(post("/mcp").with(agent()).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(jsonPath("$.error.code").value(-32700));
        mvc.perform(post("/mcp").with(agent()).contentType(MediaType.APPLICATION_JSON).content("[]"))
                .andExpect(jsonPath("$.error.code").value(-32600));
    }

    @Test
    void rejectsMalformedEndUserHeader() throws Exception {
        mvc.perform(post("/mcp").with(agent()).header("X-AgentGate-User", "C1001; DROP TABLE")
                        .contentType(MediaType.APPLICATION_JSON).content(CALL))
                .andExpect(jsonPath("$.error.code").value(-32602));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor agent() {
        return jwt().jwt(j -> j.subject("support-bot")).authorities(new SimpleGrantedAuthority("SCOPE_agent"));
    }
}
