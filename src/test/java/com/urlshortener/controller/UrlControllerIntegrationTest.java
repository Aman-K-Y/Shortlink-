package com.urlshortener.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.config.TestRedisConfig;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.urlshortener.dto.ShortenRequest;

import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
@Import(TestRedisConfig.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("URL Controller Integration Tests")
class UrlControllerIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("urlshortener_test")
            .withUsername("testuser")
            .withPassword("testpass");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",           postgres::getJdbcUrl);
        registry.add("spring.datasource.username",      postgres::getUsername);
        registry.add("spring.datasource.password",      postgres::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto",   () -> "validate");
        registry.add("spring.jpa.database-platform",    () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled",            () -> "true");
        registry.add("spring.flyway.locations",          () -> "classpath:db/migration");
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private static String savedShortCode;

    @Test
    @Order(1)
    @DisplayName("POST /api/shorten should return 201 with short URL")
    void shouldShortenUrl() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.example.com/integration/test");

        MvcResult result = mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").isNotEmpty())
                .andExpect(jsonPath("$.shortUrl").value(containsString("/")))
                .andExpect(jsonPath("$.originalUrl").value("https://www.example.com/integration/test"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        savedShortCode = objectMapper.readTree(body).get("shortCode").asText();
    }

    @Test
    @Order(2)
    @DisplayName("POST /api/shorten with custom alias should use that alias")
    void shouldShortenWithCustomAlias() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.google.com");
        req.setCustomAlias("my-test");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("my-test"));
    }

    @Test
    @Order(3)
    @DisplayName("POST /api/shorten with same alias should return 409 Conflict")
    void shouldReturn409OnDuplicateAlias() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://duplicate.com");
        req.setCustomAlias("my-test");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Conflict"));
    }

    @Test
    @Order(4)
    @DisplayName("GET /{shortCode} should redirect 302 to original URL")
    void shouldRedirectToOriginalUrl() throws Exception {
        Assumptions.assumeTrue(savedShortCode != null, "Skipped: no short code from previous test");
        mockMvc.perform(get("/" + savedShortCode))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://www.example.com/integration/test"));
    }

    @Test
    @Order(5)
    @DisplayName("GET /api/stats/{shortCode} should return stats")
    void shouldReturnStats() throws Exception {
        Assumptions.assumeTrue(savedShortCode != null, "Skipped: no short code from previous test");
        mockMvc.perform(get("/api/stats/" + savedShortCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value(savedShortCode))
                .andExpect(jsonPath("$.clickCount").isNumber());
    }

    @Test
    @Order(6)
    @DisplayName("GET /{shortCode} for unknown code should return 404")
    void shouldReturn404ForUnknownCode() throws Exception {
        mockMvc.perform(get("/xxxxxxxx"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    @Order(7)
    @DisplayName("POST /api/shorten with invalid URL should return 400")
    void shouldReturn400ForInvalidUrl() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("not-a-url");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.longUrl").exists());
    }
}
