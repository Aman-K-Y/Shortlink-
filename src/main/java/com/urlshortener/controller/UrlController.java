package com.urlshortener.controller;

import com.urlshortener.dto.ShortenRequest;
import com.urlshortener.dto.ShortenResponse;
import com.urlshortener.dto.UrlStatsResponse;
import com.urlshortener.repository.UserRepository;
import com.urlshortener.service.UrlService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class UrlController {

    private final UrlService urlService;
    private final UserRepository userRepository;

    /**
     * POST /api/shorten
     * Accepts anonymous or authenticated requests.
     */
    @PostMapping("/api/shorten")
    public ResponseEntity<ShortenResponse> shorten(
            @Valid @RequestBody ShortenRequest request,
            Authentication authentication
    ) {
        Long userId = resolveUserId(authentication);
        ShortenResponse response = urlService.shortenUrl(request, userId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * GET /{shortCode}
     * 302 redirect to the original URL.
     */
    @GetMapping("/{shortCode}")
    public ResponseEntity<Void> redirect(@PathVariable String shortCode) {
        String originalUrl = urlService.resolveUrl(shortCode);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, originalUrl)
                .build();
    }

    /**
     * GET /api/stats/{shortCode}
     */
    @GetMapping("/api/stats/{shortCode}")
    public ResponseEntity<UrlStatsResponse> stats(@PathVariable String shortCode) {
        return ResponseEntity.ok(urlService.getStats(shortCode));
    }

    /**
     * DELETE /api/url/{shortCode}
     * Only the owner can delete.
     */
    @DeleteMapping("/api/url/{shortCode}")
    public ResponseEntity<Void> delete(
            @PathVariable String shortCode,
            Authentication authentication
    ) {
        Long userId = resolveUserId(authentication);
        urlService.deleteUrl(shortCode, userId);
        return ResponseEntity.noContent().build();
    }

    /**
     * GET /api/my-urls
     * Returns all URLs for the authenticated user.
     */
    @GetMapping("/api/my-urls")
    public ResponseEntity<List<ShortenResponse>> myUrls(Authentication authentication) {
        Long userId = resolveUserId(authentication);
        return ResponseEntity.ok(urlService.getUserUrls(userId));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private Long resolveUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return null;
        }
        String email = authentication.getName();
        return userRepository.findByEmail(email)
                .map(u -> u.getId())
                .orElse(null);
    }
}
