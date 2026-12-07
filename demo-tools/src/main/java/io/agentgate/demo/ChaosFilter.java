package io.agentgate.demo;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Simulates downstream trouble so the gateway's circuit breakers (FR10) can be demonstrated:
 * POST /chaos/down?seconds=30 makes every tool endpoint return 503 for that long.
 * Also adds the configured artificial latency (demo.latency-ms) to every tool call so the
 * QA2 load test has a realistic downstream to compare against.
 */
@Component
public class ChaosFilter extends OncePerRequestFilter {

    private final AtomicLong downUntil = new AtomicLong(0);
    private final long latencyMs;

    public ChaosFilter(@Value("${demo.latency-ms:20}") long latencyMs) {
        this.latencyMs = latencyMs;
    }

    public void goDown(long seconds) {
        downUntil.set(System.currentTimeMillis() + seconds * 1000);
    }

    public void recover() {
        downUntil.set(0);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/chaos") || path.startsWith("/actuator") || path.endsWith(".yaml");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (System.currentTimeMillis() < downUntil.get()) {
            response.sendError(503, "demo-tools is down (chaos mode)");
            return;
        }
        if (latencyMs > 0) {
            try {
                Thread.sleep(latencyMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        chain.doFilter(request, response);
    }
}
