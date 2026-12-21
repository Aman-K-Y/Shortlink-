package com.urlshortener.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.hibernate.validator.constraints.URL;

@Data
public class ShortenRequest {

    @NotBlank(message = "URL must not be blank")
    @URL(message = "Must be a valid URL (include http:// or https://)")
    @Size(max = 2048, message = "URL must be at most 2048 characters")
    private String longUrl;

    /**
     * Optional custom alias (1–20 alphanumeric chars / hyphens).
     */
    @Pattern(
        regexp = "^$|^[a-zA-Z0-9-]{1,20}$",
        message = "Custom alias must be 1–20 alphanumeric characters or hyphens"
    )
    private String customAlias;

    /**
     * Optional expiry offset in days (0 = no expiry).
     */
    private Integer expiryDays;
}
