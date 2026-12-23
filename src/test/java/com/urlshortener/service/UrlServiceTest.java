package com.urlshortener.service;

import com.urlshortener.dto.ShortenRequest;
import com.urlshortener.dto.ShortenResponse;
import com.urlshortener.exception.ShortCodeAlreadyExistsException;
import com.urlshortener.exception.UrlNotFoundException;
import com.urlshortener.model.UrlMapping;
import com.urlshortener.repository.UrlMappingRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("UrlService Unit Tests")
class UrlServiceTest {

    @Mock private UrlMappingRepository urlMappingRepository;
    @Mock private StringRedisTemplate  redisTemplate;
    @Mock private ValueOperations<String, String> valueOps;

    private UrlService urlService;
    private MeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        urlService = new UrlService(urlMappingRepository, new Base62Service(), redisTemplate, meterRegistry);
        ReflectionTestUtils.setField(urlService, "baseUrl", "http://localhost:8080");

        // Pre-register counters
        meterRegistry.counter("urls.created");
        meterRegistry.counter("urls.redirected");
        meterRegistry.counter("urls.not_found");

        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    // ── shortenUrl ────────────────────────────────────────────────────────

    @Nested
    @DisplayName("shortenUrl()")
    class ShortenUrl {

        @Test
        @DisplayName("should generate a short code and return a response")
        void shouldShortenUrl() {
            ShortenRequest req = new ShortenRequest();
            req.setLongUrl("https://example.com/some/long/path");

            when(urlMappingRepository.existsByShortCode(anyString())).thenReturn(false);
            when(urlMappingRepository.save(any(UrlMapping.class))).thenAnswer(inv -> {
                UrlMapping m = inv.getArgument(0);
                m.setCreatedAt(LocalDateTime.now());
                return m;
            });

            ShortenResponse response = urlService.shortenUrl(req, null);

            assertThat(response.getShortCode()).isNotBlank();
            assertThat(response.getShortUrl()).startsWith("http://localhost:8080/");
            assertThat(response.getOriginalUrl()).isEqualTo("https://example.com/some/long/path");
            verify(urlMappingRepository).save(any(UrlMapping.class));
        }

        @Test
        @DisplayName("should use custom alias when provided")
        void shouldUseCustomAlias() {
            ShortenRequest req = new ShortenRequest();
            req.setLongUrl("https://example.com");
            req.setCustomAlias("my-alias");

            when(urlMappingRepository.existsByShortCode("my-alias")).thenReturn(false);
            when(urlMappingRepository.save(any())).thenAnswer(inv -> {
                UrlMapping m = inv.getArgument(0);
                m.setCreatedAt(LocalDateTime.now());
                return m;
            });

            ShortenResponse response = urlService.shortenUrl(req, null);

            assertThat(response.getShortCode()).isEqualTo("my-alias");
        }

        @Test
        @DisplayName("should throw ShortCodeAlreadyExistsException when custom alias is taken")
        void shouldThrowOnDuplicateAlias() {
            ShortenRequest req = new ShortenRequest();
            req.setLongUrl("https://example.com");
            req.setCustomAlias("taken");

            when(urlMappingRepository.existsByShortCode("taken")).thenReturn(true);

            assertThatThrownBy(() -> urlService.shortenUrl(req, null))
                    .isInstanceOf(ShortCodeAlreadyExistsException.class)
                    .hasMessageContaining("taken");
        }

        @Test
        @DisplayName("should set expiry date when expiryDays is provided")
        void shouldSetExpiryDate() {
            ShortenRequest req = new ShortenRequest();
            req.setLongUrl("https://example.com");
            req.setExpiryDays(7);

            when(urlMappingRepository.existsByShortCode(anyString())).thenReturn(false);
            when(urlMappingRepository.save(any())).thenAnswer(inv -> {
                UrlMapping m = inv.getArgument(0);
                m.setCreatedAt(LocalDateTime.now());
                return m;
            });

            ShortenResponse response = urlService.shortenUrl(req, null);

            assertThat(response.getExpiryDate()).isNotNull();
            assertThat(response.getExpiryDate()).isAfter(LocalDateTime.now().plusDays(6));
        }

        @Test
        @DisplayName("should still shorten when Redis is unavailable")
        void shouldShortenWhenRedisIsUnavailable() {
            ShortenRequest req = new ShortenRequest();
            req.setLongUrl("https://example.com");

            when(urlMappingRepository.existsByShortCode(anyString())).thenReturn(false);
            when(urlMappingRepository.save(any(UrlMapping.class))).thenAnswer(inv -> {
                UrlMapping m = inv.getArgument(0);
                m.setCreatedAt(LocalDateTime.now());
                return m;
            });
            doThrow(new RedisConnectionFailureException("Redis unavailable"))
                    .when(valueOps).set(anyString(), anyString(), anyLong(), eq(TimeUnit.HOURS));

            ShortenResponse response = urlService.shortenUrl(req, null);

            assertThat(response.getShortCode()).isNotBlank();
        }

        @Test
        @DisplayName("should generate clean domain-based code without numbers")
        void shouldGenerateDomainBasedCode() {
            ShortenRequest req = new ShortenRequest();
            req.setLongUrl("https://railway.com/project/dc013657/service/42b3ff2c");

            when(urlMappingRepository.existsByShortCode(anyString())).thenReturn(false);
            when(urlMappingRepository.save(any(UrlMapping.class))).thenAnswer(inv -> {
                UrlMapping m = inv.getArgument(0);
                m.setCreatedAt(LocalDateTime.now());
                return m;
            });

            ShortenResponse response = urlService.shortenUrl(req, null);

            assertThat(response.getShortCode()).matches("^railway-[a-z]$");
        }

