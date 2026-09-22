package com.urlshortener.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MetricsConfig {

    /**
     * Pre-register the counters so they appear in /actuator/metrics
     * even before any events occur (avoids 404 on first scrape).
     */
    @Bean
    public Counter urlsCreatedCounter(MeterRegistry registry) {
        return Counter.builder("urls.created")
                .description("Total number of URLs shortened")
                .register(registry);
    }

    @Bean
    public Counter urlsRedirectedCounter(MeterRegistry registry) {
        return Counter.builder("urls.redirected")
                .description("Total number of redirect hits")
                .register(registry);
    }

    @Bean
    public Counter urlsNotFoundCounter(MeterRegistry registry) {
        return Counter.builder("urls.not_found")
                .description("Total number of short-code misses")
                .register(registry);
    }
}
