package com.urlshortener.config;

import org.mockito.Mockito;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Replaces Redis with a no-op mock for integration tests so Docker is not required for Redis.
 * Postgres still runs via Testcontainers.
 */
@TestConfiguration
public class TestRedisConfig {

    @Bean
    @Primary
    public StringRedisTemplate mockStringRedisTemplate() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);

        when(template.opsForValue()).thenReturn(valueOps);
        // Simulate cache miss for all keys — forces DB lookup
        when(valueOps.get(anyString())).thenReturn(null);
        // Do nothing on set / delete
        doNothing().when(valueOps).set(anyString(), anyString(), anyLong(), any());
        when(template.delete(anyString())).thenReturn(true);

        return template;
    }
}
