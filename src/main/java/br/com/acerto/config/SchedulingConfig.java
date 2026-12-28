package br.com.acerto.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on the timers of {@code @Scheduled} methods. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfig {
}
