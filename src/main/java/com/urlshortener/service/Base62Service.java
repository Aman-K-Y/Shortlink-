package com.urlshortener.service;

import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Generates and decodes Base62-encoded short codes and clean domain-based slugs.
 * Alphabet: 0-9, a-z, A-Z (62 characters).
 */
@Service
public class Base62Service {

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String LETTERS  = "abcdefghijklmnopqrstuvwxyz";
    private static final int BASE = ALPHABET.length();
    private static final int DEFAULT_LENGTH = 6;
    private static final int MAX_SLUG_LENGTH = 12;
    private static final Set<String> SECOND_LEVEL_TLDS = Set.of(
            "co", "com", "org", "net", "gov", "edu", "ac"
    );

    /**
     * Encodes a long ID to a Base62 string.
     */
    public String encode(long id) {
        if (id == 0) return String.valueOf(ALPHABET.charAt(0));
        StringBuilder sb = new StringBuilder();
        while (id > 0) {
            sb.append(ALPHABET.charAt((int) (id % BASE)));
            id /= BASE;
        }
        return sb.reverse().toString();
    }

    /**
     * Decodes a Base62 string back to a long.
     */
    public long decode(String code) {
        long result = 0;
        for (char c : code.toCharArray()) {
            result = result * BASE + ALPHABET.indexOf(c);
        }
        return result;
    }

    /**
     * Generates a random Base62 short code of the default length (6 chars).
     */
    public String generateRandomCode() {
        return generateRandomCode(DEFAULT_LENGTH);
    }

    /**
     * Generates a random Base62 short code of the given length.
     */
    public String generateRandomCode(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHABET.charAt(ThreadLocalRandom.current().nextInt(BASE)));
        }
        return sb.toString();
    }

    /**
     * Generates a random lowercase letter-only suffix (no digits).
     */
    public String generateRandomLetters(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(LETTERS.charAt(ThreadLocalRandom.current().nextInt(LETTERS.length())));
        }
        return sb.toString();
    }

    /**
     * Extracts a clean lowercase letter-only domain slug from a URL (e.g. https://www.google.com/... -> "google").
     */
    public String extractDomainSlug(String url) {
        if (url == null || url.isBlank()) {
            return "link";
        }
        try {
            String host = URI.create(url.trim()).getHost();
            if (host == null || host.isBlank()) {
                return "link";
            }
            String[] parts = host.toLowerCase(Locale.ROOT).split("\\.");
            String label;
            if (parts.length >= 3
                    && SECOND_LEVEL_TLDS.contains(parts[parts.length - 2])
                    && parts[parts.length - 1].length() == 2) {
                label = parts[parts.length - 3];
            } else if (parts.length >= 2) {
                label = parts[parts.length - 2];
            } else {
                label = parts[0];
            }
            String cleaned = label.replaceAll("[^a-z]", "");
            if (cleaned.isEmpty()) {
                return "link";
            }
            return cleaned.length() > MAX_SLUG_LENGTH ? cleaned.substring(0, MAX_SLUG_LENGTH) : cleaned;
        } catch (IllegalArgumentException e) {
            return "link";
        }
    }
}
