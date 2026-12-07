package io.agentgate.gateway.downstream;

/**
 * A downstream failure that should count against the tool's circuit breaker:
 * timeouts, connection errors and 5xx responses. A 4xx is the caller's fault and is returned
 * to the agent as an error result instead.
 */
public class DownstreamException extends RuntimeException {
    public DownstreamException(String message, Throwable cause) {
        super(message, cause);
    }

    public DownstreamException(String message) {
        super(message);
    }
}
