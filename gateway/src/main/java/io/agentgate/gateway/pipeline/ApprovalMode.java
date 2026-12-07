package io.agentgate.gateway.pipeline;

import java.util.Locale;

/**
 * WAIT: a held call keeps the agent's request open until a decision (cheap on virtual threads).
 * ASYNC: the agent gets PENDING_APPROVAL at once and polls /api/agent/approvals/{id}; the gateway
 * runs the call itself after approval (the held call is kept as a Command).
 */
public enum ApprovalMode {
    WAIT, ASYNC;

    public static ApprovalMode parse(String header) {
        if (header == null || header.isBlank()) return WAIT;
        return "async".equals(header.trim().toLowerCase(Locale.ROOT)) ? ASYNC : WAIT;
    }
}
