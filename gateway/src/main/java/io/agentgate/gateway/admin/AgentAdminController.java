package io.agentgate.gateway.admin;

import java.time.Instant;
import java.util.Map;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.agentgate.gateway.common.Clearance;
import io.agentgate.gateway.common.PageResponse;
import io.agentgate.gateway.identity.Agent;
import io.agentgate.gateway.identity.AgentService;
import io.agentgate.gateway.limits.LimitService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Agent registration (FR2) and per-agent limits (FR6). Admin role. */
@RestController
@RequestMapping("/api/admin/agents")
@Tag(name = "Agents", description = "Register agents as OAuth2 clients")
public class AgentAdminController {

    public record AgentView(String clientId, String displayName, String clearance, boolean enabled, String team,
                            Integer ratePerSecond, Long dailyQuota, Integer writeCapPerHour, Instant createdAt) {
        static AgentView of(Agent a) {
            return new AgentView(a.getClientId(), a.getDisplayName(), a.getClearance().name(), a.isEnabled(),
                    a.getTeam(), a.getRatePerSecond(), a.getDailyQuota(), a.getWriteCapPerHour(), a.getCreatedAt());
        }
    }

    public record RegisterAgent(@NotBlank @Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,40}$") String clientId,
                                @NotBlank String displayName, @NotNull Clearance clearance, String team) {
    }

    public record UpdateAgent(String displayName, Clearance clearance, String team, @Min(1) Integer ratePerSecond,
                              @Min(1) Long dailyQuota, @Min(1) Integer writeCapPerHour) {
    }

    private final AgentService agents;
    private final LimitService limits;

    public AgentAdminController(AgentService agents, LimitService limits) {
        this.agents = agents;
        this.limits = limits;
    }

    @Operation(summary = "Register an agent; the client secret is returned once and never shown again")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AgentService.Registration register(@Valid @RequestBody RegisterAgent r) {
        return agents.register(r.clientId(), r.displayName(), r.clearance(), r.team());
    }

    @Operation(summary = "List agents")
    @GetMapping
    public PageResponse<AgentView> list(@ParameterObject @PageableDefault(size = 50, sort = "clientId") Pageable pageable) {
        return PageResponse.of(agents.list(pageable), AgentView::of);
    }

    @Operation(summary = "Get one agent")
    @GetMapping("/{clientId}")
    public AgentView get(@PathVariable String clientId) {
        return AgentView.of(agents.get(clientId));
    }

    @Operation(summary = "Change an agent's clearance or limits (omitted limits fall back to defaults)")
    @PutMapping("/{clientId}")
    public AgentView update(@PathVariable String clientId, @Valid @RequestBody UpdateAgent u) {
        return AgentView.of(agents.update(clientId, new AgentService.AgentChanges(u.displayName(), u.clearance(),
                u.team(), u.ratePerSecond(), u.dailyQuota(), u.writeCapPerHour())));
    }

    @Operation(summary = "Issue a new client secret")
    @PostMapping("/{clientId}/rotate-secret")
    public AgentService.Registration rotate(@PathVariable String clientId) {
        return agents.rotateSecret(clientId);
    }

    @Operation(summary = "Today's usage counters for an agent")
    @GetMapping("/{clientId}/usage")
    public Map<String, Object> usage(@PathVariable String clientId) {
        agents.get(clientId);
        return limits.usage(clientId);
    }
}