        @Test
        @DisplayName("should strip www and handle second-level TLDs in generated code")
        void shouldStripWwwAndHandleSecondLevelTld() {
            Base62Service base62 = new Base62Service();
            assertThat(base62.extractDomainSlug("https://www.google.com/search?q=test")).isEqualTo("google");
            assertThat(base62.extractDomainSlug("https://news.bbc.co.uk/world")).isEqualTo("bbc");
            assertThat(base62.extractDomainSlug("http://127.0.0.1:8080/test")).isEqualTo("link");
        }

        @Test
        @DisplayName("should widen letter suffix when single-letter codes collide")
        void shouldWidenSuffixOnCollision() {
            ShortenRequest req = new ShortenRequest();
            req.setLongUrl("https://railway.com/app");

            when(urlMappingRepository.existsByShortCode(anyString()))
                    .thenAnswer(inv -> inv.getArgument(0, String.class).length() == "railway-a".length());
            when(urlMappingRepository.save(any(UrlMapping.class))).thenAnswer(inv -> {
                UrlMapping m = inv.getArgument(0);
                m.setCreatedAt(LocalDateTime.now());
                return m;
            });

            ShortenResponse response = urlService.shortenUrl(req, null);

            assertThat(response.getShortCode()).matches("^railway-[a-z]{2}$");
        }
    }

    // ── resolveUrl ────────────────────────────────────────────────────────

    @Nested
    @DisplayName("resolveUrl()")
    class ResolveUrl {

        @Test
        @DisplayName("should return URL from Redis cache when cached")
        void shouldReturnFromCache() {
            when(valueOps.get("url:abc123")).thenReturn("https://example.com");

            String result = urlService.resolveUrl("abc123");

            assertThat(result).isEqualTo("https://example.com");
            verify(urlMappingRepository, never()).findByShortCode(anyString());
        }

        @Test
        @DisplayName("should fall back to DB and cache result on cache miss")
        void shouldFallBackToDb() {
            when(valueOps.get("url:abc123")).thenReturn(null);
            UrlMapping mapping = UrlMapping.builder()
                    .shortCode("abc123")
                    .originalUrl("https://example.com")
                    .clickCount(0L)
                    .build();
            when(urlMappingRepository.findByShortCode("abc123")).thenReturn(Optional.of(mapping));

            String result = urlService.resolveUrl("abc123");

            assertThat(result).isEqualTo("https://example.com");
            verify(valueOps).set(eq("url:abc123"), eq("https://example.com"), eq(1L), eq(TimeUnit.HOURS));
        }

        @Test
        @DisplayName("should fall back to the database when Redis reads fail")
        void shouldFallBackToDbWhenRedisFails() {
            when(valueOps.get("url:abc123"))
                    .thenThrow(new RedisConnectionFailureException("Redis unavailable"));
            UrlMapping mapping = UrlMapping.builder()
                    .shortCode("abc123")
                    .originalUrl("https://example.com")
                    .clickCount(0L)
                    .build();
            when(urlMappingRepository.findByShortCode("abc123")).thenReturn(Optional.of(mapping));

            String result = urlService.resolveUrl("abc123");

            assertThat(result).isEqualTo("https://example.com");
        }

        @Test
        @DisplayName("should throw UrlNotFoundException when code is not found")
        void shouldThrowWhenNotFound() {
            when(valueOps.get("url:notexist")).thenReturn(null);
            when(urlMappingRepository.findByShortCode("notexist")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> urlService.resolveUrl("notexist"))
                    .isInstanceOf(UrlNotFoundException.class)
                    .hasMessageContaining("notexist");
        }

        @Test
        @DisplayName("should throw UrlExpiredException when URL is expired")
        void shouldThrowWhenExpired() {
            when(valueOps.get("url:expired")).thenReturn(null);
            UrlMapping mapping = UrlMapping.builder()
                    .shortCode("expired")
                    .originalUrl("https://example.com")
                    .expiryDate(LocalDateTime.now().minusDays(1))
                    .clickCount(0L)
                    .build();
            when(urlMappingRepository.findByShortCode("expired")).thenReturn(Optional.of(mapping));

            assertThatThrownBy(() -> urlService.resolveUrl("expired"))
                    .isInstanceOf(com.urlshortener.exception.UrlExpiredException.class);
        }
    }

    // ── deleteUrl ─────────────────────────────────────────────────────────

    @Nested
    @DisplayName("deleteUrl()")
    class DeleteUrl {

        @Test
        @DisplayName("should delete URL and evict cache when user is owner")
        void shouldDeleteWhenOwner() {
            UrlMapping mapping = UrlMapping.builder()
                    .shortCode("abc123")
                    .originalUrl("https://example.com")
                    .userId(1L)
                    .clickCount(0L)
                    .build();
            when(urlMappingRepository.findByShortCode("abc123")).thenReturn(Optional.of(mapping));

            urlService.deleteUrl("abc123", 1L);

            verify(urlMappingRepository).delete(mapping);
            verify(redisTemplate).delete("url:abc123");
        }

        @Test
        @DisplayName("should throw UnauthorizedException when user is not owner")
        void shouldThrowWhenNotOwner() {
            UrlMapping mapping = UrlMapping.builder()
                    .shortCode("abc123")
                    .originalUrl("https://example.com")
                    .userId(1L)
                    .clickCount(0L)
                    .build();
            when(urlMappingRepository.findByShortCode("abc123")).thenReturn(Optional.of(mapping));

            assertThatThrownBy(() -> urlService.deleteUrl("abc123", 99L))
                    .isInstanceOf(com.urlshortener.exception.UnauthorizedException.class);
        }
    }
}
