package io.agentgate.gateway.limits;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/** Counts events in the last `window` (used for the blast-radius cap on write calls, FR6). */
final class SlidingWindowCounter {

    private final Duration window;
    private final Deque<Instant> events = new ArrayDeque<>();

    SlidingWindowCounter(Duration window) {
        this.window = window;
    }

    /** Records an event if fewer than `limit` happened in the window; returns false otherwise. */
    synchronized boolean tryRecord(Instant now, int limit) {
        Instant cutoff = now.minus(window);
        while (!events.isEmpty() && !events.peekFirst().isAfter(cutoff)) {
            events.pollFirst();
        }
        if (events.size() >= limit) return false;
        events.addLast(now);
        return true;
    }

    synchronized int count(Instant now) {
        Instant cutoff = now.minus(window);
        while (!events.isEmpty() && !events.peekFirst().isAfter(cutoff)) {
            events.pollFirst();
        }
        return events.size();
    }
}
