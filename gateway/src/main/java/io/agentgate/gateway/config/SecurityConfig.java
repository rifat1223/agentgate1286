package io.agentgate.gateway.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;

import io.agentgate.gateway.common.AgentGateProperties;

/**
 * One filter chain, three kinds of caller:
 * agents (Bearer JWT, scope "agent") use /mcp and /api/agent/**;
 * people (admin, approver, auditor) use the web pages with a login form, or the admin API with Basic auth;
 * everyone may reach the token endpoint, health checks and API docs.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final RequestMatcher MACHINE_PATHS = request -> {
        String path = request.getRequestURI();
        return path.startsWith("/mcp") || path.startsWith("/api/") || path.startsWith("/oauth2/")
                || path.startsWith("/actuator");
    };

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.ignoringRequestMatchers(MACHINE_PATHS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/oauth2/token", "/oauth2/jwks").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .requestMatchers("/login", "/css/**", "/error").permitAll()
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        .requestMatchers("/mcp", "/mcp/**", "/api/agent/**").hasAuthority("SCOPE_agent")
                        .requestMatchers("/api/approvals/**", "/ui/approvals/**").hasAnyRole("APPROVER", "ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/admin/audit/**").hasAnyRole("AUDITOR", "ADMIN")
                        .requestMatchers("/ui/audit/**").hasAnyRole("AUDITOR", "ADMIN")
                        .requestMatchers("/ui").hasAnyRole("ADMIN", "APPROVER", "AUDITOR")
                        .requestMatchers("/api/admin/**", "/ui/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()))
                .httpBasic(Customizer.withDefaults())
                .formLogin(form -> form.defaultSuccessUrl("/ui", true))
                .logout(Customizer.withDefaults())
                // Machines get a plain 401 instead of a redirect to the login page.
                .exceptionHandling(ex -> ex.defaultAuthenticationEntryPointFor(
                        new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED), MACHINE_PATHS));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** The three human roles. Passwords come from environment variables (C2). */
    @Bean
    UserDetailsService humanUsers(AgentGateProperties props, PasswordEncoder encoder) {
        AgentGateProperties.Security s = props.security();
        return new InMemoryUserDetailsManager(
                User.withUsername(s.adminUser()).password(encoder.encode(s.adminPassword())).roles("ADMIN").build(),
                User.withUsername(s.approverUser()).password(encoder.encode(s.approverPassword())).roles("APPROVER").build(),
                User.withUsername(s.auditorUser()).password(encoder.encode(s.auditorPassword())).roles("AUDITOR").build());
    }
}
