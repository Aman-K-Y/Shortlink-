package com.urlshortener.service;

import com.urlshortener.dto.ShortenRequest;
import com.urlshortener.dto.ShortenResponse;
import com.urlshortener.dto.UrlStatsResponse;
import com.urlshortener.exception.ShortCodeAlreadyExistsException;
import com.urlshortener.exception.UnauthorizedException;
import com.urlshortener.exception.UrlExpiredException;
import com.urlshortener.exception.UrlNotFoundException;
import com.urlshortener.model.UrlMapping;
import com.urlshortener.repository.UrlMappingRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;

@Service
@Slf4j
public class UrlService {

    private static final int MAX_RETRIES = 5;
    private static final String REDIS_PREFIX = "url:";
    private static final String REDIS_NULL_SENTINEL = "NULL";
    private static final long CACHE_TTL_HOURS = 1;

    private final UrlMappingRepository urlMappingRepository;
    private final Base62Service base62Service;
    private final StringRedisTemplate redisTemplate;
    private final MeterRegistry meterRegistry;

    @Value("${app.base-url}")
    private String baseUrl;

    @Autowired
    public UrlService(UrlMappingRepository urlMappingRepository, 
                      Base62Service base62Service, 
                      @Autowired(required = false) StringRedisTemplate redisTemplate, 
                      MeterRegistry meterRegistry) {
        this.urlMappingRepository = urlMappingRepository;
        this.base62Service = base62Service;
        this.redisTemplate = redisTemplate;
        this.meterRegistry = meterRegistry;
    }

    // ── Shorten ──────────────────────────────────────────────────────────────

    @Transactional
    public ShortenResponse shortenUrl(ShortenRequest request, Long userId) {
        String shortCode;

        if (request.getCustomAlias() != null && !request.getCustomAlias().isBlank()) {
            // Custom alias — check conflict
            if (urlMappingRepository.existsByShortCode(request.getCustomAlias())) {
                throw new ShortCodeAlreadyExistsException(request.getCustomAlias());
            }
            shortCode = request.getCustomAlias();
        } else {
            // Generate clean domain-based short code (e.g. railway-x) with retry
            shortCode = generateUniqueCode(request.getLongUrl());
        }

        LocalDateTime expiryDate = null;
        if (request.getExpiryDays() != null && request.getExpiryDays() > 0) {
            expiryDate = LocalDateTime.now().plusDays(request.getExpiryDays());
        }

        UrlMapping mapping = UrlMapping.builder()
                .originalUrl(request.getLongUrl())
                .shortCode(shortCode)
                .expiryDate(expiryDate)
                .userId(userId)
                .build();

        mapping = urlMappingRepository.save(mapping);
        cacheUrl(shortCode, request.getLongUrl());

        log.info("Shortened URL: {} → {}", request.getLongUrl(), shortCode);
        meterRegistry.counter("urls.created").increment();

        return toShortenResponse(mapping);
    }

    // ── Resolve (redirect) ────────────────────────────────────────────────────

    @Transactional
    public String resolveUrl(String shortCode) {
        // 1. Check Redis cache
        if (redisTemplate != null) {
            try {
                String cached = redisTemplate.opsForValue().get(REDIS_PREFIX + shortCode);
                if (cached != null) {
                    if (REDIS_NULL_SENTINEL.equals(cached)) {
                        log.debug("Cache null-hit for code: {}", shortCode);
                        meterRegistry.counter("urls.not_found").increment();
                        throw new UrlNotFoundException(shortCode);
                    }
                    log.debug("Cache hit for code: {}", shortCode);
                    incrementClickAsync(shortCode);
                    meterRegistry.counter("urls.redirected").increment();
                    return cached;
                }
            } catch (DataAccessException e) {
                log.warn("Redis unavailable while resolving {}: {}", shortCode, e.getMessage());
            }
        }

        // 2. Fallback to DB
        UrlMapping mapping = urlMappingRepository.findByShortCode(shortCode)
                .orElseThrow(() -> {
                    // Cache negative result to prevent DB hammering
                    if (redisTemplate != null) {
                        try {
                            redisTemplate.opsForValue().set(
                                REDIS_PREFIX + shortCode, REDIS_NULL_SENTINEL, 5, TimeUnit.MINUTES);
                        } catch (DataAccessException e) {
                            log.warn("Redis unavailable while caching miss for {}: {}", shortCode, e.getMessage());
                        }
                    }
                    meterRegistry.counter("urls.not_found").increment();
                    return new UrlNotFoundException(shortCode);
                });

        // 3. Check expiry
        if (mapping.getExpiryDate() != null && mapping.getExpiryDate().isBefore(LocalDateTime.now())) {
            throw new UrlExpiredException(shortCode);
        }

        // 4. Cache and return
        cacheUrl(shortCode, mapping.getOriginalUrl());
        urlMappingRepository.incrementClickCount(shortCode);
        meterRegistry.counter("urls.redirected").increment();

        return mapping.getOriginalUrl();
    }

