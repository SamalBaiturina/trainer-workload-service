package com.epam.gymcrm.workload.component;

import com.epam.gymcrm.workload.infrastructure.security.ServiceJwtProperties;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/**
 * Service tokens for the scenarios, signed here the way Gym CRM signs them (HS256 with the shared secret, Gym CRM as
 * issuer, this service as audience). Besides the valid token it makes the broken ones the service must reject.
 */
final class ServiceTokens {

    /** Read access to the workloads. */
    static final String READ_SCOPE = "workload.read";

    private static final String OTHER_SECRET = "another-secret-that-is-long-enough-0123456789";
    private static final long LIFETIME_SECONDS = 300;

    private ServiceTokens() {
    }

    /** A token as Gym CRM issues it, with the given scope, valid for 5 more minutes. */
    static String valid(ServiceJwtProperties properties, String scope) {
        return sign(properties.secret(), properties.issuer(), properties.audience(), scope,
                Instant.now().plusSeconds(LIFETIME_SECONDS));
    }

    /**
     * A read token that the service must reject, with the problem named in a scenario.
     *
     * @param problem "expired", "signed with another secret", "issued by another service",
     *                "meant for another service" or "not a JWT"
     */
    static String broken(ServiceJwtProperties properties, String problem) {
        Instant valid = Instant.now().plusSeconds(LIFETIME_SECONDS);
        return switch (problem) {
            case "expired" -> sign(properties.secret(), properties.issuer(), properties.audience(), READ_SCOPE,
                    Instant.now().minusSeconds(LIFETIME_SECONDS));
            case "signed with another secret" -> sign(OTHER_SECRET, properties.issuer(), properties.audience(),
                    READ_SCOPE, valid);
            case "issued by another service" -> sign(properties.secret(), "unknown-service", properties.audience(),
                    READ_SCOPE, valid);
            case "meant for another service" -> sign(properties.secret(), properties.issuer(), "another-service",
                    READ_SCOPE, valid);
            case "not a JWT" -> "not-a-token";
            default -> throw new IllegalArgumentException("Unknown token problem: " + problem);
        };
    }

    private static String sign(String secret, String issuer, String audience, String scope, Instant expiresAt) {
        SecretKeySpec key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("gym-crm")
                .audience(List.of(audience))
                .claim("scope", scope)
                .issuedAt(expiresAt.minusSeconds(2 * LIFETIME_SECONDS))
                .expiresAt(expiresAt)
                .build();
        return new NimbusJwtEncoder(new ImmutableSecret<>(key))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
