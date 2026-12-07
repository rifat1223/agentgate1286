package io.agentgate.gateway.admin.ui;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import io.agentgate.gateway.approval.ApprovalRequest;
import io.agentgate.gateway.approval.ApprovalService;
import io.agentgate.gateway.approval.ApprovalStatus;
import io.agentgate.gateway.audit.AuditQueryService;
import io.agentgate.gateway.common.Json;
import io.agentgate.gateway.common.RiskLevel;
import io.agentgate.gateway.health.ToolHealth;
import io.agentgate.gateway.killswitch.KillSwitchScope;
import io.agentgate.gateway.killswitch.KillSwitchService;
import io.agentgate.gateway.policy.PolicyDecision;
import io.agentgate.gateway.policy.PolicyRequest;
import io.agentgate.gateway.policy.PolicyService;
import io.agentgate.gateway.registry.ToolRegistry;

/**
 * Server-rendered pages (Spring MVC + Thymeleaf, the MVC pattern): approvals inbox, audit search,
 * kill switch and policy playground. The JSON API offers the same operations for scripts.
 */
@Controller
public class UiController {

    private final ApprovalService approvals;
    private final AuditQueryService audit;
    private final KillSwitchService killSwitches;
    private final PolicyService policies;
    private final ToolHealth health;
    private final ToolRegistry registry;
    private final Json json;

    public UiController(ApprovalService approvals, AuditQueryService audit, KillSwitchService killSwitches,
                        PolicyService policies, ToolHealth health, ToolRegistry registry, Json json) {
        this.approvals = approvals;
        this.audit = audit;
        this.killSwitches = killSwitches;
        this.policies = policies;
        this.health = health;
        this.registry = registry;
        this.json = json;
    }

    @GetMapping("/ui")
    public String dashboard(Model model) {
        model.addAttribute("pending", approvals.list(ApprovalStatus.PENDING, PageRequest.of(0, 1)).getTotalElements());
        model.addAttribute("activeSwitches", killSwitches.list(true, PageRequest.of(0, 1)).getTotalElements());
        model.addAttribute("policyVersion", policies.cache().activeVersion());
        model.addAttribute("storeReachable", policies.cache().storeReachable());
        model.addAttribute("tools", registry.all().size());
        model.addAttribute("health", health.snapshot());
        return "dashboard";
    }

    // ---- Approvals (FR4) ----

    @GetMapping("/ui/approvals")
    public String approvals(@RequestParam(defaultValue = "PENDING") ApprovalStatus status,
                            @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("status", status);
        model.addAttribute("statuses", ApprovalStatus.values());
        model.addAttribute("page", approvals.list(status, PageRequest.of(page, 25, Sort.by("createdAt"))));
        return "approvals";
    }

    @GetMapping("/ui/approvals/{id}")
    public String approval(@PathVariable String id, Model model) {
        ApprovalRequest r = approvals.get(id);
        model.addAttribute("a", r);
        model.addAttribute("argumentsPretty", pretty(r.getArgumentsJson()));
        return "approval";
    }

    @PostMapping("/ui/approvals/{id}/approve")
    public String approve(@PathVariable String id, @RequestParam(required = false) String editedArguments,
                          @RequestParam(required = false) String note, Authentication auth, RedirectAttributes flash) {
        try {
            Map<String, Object> edited = editedArguments == null || editedArguments.isBlank() ? null
                    : json.readMap(editedArguments);
            approvals.approve(id, edited, auth.getName(), note);
            flash.addFlashAttribute("message", "Approved " + id);
        } catch (RuntimeException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/ui/approvals/" + id;
        }
        return "redirect:/ui/approvals";
    }

