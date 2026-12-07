package io.agentgate.gateway.mcp;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.agentgate.gateway.approval.ApprovalRequest;
import io.agentgate.gateway.approval.ApprovalService;
import io.agentgate.gateway.common.NotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Lets an agent poll an approval it started in async mode (FR4). Agents only see their own approvals. */
@RestController
@Tag(name = "Agent", description = "Endpoints for agents besides MCP")
public class AgentApprovalController {

    private final ApprovalService approvals;

    public AgentApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    @Operation(summary = "Status and (once executed) result of one of the calling agent's approvals")
    @GetMapping("/api/agent/approvals/{id}")
    public Map<String, Object> status(@PathVariable String id, Authentication authentication) {
        ApprovalRequest r = approvals.get(id);
        if (!r.getAgentId().equals(McpEndpoint.agentId(authentication))) {
            throw new NotFoundException("No approval " + id); // do not reveal other agents' approvals
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("approvalId", r.getId());
        out.put("tool", r.getToolName());
        out.put("status", r.getStatus().name());
        out.put("decidedBy", r.getDecidedBy());
        out.put("note", r.getDecisionNote());
        out.put("expiresAt", r.getExpiresAt());
        out.put("result", r.getResultText());
        out.put("resultIsError", r.isResultIsError());
        return out;
    }
}
