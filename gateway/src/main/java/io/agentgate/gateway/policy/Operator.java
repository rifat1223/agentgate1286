package io.agentgate.gateway.policy;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Condition operators (Strategy): each constant knows how to test an argument value against the
 * rule's expected value. Type mismatches never match, so a string "2000" does not satisfy
 * "amount LTE 2000" and the call falls through to deny.
 */
public enum Operator {

    EQ {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            return actual != null && valueEquals(actual, expected);
        }
    },
    NE {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            return actual != null && !valueEquals(actual, expected);
        }
    },
    LT {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            Integer c = compare(actual, expected);
            return c != null && c < 0;
        }
    },
    LTE {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            Integer c = compare(actual, expected);
            return c != null && c <= 0;
        }
    },
    GT {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            Integer c = compare(actual, expected);
            return c != null && c > 0;
        }
    },
    GTE {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            Integer c = compare(actual, expected);
            return c != null && c >= 0;
        }
    },
    IN {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            if (actual == null || !(expected instanceof Collection<?> options)) return false;
            for (Object o : options) {
                if (valueEquals(actual, o)) return true;
            }
            return false;
        }
    },
    NOT_IN {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            return actual != null && expected instanceof Collection<?> && !IN.test(actual, expected, userId);
        }
    },
    /** Full-match regular expression against the string value. */
    MATCHES {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            if (!(actual instanceof String s) || expected == null) return false;
            return PATTERNS.computeIfAbsent(String.valueOf(expected), Pattern::compile).matcher(s).matches();
        }
    },
    /** The argument must equal the end user the agent acts for ("reads limited to own records"). */
    EQUALS_USER {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            return userId != null && !userId.isBlank() && actual instanceof String s && s.equals(userId);
        }
    },
    PRESENT {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            return actual != null;
        }
    },
    ABSENT {
        @Override
        boolean test(Object actual, Object expected, String userId) {
            return actual == null;
        }
    };

    private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();

    abstract boolean test(Object actual, Object expected, String userId);

    static boolean valueEquals(Object actual, Object expected) {
        if (actual instanceof Number a && expected instanceof Number e) {
            Integer c = compare(a, e);
            return c != null && c == 0;
        }
        if (actual instanceof Number || expected instanceof Number) return false;
        return Objects.equals(actual, expected);
    }

    /** Compares two numbers; returns null when either side is not a number. */
    static Integer compare(Object actual, Object expected) {
        if (!(actual instanceof Number a) || !(expected instanceof Number e)) return null;
        BigDecimal left = toDecimal(a);
        BigDecimal right = toDecimal(e);
        if (left == null || right == null) return null;
        return left.compareTo(right);
    }

    static BigDecimal toDecimal(Number n) {
        if (n instanceof BigDecimal b) return b;
        if (n instanceof Double d && (d.isNaN() || d.isInfinite())) return null;
        if (n instanceof Float f && (f.isNaN() || f.isInfinite())) return null;
        return new BigDecimal(n.toString());
    }
}