    @PostMapping("/ui/approvals/{id}/reject")
    public String reject(@PathVariable String id, @RequestParam(required = false) String note, Authentication auth,
                         RedirectAttributes flash) {
        try {
            approvals.reject(id, auth.getName(), note);
            flash.addFlashAttribute("message", "Rejected " + id);
        } catch (RuntimeException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/ui/approvals";
    }

    // ---- Audit (FR7, QA3) ----

    @GetMapping("/ui/audit")
    public String audit(@RequestParam(required = false) String agentId, @RequestParam(required = false) String userId,
                        @RequestParam(required = false) String tool, @RequestParam(required = false) String outcome,
                        @RequestParam(required = false) String callId, @RequestParam(defaultValue = "0") int page,
                        Model model) {
        model.addAttribute("agentId", agentId);
        model.addAttribute("userId", userId);
        model.addAttribute("tool", tool);
        model.addAttribute("outcome", outcome);
        model.addAttribute("callId", callId);
        model.addAttribute("result", audit.search(new AuditQueryService.AuditFilter(agentId, userId, tool, null, outcome,
                callId, null, null, null), page, 50, true));
        return "audit";
    }

    @GetMapping("/ui/audit/{seq}")
    public String auditRecord(@PathVariable long seq, Model model) {
        model.addAttribute("explained", audit.explain(seq));
        return "audit-record";
    }

    @GetMapping("/ui/audit-verify")
    public String verify(Model model) {
        model.addAttribute("report", audit.verify());
        return "audit-verify";
    }

    // ---- Kill switch (FR8) ----

    @GetMapping("/ui/kill-switches")
    public String killSwitches(Model model) {
        model.addAttribute("switches", killSwitches.list(null, PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "activatedAt"))));
        model.addAttribute("scopes", KillSwitchScope.values());
        return "kill-switches";
    }

    @PostMapping("/ui/kill-switches")
    public String activate(@RequestParam KillSwitchScope scope, @RequestParam(required = false) String target,
                           @RequestParam(required = false) String reason, Authentication auth, RedirectAttributes flash) {
        try {
            killSwitches.activate(scope, target, reason, auth.getName());
            flash.addFlashAttribute("message", "Kill switch activated");
        } catch (RuntimeException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/ui/kill-switches";
    }

    @PostMapping("/ui/kill-switches/{id}/deactivate")
    public String deactivate(@PathVariable long id, Authentication auth, RedirectAttributes flash) {
        killSwitches.deactivate(id, auth.getName());
        flash.addFlashAttribute("message", "Kill switch #" + id + " lifted");
        return "redirect:/ui/kill-switches";
    }

    // ---- Policy playground (FR9) ----

    @GetMapping("/ui/playground")
    public String playground(Model model) {
        model.addAttribute("form", Map.of("agentId", "support-bot", "userId", "C1001", "tool", "issue_refund",
                "arguments", "{\n  \"orderId\": \"O5001\",\n  \"customerId\": \"C1001\",\n  \"amount\": 1500,\n  \"currency\": \"BDT\",\n  \"reason\": \"damaged item\"\n}",
                "version", ""));
        return "playground";
    }

    @PostMapping("/ui/playground")
    public String runPlayground(@RequestParam String agentId, @RequestParam(required = false) String userId,
                                @RequestParam String tool, @RequestParam String arguments,
                                @RequestParam(required = false) Integer version, Model model) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("agentId", agentId);
        form.put("userId", userId == null ? "" : userId);
        form.put("tool", tool);
        form.put("arguments", arguments);
        form.put("version", version == null ? "" : version);
        model.addAttribute("form", form);
        try {
            RiskLevel risk = registry.find(tool).map(t -> t.riskLevel()).orElse(RiskLevel.MEDIUM);
            PolicyDecision decision = policies.playground(new PolicyRequest(agentId, userId, tool, risk,
                    json.readMap(arguments)), version, null);
            model.addAttribute("decision", decision);
        } catch (RuntimeException e) {
            model.addAttribute("error", e.getMessage());
        }
        return "playground";
    }

    private String pretty(String jsonText) {
        try {
            Object value = json.readAny(jsonText);
            return json.write(value);
        } catch (RuntimeException e) {
            return jsonText;
        }
    }
}
