package io.agentgate.gateway.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class AuditHasherTest {

    private static AuditRecord row(long seq, String prev, String args) {
        return new AuditRecord(seq, Instant.ofEpochMilli(1_765_000_000_000L + seq), "call-" + seq, "support-bot", "C1001",
                "get_order", args, "ALLOWED", "support-own-order", 1, null, null, null, "SUCCESS", null, null, 42, 3,
                "trace", prev, null);
    }

    @Test
    void hashIsDeterministicAndChained() {
        AuditRecord first = row(1, AuditHasher.GENESIS, "{\"orderId\":\"O5001\"}");
        String h1 = AuditHasher.hash(first);
        assertThat(h1).hasSize(64).isEqualTo(AuditHasher.hash(first));
        AuditRecord second = row(2, h1, "{}");
        assertThat(AuditHasher.hash(second)).isNotEqualTo(h1);
    }

    @Test
    void anyFieldChangeChangesTheHash() {
        String original = AuditHasher.hash(row(1, AuditHasher.GENESIS, "{\"amount\":1500}"));
        String edited = AuditHasher.hash(row(1, AuditHasher.GENESIS, "{\"amount\":150}"));
        assertThat(edited).isNotEqualTo(original);
    }

    @Test
    void fieldBoundariesMatter() {
        AuditRecord a = new AuditRecord(1, Instant.EPOCH, "c", "ab", "c", "t", "{}", "ALLOWED", null, null, null, null,
                null, "SUCCESS", null, null, 0, 0, null, AuditHasher.GENESIS, null);
        AuditRecord b = new AuditRecord(1, Instant.EPOCH, "c", "a", "bc", "t", "{}", "ALLOWED", null, null, null, null,
                null, "SUCCESS", null, null, 0, 0, null, AuditHasher.GENESIS, null);
        assertThat(AuditHasher.hash(a)).isNotEqualTo(AuditHasher.hash(b));
    }
}
