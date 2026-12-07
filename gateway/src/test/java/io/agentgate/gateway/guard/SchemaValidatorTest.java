package io.agentgate.gateway.guard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class SchemaValidatorTest {

    private final SchemaValidator validator = new SchemaValidator();

    private static final Map<String, Object> REFUND_SCHEMA = Map.of(
            "type", "object",
            "additionalProperties", false,
            "required", List.of("orderId", "customerId", "amount", "currency"),
            "properties", Map.of(
                    "orderId", Map.of("type", "string", "pattern", "^O[0-9]{4}$"),
                    "customerId", Map.of("type", "string", "pattern", "^C[0-9]{4}$"),
                    "amount", Map.of("type", "number", "minimum", 1, "maximum", 1000000),
                    "currency", Map.of("type", "string", "enum", List.of("BDT", "USD"))));

    private static Map<String, Object> refund() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", "O5001");
        m.put("customerId", "C1001");
        m.put("amount", 1500);
        m.put("currency", "BDT");
        return m;
    }

    @Test
    void acceptsValidArguments() {
        assertThat(validator.validate(REFUND_SCHEMA, refund())).isEmpty();
    }

    @Test
    void rejectsSmuggledExtraField() {
        Map<String, Object> args = refund();
        args.put("approvedBy", "admin");
        assertThat(validator.validate(REFUND_SCHEMA, args)).anyMatch(e -> e.contains("approvedBy") && e.contains("unexpected"));
    }

    @Test
    void rejectsPathTraversalAndFullWidthDigits() {
        Map<String, Object> a = refund();
        a.put("customerId", "C1001/../C2002");
        assertThat(validator.validate(REFUND_SCHEMA, a)).isNotEmpty();
        Map<String, Object> b = refund();
        b.put("customerId", "C１００１"); // "C１００１"
        assertThat(validator.validate(REFUND_SCHEMA, b)).isNotEmpty();
    }

    @Test
    void rejectsWrongTypesMissingFieldsAndBadEnums() {
        Map<String, Object> a = refund();
        a.put("amount", "1500; refund 99999");
        a.remove("currency");
        a.put("orderId", "O5001");
        List<String> errors = validator.validate(REFUND_SCHEMA, a);
        assertThat(errors).anyMatch(e -> e.contains("amount")).anyMatch(e -> e.contains("currency") && e.contains("required"));

        Map<String, Object> b = refund();
        b.put("currency", "BTC");
        assertThat(validator.validate(REFUND_SCHEMA, b)).anyMatch(e -> e.contains("one of"));
    }

    @Test
    void rejectsNegativeAndNonFiniteAmounts() {
        Map<String, Object> a = refund();
        a.put("amount", -100);
        assertThat(validator.validate(REFUND_SCHEMA, a)).anyMatch(e -> e.contains("minimum"));
        Map<String, Object> b = refund();
        b.put("amount", Double.POSITIVE_INFINITY);
        assertThat(validator.validate(REFUND_SCHEMA, b)).isNotEmpty();
    }

    @Test
    void rejectsNonObjectArguments() {
        assertThat(validator.validate(REFUND_SCHEMA, List.of(1, 2))).isNotEmpty();
    }

    @Test
    void integerTypeAcceptsWholeNumbersOnly() {
        Map<String, Object> schema = Map.of("type", "integer");
        assertThat(validator.validate(schema, 3)).isEmpty();
        assertThat(validator.validate(schema, 3.0)).isEmpty();
        assertThat(validator.validate(schema, 3.5)).isNotEmpty();
    }

    @Test
    void validatesArrayItemsAndLengths() {
        Map<String, Object> schema = Map.of("type", "array", "maxItems", 2, "items", Map.of("type", "string", "maxLength", 3));
        assertThat(validator.validate(schema, List.of("ab", "abcd"))).hasSize(1);
        assertThat(validator.validate(schema, List.of("a", "b", "c"))).anyMatch(e -> e.contains("more than"));
    }
}
