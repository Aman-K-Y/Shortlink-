package com.urlshortener.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.config.TestRedisConfig;
import com.urlshortener.dto.ShortenRequest;
import com.urlshortener.dto.RegisterRequest;
import com.urlshortener.dto.LoginRequest;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Slice integration tests running against H2 (no Docker required).
 * Uses the test application.yml (H2 + no Redis + Flyway disabled).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(TestRedisConfig.class)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("URL Controller — H2 Integration Tests")
class UrlControllerH2IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private static String savedShortCode;
    private static String authToken;

    // ── Auth setup ────────────────────────────────────────────────────────

    @Test
    @Order(0)
    @DisplayName("Register a test user and capture token")
    void registerUser() throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("integration@example.com");
        req.setPassword("password123");

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        authToken = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("accessToken").asText();
    }

    // ── URL shortening ────────────────────────────────────────────────────

    @Test
    @Order(1)
    @DisplayName("POST /api/shorten returns 201 with short URL")
    void shouldShortenUrl() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.example.com/a/very/long/path");

        MvcResult result = mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").isNotEmpty())
                .andExpect(jsonPath("$.shortUrl").value(containsString("/")))
                .andExpect(jsonPath("$.originalUrl").value("https://www.example.com/a/very/long/path"))
                .andReturn();

        savedShortCode = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("shortCode").asText();
    }

    @Test
    @Order(2)
    @DisplayName("POST /api/shorten with custom alias uses that alias")
    void shouldShortenWithCustomAlias() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.google.com");
        req.setCustomAlias("h2-test");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("h2-test"));
    }

    @Test
    @Order(17)
    @DisplayName("POST /api/shorten with 1-char custom alias returns 201 and redirects")
    void shouldShortenWithSingleCharAlias() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.example.com/single-char");
        req.setCustomAlias("a");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("a"));

        mockMvc.perform(get("/a"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://www.example.com/single-char"));
    }

    @Test
    @Order(3)
    @DisplayName("POST /api/shorten duplicate custom alias returns 409")
    void shouldReturn409OnDuplicateAlias() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://duplicate.com");
        req.setCustomAlias("h2-test");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Conflict"));
    }

    @Test
    @Order(4)
    @DisplayName("GET /{shortCode} returns 302 redirect")
    void shouldRedirect() throws Exception {
        Assumptions.assumeTrue(savedShortCode != null, "Needs shortCode from Order(1)");
        mockMvc.perform(get("/" + savedShortCode))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://www.example.com/a/very/long/path"));
    }

    @Test
    @Order(5)
    @DisplayName("GET /api/stats/{shortCode} returns click stats")
    void shouldReturnStats() throws Exception {
        Assumptions.assumeTrue(savedShortCode != null, "Needs shortCode from Order(1)");
        mockMvc.perform(get("/api/stats/" + savedShortCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value(savedShortCode))
                .andExpect(jsonPath("$.clickCount").isNumber());
    }

    @Test
    @Order(6)
    @DisplayName("GET /unknown-code returns 404")
    void shouldReturn404ForUnknownCode() throws Exception {
        mockMvc.perform(get("/xxxxxxxxxx"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Not Found"));
    }

    @Test
    @Order(7)
    @DisplayName("POST /api/shorten with invalid URL returns 400 with field errors")
    void shouldReturn400ForInvalidUrl() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("not-a-url");

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.longUrl").exists());
    }

    @Test
    @Order(8)
    @DisplayName("POST /api/shorten with expiry sets expiryDate")
    void shouldSetExpiryDate() throws Exception {
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.example.com/expiry-test");
        req.setExpiryDays(30);

        mockMvc.perform(post("/api/shorten")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expiryDate").isNotEmpty());
    }

    @Test
    @Order(9)
    @DisplayName("GET /api/my-urls with valid token returns the user's URLs")
    void shouldListMyUrlsWhenAuthenticated() throws Exception {
        Assumptions.assumeTrue(authToken != null, "Needs auth token from Order(0)");

        // First shorten as authenticated user
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.authenticated-user.com");
        mockMvc.perform(post("/api/shorten")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Now list
        mockMvc.perform(get("/api/my-urls")
                        .header("Authorization", "Bearer " + authToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(greaterThanOrEqualTo(1)));
    }

    @Test
    @Order(10)
    @DisplayName("GET /api/my-urls without token returns 403")
    void shouldReturn403WithoutToken() throws Exception {
        mockMvc.perform(get("/api/my-urls"))
                .andExpect(status().isForbidden());
    }

    // ── Auth endpoints ────────────────────────────────────────────────────

    @Test
    @Order(11)
    @DisplayName("POST /api/auth/login with correct credentials returns 200")
    void shouldLogin() throws Exception {
        LoginRequest req = new LoginRequest();
        req.setEmail("integration@example.com");
        req.setPassword("password123");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.email").value("integration@example.com"));
    }

    @Test
    @Order(12)
    @DisplayName("POST /api/auth/login with wrong password returns 403")
    void shouldReturn403OnWrongPassword() throws Exception {
        LoginRequest req = new LoginRequest();
        req.setEmail("integration@example.com");
        req.setPassword("wrongpassword");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(13)
    @DisplayName("POST /api/auth/register with duplicate email returns 400")
    void shouldReturn400ForDuplicateEmail() throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("integration@example.com");
        req.setPassword("password123");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("already registered")));
    }

    @Test
    @Order(14)
    @DisplayName("POST /api/auth/register with invalid email returns 400")
    void shouldReturn400ForInvalidEmail() throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setEmail("not-an-email");
        req.setPassword("password123");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.email").exists());
    }

    @Test
    @Order(15)
    @DisplayName("DELETE /api/url/{code} with owner token returns 204")
    void shouldDeleteOwnUrl() throws Exception {
        Assumptions.assumeTrue(authToken != null, "Needs auth token");

        // Create a URL as authenticated user
        ShortenRequest req = new ShortenRequest();
        req.setLongUrl("https://www.to-delete.com");
        req.setCustomAlias("to-delete");

        mockMvc.perform(post("/api/shorten")
                        .header("Authorization", "Bearer " + authToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated());

        // Delete it
        mockMvc.perform(delete("/api/url/to-delete")
                        .header("Authorization", "Bearer " + authToken))
                .andExpect(status().isNoContent());

        // Verify it's gone
        mockMvc.perform(get("/to-delete"))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(16)
    @DisplayName("GET / returns 200 (home page)")
    void shouldServeHomePage() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk());
    }
}
