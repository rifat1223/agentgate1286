package io.agentgate.gateway.identity;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Token endpoint for agents. Accepts client credentials either as form fields or as HTTP Basic
 * (client_secret_basic). Errors follow RFC 6749 section 5.2.
 */
@RestController
@Tag(name = "OAuth2", description = "Client-credentials tokens for agents")
public class TokenController {

    private final TokenService tokens;
    private final RSAKey signingKey;

    public TokenController(TokenService tokens, RSAKey signingKey) {
        this.tokens = tokens;
        this.signingKey = signingKey;
    }

    @Operation(summary = "Issue an access token (grant_type=client_credentials)")
    @PostMapping(path = "/oauth2/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> token(
            @RequestParam("grant_type") String grantType,
            @RequestParam(name = "client_id", required = false) String clientId,
            @RequestParam(name = "client_secret", required = false) String clientSecret,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {

        if (!"client_credentials".equals(grantType)) {
            return error(HttpStatus.BAD_REQUEST, "unsupported_grant_type", "Only client_credentials is supported");
        }
        if (authorization != null && authorization.startsWith("Basic ")) {
            String decoded = new String(Base64.getDecoder().decode(authorization.substring(6)), StandardCharsets.UTF_8);
            int colon = decoded.indexOf(':');
            if (colon > 0) {
                clientId = decoded.substring(0, colon);
                clientSecret = decoded.substring(colon + 1);
            }
        }
        Optional<TokenService.IssuedToken> issued = tokens.issue(clientId, clientSecret);
        if (issued.isEmpty()) {
            return error(HttpStatus.UNAUTHORIZED, "invalid_client", "Unknown client, wrong secret or disabled agent");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", issued.get().accessToken());
        body.put("token_type", "Bearer");
        body.put("expires_in", issued.get().expiresInSeconds());
        body.put("scope", issued.get().scope());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @Operation(summary = "Public signing keys (JWK Set) so other services can verify agent tokens")
    @GetMapping(path = "/oauth2/jwks", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> jwks() {
        return new JWKSet(signingKey.toPublicJWK()).toJSONObject();
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String description) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(Map.of("error", code, "error_description", description));
    }
}
