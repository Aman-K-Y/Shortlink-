package com.urlshortener.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.*;

@DisplayName("JwtService Unit Tests")
class JwtServiceTest {

    private JwtService jwtService;

    private static final String SECRET =
            "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";
    private static final long   EXPIRATION_MS         = 86_400_000L;  // 24 h
    private static final long   REFRESH_EXPIRATION_MS = 604_800_000L; // 7 days

    @BeforeEach
    void setUp() {
        jwtService = new JwtService();
        ReflectionTestUtils.setField(jwtService, "secretKey",            SECRET);
        ReflectionTestUtils.setField(jwtService, "expirationMs",         EXPIRATION_MS);
        ReflectionTestUtils.setField(jwtService, "refreshExpirationMs",  REFRESH_EXPIRATION_MS);
    }

    @Test
    @DisplayName("generateAccessToken should produce a non-blank token")
    void shouldGenerateAccessToken() {
        String token = jwtService.generateAccessToken("user@example.com");
        assertThat(token).isNotBlank();
    }

    @Test
    @DisplayName("extractEmail should return the correct subject")
    void shouldExtractEmail() {
        String token = jwtService.generateAccessToken("user@example.com");
        assertThat(jwtService.extractEmail(token)).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("isTokenValid should return true for fresh token")
    void shouldBeValidForFreshToken() {
        String token = jwtService.generateAccessToken("user@example.com");
        assertThat(jwtService.isTokenValid(token, "user@example.com")).isTrue();
    }

    @Test
    @DisplayName("isTokenValid should return false for wrong email")
    void shouldBeInvalidForWrongEmail() {
        String token = jwtService.generateAccessToken("user@example.com");
        assertThat(jwtService.isTokenValid(token, "other@example.com")).isFalse();
    }

    @Test
    @DisplayName("isTokenExpired should return false for fresh token")
    void shouldNotBeExpiredForFreshToken() {
        String token = jwtService.generateAccessToken("user@example.com");
        assertThat(jwtService.isTokenExpired(token)).isFalse();
    }

    @Test
    @DisplayName("generateRefreshToken should produce a valid token")
    void shouldGenerateRefreshToken() {
        String refresh = jwtService.generateRefreshToken("user@example.com");
        assertThat(refresh).isNotBlank();
        assertThat(jwtService.extractEmail(refresh)).isEqualTo("user@example.com");
    }

    @Test
    @DisplayName("isTokenValid should return false for expired token")
    void shouldBeInvalidForExpiredToken() throws Exception {
        // Override expiration to 1 ms
        ReflectionTestUtils.setField(jwtService, "expirationMs", 1L);
        String token = jwtService.generateAccessToken("user@example.com");
        Thread.sleep(10);
        assertThat(jwtService.isTokenValid(token, "user@example.com")).isFalse();
    }
}
