package io.agentgate.gateway.policy;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * The custom Spring Security AuthorizationManager for tool calls. Spring Security already proved
 * who the agent is (JWT); this manager decides whether that agent may make this particular call.
 * The agent id is taken from the token, never from the request, so a caller cannot claim to be
 * another agent.
 */
@Configuration
public class PolicyAuthorizationConfig {

    @Bean
    AuthorizationManager<PolicyRequest> toolCallAuthorizationManager(PolicyCache cache) {
        // Written as a lambda so it implements whichever single abstract method the
        // AuthorizationManager interface declares in the Spring Security version on the classpath.
        return (authentication, request) -> {
            Authentication auth = authentication.get();
            if (auth == null || !auth.isAuthenticated()) {
                return new PolicyAuthorizationDecision(new PolicyDecision(false, PolicyDecision.DEFAULT_DENY,
                        "Not authenticated", cache.activeVersion(), null, null));
            }
            if (auth instanceof JwtAuthenticationToken jwt && !jwt.getToken().getSubject().equals(request.agentId())) {
                return new PolicyAuthorizationDecision(new PolicyDecision(false, PolicyDecision.DEFAULT_DENY,
                        "Token subject does not match the calling agent", cache.activeVersion(), null, null));
            }
            return new PolicyAuthorizationDecision(cache.decide(request));
        };
    }
}
