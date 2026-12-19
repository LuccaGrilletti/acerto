package br.com.acerto.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * The business clock. Times are business-local (ADR-0005), so "today" and "now" come from the
 * configured zone, never from the server's default. Code takes a Clock so tests can fix the time.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    @Bean
    Clock clock(@Value("${acerto.time-zone}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
