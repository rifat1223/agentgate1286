package io.agentgate.gateway.approval;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.WebhookSender;
import io.agentgate.gateway.guard.Redactor;

/**
 * Tells approvers about a new request (FR4): it appears on the /ui/approvals page straight away,
 * and a signed webhook (e.g. to a chat channel) carries a link to it. The webhook body has
 * personal data masked because chat channels are less protected than the gateway.
 */
@Component
public class ApprovalNotifier {

    private static final Logger log = LoggerFactory.getLogger(ApprovalNotifier.class);

    private final WebhookSender webhooks;
    private final Redactor redactor;
    private final String baseUrl;

    public ApprovalNotifier(WebhookSender webhooks, Redactor redactor, AgentGateProperties props) {
        this.webhooks = webhooks;
        this.redactor = redactor;
        this.baseUrl = props.approval().publicBaseUrl();
    }

    @TransactionalEventListener
    public void onRequested(ApprovalService.ApprovalRequestedEvent e) {
        String link = baseUrl + "/ui/approvals/" + e.approvalId();
        log.info("Approval {} requested: agent={} tool={} link={}", e.approvalId(), e.agentId(), e.toolName(), link);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("approvalId", e.approvalId());
        payload.put("agent", e.agentId());
        payload.put("onBehalfOf", e.userId() == null ? "" : e.userId());
        payload.put("tool", e.toolName());
        payload.put("arguments", redactor.redactForAudit(e.arguments()));
        payload.put("expiresAt", e.expiresAt().toString());
        payload.put("link", link);
        webhooks.send("approval.requested", payload);
    }
}
