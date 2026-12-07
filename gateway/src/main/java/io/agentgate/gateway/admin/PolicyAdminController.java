package io.agentgate.gateway.admin;

import java.time.Instant;
import java.util.Map;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.agentgate.gateway.common.PageResponse;
import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.policy.PolicyDecision;
import io.agentgate.gateway.policy.PolicyDocument;
import io.agentgate.gateway.policy.PolicyRequest;
import io.agentgate.gateway.policy.PolicyService;
import io.agentgate.gateway.policy.PolicyVersion;
import io.agentgate.gateway.registry.ToolRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Versioned policies (FR3) and the policy playground (FR9). Admin role. */
@RestController
@RequestMapping("/api/admin/policies")
@Tag(name = "Policies", description = "Versioned allow/deny rules, dry-run and playground")
public class PolicyAdminController {

    public record PolicyVersionView(int version, String status, String comment, String createdBy, Instant createdAt,
                                    String activatedBy, Instant activatedAt) {
        static PolicyVersionView of(PolicyVersion v) {
            return new PolicyVersionView(v.getVersion(), v.getStatus().name(), v.getComment(), v.getCreatedBy(),
                    v.getCreatedAt(), v.getActivatedBy(), v.getActivatedAt());
        }
    }

    public record CreateVersion(@NotNull PolicyDocument document, String comment) {
    }

    /** A sample call. Give "version" to test a stored version, or "draft" to test an unsaved document. */
    public record PlaygroundRequest(@NotBlank String agentId, String userId, @NotBlank String tool,
                                    Map<String, Object> arguments, RiskLevel riskLevel, Integer version,
                                    PolicyDocument draft) {
    }

    private final PolicyService policies;
    private final ToolRegistry registry;

    public PolicyAdminController(PolicyService policies, ToolRegistry registry) {
        this.policies = policies;
        this.registry = registry;
    }

    @Operation(summary = "List policy versions")
    @GetMapping
    public PageResponse<PolicyVersionView> list(@ParameterObject @PageableDefault(size = 20, sort = "version",
            direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(policies.list(pageable), PolicyVersionView::of);
    }

    @Operation(summary = "Get a version's rules")
    @GetMapping("/{version}")
    public Map<String, Object> get(@PathVariable int version) {
        return Map.of("version", PolicyVersionView.of(policies.get(version)), "document", policies.document(version));
    }

    @Operation(summary = "Store a new draft version (validated, not yet enforced)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PolicyVersionView create(@Valid @RequestBody CreateVersion r, Authentication auth) {
        return PolicyVersionView.of(policies.createDraft(r.document(), r.comment(), auth.getName()));
    }

    @Operation(summary = "Enforce a version (takes effect within 10 seconds, no restart)")
    @PostMapping("/{version}/activate")
    public PolicyVersionView activate(@PathVariable int version, Authentication auth) {
        return PolicyVersionView.of(policies.activate(version, auth.getName()));
    }

    @Operation(summary = "Run a version in dry-run (shadow) mode: logs what it would block, blocks nothing")
    @PostMapping("/{version}/shadow")
    public PolicyVersionView shadow(@PathVariable int version, Authentication auth) {
        return PolicyVersionView.of(policies.shadow(version, auth.getName()));
    }

    @Operation(summary = "Stop dry-run mode")
    @DeleteMapping("/shadow")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stopShadow(Authentication auth) {
        policies.stopShadow(auth.getName());
    }

    @Operation(summary = "Policy playground: decide a sample call and show the rule that produced the decision")
    @PostMapping("/playground")
    public PolicyDecision playground(@Valid @RequestBody PlaygroundRequest r) {
        RiskLevel risk = r.riskLevel() != null ? r.riskLevel()
                : registry.find(r.tool()).map(t -> t.riskLevel()).orElse(RiskLevel.MEDIUM);
        PolicyRequest request = new PolicyRequest(r.agentId(), r.userId(), r.tool(), risk, r.arguments());
        return policies.playground(request, r.version(), r.draft());
    }

    @Operation(summary = "Policy store status")
    @GetMapping("/status")
    public Map<String, Object> status() {
        Integer active = policies.cache().activeVersion();
        return Map.of("storeReachable", policies.cache().storeReachable(), "activeVersion", active == null ? 0 : active);
    }
}
