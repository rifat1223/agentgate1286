package io.agentgate.gateway.guard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.agentgate.gateway.common.AgentGateProperties;
import io.agentgate.gateway.common.Clearance;

class RedactorTest {

    /** The same rules as application.yaml, in the same order. */
    static Redactor defaultRedactor() {
        List<AgentGateProperties.RedactionRule> rules = List.of(
                new AgentGateProperties.RedactionRule("email", "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}", Clearance.MEDIUM),
                new AgentGateProperties.RedactionRule("bd-phone", "(?<!\\d)(?:\\+?88[\\s-]?)?01[3-9]\\d{2}[\\s-]?\\d{6}(?!\\d)", Clearance.MEDIUM),
                new AgentGateProperties.RedactionRule("national-id", "(?<!\\d)(?:\\d{17}|\\d{13}|\\d{10})(?!\\d)", Clearance.HIGH));
        AgentGateProperties props = new AgentGateProperties(null, null, null, null,
                new AgentGateProperties.Guards(20000, rules), null, null,
                new AgentGateProperties.Downstream(Duration.ofSeconds(5), 50, 10, 5, Duration.ofSeconds(15)));
        return new Redactor(props);
    }

    private final Redactor redactor = defaultRedactor();
    private static final String TEXT = "Mail customer1@example.com, call +8801712345678 or 01812-345678, NID 19900000000079190.";

    @Test
    void lowClearanceSeesNoPersonalData() {
        String out = redactor.redact(TEXT, Clearance.LOW);
        assertThat(out).doesNotContain("customer1@example.com").doesNotContain("01712345678").doesNotContain("345678,")
                .doesNotContain("19900000000079190")
                .contains("[REDACTED:email]").contains("[REDACTED:bd-phone]").contains("[REDACTED:national-id]");
    }

    @Test
    void phoneNumberWithCountryCodeIsMaskedAsPhoneNotAsNid() {
        assertThat(redactor.redact("8801712345678", Clearance.LOW)).isEqualTo("[REDACTED:bd-phone]");
    }

    @Test
    void mediumClearanceSeesContactsButNotNationalId() {
        String out = redactor.redact("email a@b.co phone 01712345678 nid 1234567890123", Clearance.MEDIUM);
        assertThat(out).contains("a@b.co").contains("01712345678").contains("[REDACTED:national-id]");
    }

    @Test
    void highClearanceSeesEverything() {
        assertThat(redactor.redact(TEXT, Clearance.HIGH)).isEqualTo(TEXT);
    }

    @Test
    void auditRedactionIsDeep() {
        Object out = redactor.redactForAudit(Map.of("contact", Map.of("email", "x@y.com"), "list", List.of("01712345678")));
        assertThat(out.toString()).doesNotContain("x@y.com").doesNotContain("01712345678");
    }
}
