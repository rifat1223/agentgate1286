package io.agentgate.gateway.common;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** A shared clock so time-based rules (grace periods, windows, expiry) can be tested with a fixed clock. */
@Configuration
public class ClockConfig {
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
