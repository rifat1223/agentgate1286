package io.agentgate.gateway.identity;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import io.agentgate.gateway.common.AgentGateProperties;

/**
 * OAuth2 client-credentials grant (RFC 6749 section 4.4) for agents (FR2). Checks the client
 * secret against the stored BCrypt hash and issues a short-lived RS256 JWT with scope "agent".
 */
@Service
public class TokenService {

    public record IssuedToken(String accessToken, long expiresInSeconds, String scope) {
    }

    private final AgentRepository agents;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder encoder;
    private final AgentGateProperties.Security config;

    public TokenService(AgentRepository agents, PasswordEncoder passwordEncoder, JwtEncoder encoder,
                        AgentGateProperties props) {
        this.agents = agents;
        this.passwordEncoder = passwordEncoder;
        this.encoder = encoder;
        this.config = props.security();
    }

    public Optional<IssuedToken> issue(String clientId, String clientSecret) {
        if (clientId == null || clientSecret == null) return Optional.empty();
        Optional<Agent> found = agents.findById(clientId);
        if (found.isEmpty()) {
            passwordEncoder.matches(clientSecret, DUMMY_HASH); // same timing for unknown clients
            return Optional.empty();
        }
        Agent agent = found.get();
        if (!agent.isEnabled() || !passwordEncoder.matches(clientSecret, agent.getSecretHash())) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(config.issuer())
                .subject(agent.getClientId())
                .issuedAt(now)
                .expiresAt(now.plus(config.tokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim("scope", "agent")
                .claim("clearance", agent.getClearance().name())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return Optional.of(new IssuedToken(token, config.tokenTtl().toSeconds(), "agent"));
    }

    // BCrypt hash of a random string; only used to equalise response time.
    private static final String DUMMY_HASH = "{bcrypt}$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5BWX4Z9sJ7lKdvn0sRAq6PZ0j1J0i";
}