    // ── Stats ─────────────────────────────────────────────────────────────────

    public UrlStatsResponse getStats(String shortCode) {
        UrlMapping mapping = urlMappingRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new UrlNotFoundException(shortCode));
        return toStatsResponse(mapping);
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    @Transactional
    public void deleteUrl(String shortCode, Long requestingUserId) {
        UrlMapping mapping = urlMappingRepository.findByShortCode(shortCode)
                .orElseThrow(() -> new UrlNotFoundException(shortCode));

        // Only the owner or an unauthenticated owner (userId null) can delete their URLs
        if (mapping.getUserId() != null && !mapping.getUserId().equals(requestingUserId)) {
            throw new UnauthorizedException("You do not own this short URL");
        }

        urlMappingRepository.delete(mapping);
        // Evict from cache
        if (redisTemplate != null) {
            try {
                redisTemplate.delete(REDIS_PREFIX + shortCode);
            } catch (DataAccessException e) {
                log.warn("Redis unavailable while evicting {}: {}", shortCode, e.getMessage());
            }
        }
        log.info("Deleted URL mapping: {}", shortCode);
    }

    // ── My URLs ───────────────────────────────────────────────────────────────

    public List<ShortenResponse> getUserUrls(Long userId) {
        return urlMappingRepository.findByUserIdOrderByCreatedAtDesc(userId)
                .stream()
                .map(this::toShortenResponse)
                .collect(Collectors.toList());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String generateUniqueCode(String longUrl) {
        String slug = base62Service.extractDomainSlug(longUrl);
        for (int suffixLength = 1; suffixLength <= 3; suffixLength++) {
            for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
                String code = slug + "-" + base62Service.generateRandomLetters(suffixLength);
                if (!urlMappingRepository.existsByShortCode(code)) {
                    return code;
                }
            }
        }
        // Final fallback with longer letter-only suffix to avoid collisions
        return slug + "-" + base62Service.generateRandomLetters(4);
    }

    private void cacheUrl(String shortCode, String originalUrl) {
        if (redisTemplate != null) {
            try {
                redisTemplate.opsForValue().set(
                    REDIS_PREFIX + shortCode, originalUrl, CACHE_TTL_HOURS, TimeUnit.HOURS);
            } catch (DataAccessException e) {
                log.warn("Redis unavailable while caching {}: {}", shortCode, e.getMessage());
            }
        }
    }

    @Transactional
    protected void incrementClickAsync(String shortCode) {
        try {
            urlMappingRepository.incrementClickCount(shortCode);
        } catch (Exception e) {
            log.warn("Failed to increment click count for {}: {}", shortCode, e.getMessage());
        }
    }

    private ShortenResponse toShortenResponse(UrlMapping mapping) {
        return ShortenResponse.builder()
                .shortCode(mapping.getShortCode())
                .shortUrl(getBaseUrl() + "/" + mapping.getShortCode())
                .originalUrl(mapping.getOriginalUrl())
                .createdAt(mapping.getCreatedAt())
                .expiryDate(mapping.getExpiryDate())
                .build();
    }

    private UrlStatsResponse toStatsResponse(UrlMapping mapping) {
        return UrlStatsResponse.builder()
                .shortCode(mapping.getShortCode())
                .shortUrl(getBaseUrl() + "/" + mapping.getShortCode())
                .originalUrl(mapping.getOriginalUrl())
                .clickCount(mapping.getClickCount())
                .createdAt(mapping.getCreatedAt())
                .expiryDate(mapping.getExpiryDate())
                .build();
    }

    private String getBaseUrl() {
        String configuredBaseUrl = baseUrl == null ? "" : baseUrl.trim();
        if (configuredBaseUrl.isBlank() || configuredBaseUrl.contains("localhost")) {
            String railwayDomain = System.getenv("RAILWAY_PUBLIC_DOMAIN");
            if (railwayDomain != null && !railwayDomain.isBlank()) {
                return "https://" + railwayDomain.trim().replaceAll("/+$", "");
            }
        }
        return configuredBaseUrl.replaceAll("/+$", "");
    }
}
