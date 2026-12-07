package io.agentgate.gateway.seed;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings for the demo seeder (profile "demo"). */
@ConfigurationProperties("agentgate.demo")
public record DemoProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("http://localhost:8081") String toolsBaseUrl,
        String supportBotSecret,
        String opsBotSecret,
        String analyticsBotSecret) {
}
