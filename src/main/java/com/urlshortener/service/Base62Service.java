package com.urlshortener.service;

import org.springframework.stereotype.Service;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Generates and decodes Base62-encoded short codes.
 * Alphabet: 0-9, a-z, A-Z (62 characters).
 */
@Service
public class Base62Service {

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final int BASE = ALPHABET.length();
    private static final int DEFAULT_LENGTH = 6;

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
}
