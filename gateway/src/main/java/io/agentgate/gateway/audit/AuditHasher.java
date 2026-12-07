package io.agentgate.gateway.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Computes the hash of an audit row. Fields are joined with the ASCII unit separator (0x1F),
 * which the writer strips from every stored value, so two different rows can never produce the
 * same input string. The timestamp is hashed as epoch milliseconds, matching the
 * millisecond precision it is stored with.
 */
public final class AuditHasher {

    public static final String GENESIS = "0".repeat(64);
    private static final char SEP = '\u001F';

    private AuditHasher() {
    }

    public static String hash(AuditRecord r) {
        StringBuilder sb = new StringBuilder(512);
        append(sb, r.seq());
        append(sb, r.timestamp().toEpochMilli());
        append(sb, r.callId());
        append(sb, r.agentId());
        append(sb, r.userId());
        append(sb, r.toolName());
        append(sb, r.arguments());
        append(sb, r.decision());
        append(sb, r.ruleId());
        append(sb, r.policyVersion());
        append(sb, r.dryRun());
        append(sb, r.approvalId());
        append(sb, r.approver());
        append(sb, r.outcome());
        append(sb, r.reasonCode());
        append(sb, r.message());
        append(sb, r.latencyMs());
        append(sb, r.overheadMs());
        append(sb, r.traceId());
        sb.append(r.prevHash());
        return sha256(sb.toString());
    }

    private static void append(StringBuilder sb, Object value) {
        sb.append(value == null ? "" : value.toString()).append(SEP);
    }

    static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
