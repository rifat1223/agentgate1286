package io.agentgate.gateway.admin;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.agentgate.gateway.alert.Alert;
import io.agentgate.gateway.alert.AlertService;
import io.agentgate.gateway.common.PageResponse;
import io.agentgate.gateway.killswitch.KillSwitch;
import io.agentgate.gateway.killswitch.KillSwitchScope;
import io.agentgate.gateway.killswitch.KillSwitchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Kill switch (FR8) and alerts. Admin role. */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Kill switch", description = "Disable an agent, a tool or all write tools instantly")
public class KillSwitchController {

    public record Activate(@NotNull KillSwitchScope scope, String target, String reason) {
    }

    private final KillSwitchService killSwitches;
    private final AlertService alerts;

    public KillSwitchController(KillSwitchService killSwitches, AlertService alerts) {
        this.killSwitches = killSwitches;
        this.alerts = alerts;
    }

    @Operation(summary = "Activate a kill switch; pending approvals it covers are cancelled")
    @PostMapping("/kill-switches")
    @ResponseStatus(HttpStatus.CREATED)
    public KillSwitch activate(@Valid @RequestBody Activate a, Authentication auth) {
        return killSwitches.activate(a.scope(), a.target(), a.reason(), auth.getName());
    }

    @Operation(summary = "Lift a kill switch")
    @DeleteMapping("/kill-switches/{id}")
    public KillSwitch deactivate(@PathVariable long id, Authentication auth) {
        return killSwitches.deactivate(id, auth.getName());
    }

    @Operation(summary = "List kill switches")
    @GetMapping("/kill-switches")
    public PageResponse<KillSwitch> list(@RequestParam(required = false) Boolean active,
                                         @ParameterObject @PageableDefault(size = 50, sort = "activatedAt",
                                                 direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(killSwitches.list(active, pageable));
    }

    @Operation(summary = "List alerts (limit breaches, kill switch use)")
    @GetMapping("/alerts")
    public PageResponse<Alert> alerts(@ParameterObject @PageableDefault(size = 50, sort = "createdAt",
            direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.of(alerts.list(pageable));
    }
}
