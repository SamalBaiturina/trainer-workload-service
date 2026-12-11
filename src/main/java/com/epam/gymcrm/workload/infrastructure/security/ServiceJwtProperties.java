package com.epam.gymcrm.workload.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;

/**
 * Settings of the service tokens from {@code workload.security.jwt.*}: the secret shared with Gym CRM,
 * the issuer the token must name (iss) and the audience it must be meant for (aud).
 * The application does not start with a missing or short secret or an empty issuer or audience.
 */
@ConfigurationProperties("workload.security.jwt")
public record ServiceJwtProperties(String secret, String issuer, String audience) {

    /** HS256 needs a key of at least 256 bits. */
    static final int MIN_SECRET_BYTES = 32;

    public ServiceJwtProperties {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("workload.security.jwt.secret (SERVICE_JWT_SECRET) must be at least "
                    + MIN_SECRET_BYTES + " bytes long");
        }
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalStateException("workload.security.jwt.issuer must be set");
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalStateException("workload.security.jwt.audience must be set");
        }
    }

    /** The secret is never printed. */
    @Override
    public String toString() {
        return "ServiceJwtProperties{issuer=" + issuer + ", audience=" + audience + "}";
    }
}
