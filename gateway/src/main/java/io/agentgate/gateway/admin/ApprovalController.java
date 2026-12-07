package io.agentgate.gateway.admin;

import java.time.Instant;
import java.util.Map;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.agentgate.gateway.approval.ApprovalRequest;
import io.agentgate.gateway.approval.ApprovalService;
import io.agentgate.gateway.approval.ApprovalStatus;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Approve, reject or edit held calls (FR4). Approver or admin role. */
@RestController
@RequestMapping("/api/approvals")
@Tag(name = "Approvals", description = "Human decisions on high-risk calls")
public class ApprovalController {

    public record ApprovalView(String id, String status, String agentId, String userId, String toolName,
                               Object arguments, Object editedArguments, String decidedBy, String note,
                               Instant createdAt, Instant expiresAt, Instant decidedAt, String result) {
    }

    public record Decision(String note, Map<String, Object> editedArguments) {
    }

    private final ApprovalService approvals;
    private final Json json;

    public ApprovalController(ApprovalService approvals, Json json) {
        this.approvals = approvals;
        this.json = json;
    }

    @Operation(summary = "List approvals (default: pending, oldest first)")
    @GetMapping
    public PageResponse<ApprovalView> list(@RequestParam(required = false, defaultValue = "PENDING") ApprovalStatus status,
                                           @ParameterObject @PageableDefault(size = 50, sort = "createdAt",
                                                   direction = Sort.Direction.ASC) Pageable pageable) {
        return PageResponse.of(approvals.list(status, pageable), this::view);
    }

    @Operation(summary = "Get one approval")
    @GetMapping("/{id}")
    public ApprovalView get(@PathVariable String id) {
        return view(approvals.get(id));
    }

    @Operation(summary = "Approve, optionally with edited arguments (re-checked against schema and policy)")
    @PostMapping("/{id}/approve")
    public ApprovalView approve(@PathVariable String id, @RequestBody(required = false) Decision d, Authentication auth) {
        return view(approvals.approve(id, d == null ? null : d.editedArguments(), auth.getName(), d == null ? null : d.note()));
    }

    @Operation(summary = "Reject")
    @PostMapping("/{id}/reject")
    public ApprovalView reject(@PathVariable String id, @RequestBody(required = false) Decision d, Authentication auth) {
        return view(approvals.reject(id, auth.getName(), d == null ? null : d.note()));
    }

    ApprovalView view(ApprovalRequest r) {
        return new ApprovalView(r.getId(), r.getStatus().name(), r.getAgentId(), r.getUserId(), r.getToolName(),
                json.readAny(r.getArgumentsJson()),
                r.getEditedArgumentsJson() == null ? null : json.readAny(r.getEditedArgumentsJson()),
                r.getDecidedBy(), r.getDecisionNote(), r.getCreatedAt(), r.getExpiresAt(), r.getDecidedAt(),
                r.getResultText());
    }
}
