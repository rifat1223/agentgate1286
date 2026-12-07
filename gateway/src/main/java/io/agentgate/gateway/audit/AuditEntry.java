package io.agentgate.gateway.audit;

import java.time.Instant;
import java.util.Map;

/**
 * One tool call as the pipeline reports it (FR7). Published as an application event; the audit
 * writer turns it into a hash-chained row. Arguments must already be redacted.
 *
 * @param decision   ALLOWED, DENIED, HELD (sent for approval) or BLOCKED (stopped by a guard before policy)
 * @param outcome    SUCCESS, TOOL_ERROR, BLOCKED, REJECTED, EXPIRED, CANCELLED, DOWNSTREAM_ERROR or PENDING
 * @param dryRun     what a shadow version or dry-run rule would have done, if anything
 */
public record AuditEntry(Instant timestamp, String callId, String agentId, String userId, String toolName,
                         Map<String, Object> arguments, String decision, String ruleId, Integer policyVersion,
                         String dryRun, String approvalId, String approver, String outcome, String reasonCode,
                         String message, long latencyMs, long overheadMs, String traceId) {
}
