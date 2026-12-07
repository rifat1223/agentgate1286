package io.agentgate.gateway.guard;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Validates tool arguments against the tool's JSON Schema before anything is forwarded (FR5).
 * Supports the subset tools actually use: type, properties, required, additionalProperties,
 * enum, const, minimum/maximum (and exclusive forms), minLength/maxLength, pattern, items,
 * minItems/maxItems. Unknown keywords are ignored. Nesting deeper than 32 levels is rejected.
 * Written in-house to avoid a Jackson 2 dependency and to keep error messages short (ADR-0003).
 */
@Component
public class SchemaValidator {

    private static final int MAX_DEPTH = 32;
    private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();

    public List<String> validate(Map<String, Object> schema, Object value) {
        List<String> errors = new ArrayList<>();
        check(schema, value, "$", errors, 0);
        return errors;
    }

    @SuppressWarnings("unchecked")
    private void check(Map<String, Object> schema, Object value, String path, List<String> errors, int depth) {
        if (schema == null || schema.isEmpty()) return;
        if (depth > MAX_DEPTH) {
            errors.add(path + ": nested too deeply");
            return;
        }
        if (value instanceof Double d && (d.isNaN() || d.isInfinite())) {
            errors.add(path + ": number is not finite");
            return;
        }
        Object type = schema.get("type");
        if (type != null && !matchesType(type, value)) {
            errors.add(path + ": expected " + type + " but got " + typeName(value));
            return;
        }
        if (schema.containsKey("const") && !jsonEquals(schema.get("const"), value)) {
            errors.add(path + ": must equal " + schema.get("const"));
        }
        if (schema.get("enum") instanceof Collection<?> options) {
            boolean found = false;
            for (Object o : options) {
                if (jsonEquals(o, value)) {
                    found = true;
                    break;
                }
            }
            if (!found) errors.add(path + ": must be one of " + options);
        }
        if (value instanceof String s) {
            int length = s.codePointCount(0, s.length());
            if (schema.get("minLength") instanceof Number min && length < min.intValue()) {
                errors.add(path + ": shorter than " + min);
            }
            if (schema.get("maxLength") instanceof Number max && length > max.intValue()) {
                errors.add(path + ": longer than " + max);
            }
            if (schema.get("pattern") instanceof String p
                    && !PATTERNS.computeIfAbsent(p, Pattern::compile).matcher(s).find()) {
                errors.add(path + ": does not match pattern " + p);
            }
        }
        if (value instanceof Number n) {
            BigDecimal v = new BigDecimal(n.toString());
            if (schema.get("minimum") instanceof Number min && v.compareTo(dec(min)) < 0) errors.add(path + ": below minimum " + min);
            if (schema.get("maximum") instanceof Number max && v.compareTo(dec(max)) > 0) errors.add(path + ": above maximum " + max);
            if (schema.get("exclusiveMinimum") instanceof Number min && v.compareTo(dec(min)) <= 0) errors.add(path + ": must be > " + min);
            if (schema.get("exclusiveMaximum") instanceof Number max && v.compareTo(dec(max)) >= 0) errors.add(path + ": must be < " + max);
        }
        if (value instanceof List<?> list) {
            if (schema.get("minItems") instanceof Number min && list.size() < min.intValue()) errors.add(path + ": fewer than " + min + " items");
            if (schema.get("maxItems") instanceof Number max && list.size() > max.intValue()) errors.add(path + ": more than " + max + " items");
            if (schema.get("items") instanceof Map<?, ?> itemSchema) {
                for (int i = 0; i < list.size(); i++) {
                    check((Map<String, Object>) itemSchema, list.get(i), path + "[" + i + "]", errors, depth + 1);
                }
            }
        }
        if (value instanceof Map<?, ?> rawObject) {
            Map<String, Object> object = (Map<String, Object>) rawObject;
            Map<String, Object> properties = schema.get("properties") instanceof Map<?, ?> p
                    ? (Map<String, Object>) p : Map.of();
            if (schema.get("required") instanceof Collection<?> required) {
                for (Object r : required) {
                    if (!object.containsKey(String.valueOf(r)) || object.get(String.valueOf(r)) == null) {
                        errors.add(path + "." + r + ": is required");
                    }
                }
            }
            Object additional = schema.get("additionalProperties");
            for (Map.Entry<String, Object> e : object.entrySet()) {
                String childPath = path + "." + e.getKey();
                if (properties.get(e.getKey()) instanceof Map<?, ?> childSchema) {
                    check((Map<String, Object>) childSchema, e.getValue(), childPath, errors, depth + 1);
                } else if (Boolean.FALSE.equals(additional)) {
                    errors.add(childPath + ": unexpected field");
                } else if (additional instanceof Map<?, ?> additionalSchema) {
                    check((Map<String, Object>) additionalSchema, e.getValue(), childPath, errors, depth + 1);
                }
            }
        }
    }

    private static boolean matchesType(Object type, Object value) {
        if (type instanceof Collection<?> types) {
            for (Object t : types) {
                if (matchesType(t, value)) return true;
            }
            return false;
        }
        return switch (String.valueOf(type)) {
            case "object" -> value instanceof Map<?, ?>;
            case "array" -> value instanceof List<?>;
            case "string" -> value instanceof String;
            case "boolean" -> value instanceof Boolean;
            case "null" -> value == null;
            case "number" -> value instanceof Number;
            case "integer" -> isInteger(value);
            default -> true;
        };
    }

    private static boolean isInteger(Object value) {
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof BigInteger) return true;
        if (value instanceof BigDecimal b) return b.stripTrailingZeros().scale() <= 0;
        if (value instanceof Double d) return !d.isInfinite() && !d.isNaN() && d == Math.rint(d);
        return false;
    }

    private static boolean jsonEquals(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) return dec(x).compareTo(dec(y)) == 0;
        return Objects.equals(a, b);
    }

    private static BigDecimal dec(Number n) {
        return n instanceof BigDecimal b ? b : new BigDecimal(n.toString());
    }

    private static String typeName(Object value) {
        if (value == null) return "null";
        if (value instanceof Map<?, ?>) return "object";
        if (value instanceof List<?>) return "array";
        if (value instanceof String) return "string";
        if (value instanceof Boolean) return "boolean";
        if (value instanceof Number) return "number";
        return value.getClass().getSimpleName();
    }
}
