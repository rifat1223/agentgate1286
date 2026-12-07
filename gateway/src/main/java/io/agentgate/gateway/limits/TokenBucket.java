package io.agentgate.gateway.limits;

/** Classic token bucket: holds up to `capacity` tokens and refills `ratePerSecond` tokens a second. */
final class TokenBucket {

    private final double capacity;
    private final double ratePerNano;
    private double tokens;
    private long lastRefill;

    TokenBucket(int ratePerSecond, long nowNanos) {
        this.capacity = ratePerSecond;
        this.ratePerNano = ratePerSecond / 1_000_000_000.0;
        this.tokens = ratePerSecond;
        this.lastRefill = nowNanos;
    }

    synchronized boolean tryConsume(long nowNanos) {
        long elapsed = Math.max(0, nowNanos - lastRefill);
        tokens = Math.min(capacity, tokens + elapsed * ratePerNano);
        lastRefill = nowNanos;
        if (tokens >= 1.0) {
            tokens -= 1.0;
            return true;
        }
        return false;
    }

    double capacity() {
        return capacity;
    }
}
