package io.agentgate.gateway.audit;

import java.time.Instant;

/** A stored audit row. hash = SHA-256(prevHash and every other field), so any edit breaks the chain. */
public record AuditRecord(long seq, Instant timestamp, String callId, String agentId, String userId,
                          String toolName, String arguments, String decision, String ruleId, Integer policyVersion,
                          String dryRun, String approvalId, String approver, String outcome, String reasonCode,
                          String message, long latencyMs, long overheadMs, String traceId, String prevHash,
                          String hash) {
}
