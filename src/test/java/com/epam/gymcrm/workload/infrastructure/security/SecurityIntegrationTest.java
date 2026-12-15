package com.epam.gymcrm.workload.infrastructure.security;

import com.epam.gymcrm.workload.application.service.WorkloadService;
import com.epam.gymcrm.workload.application.service.WorkloadUpdate;
import com.epam.gymcrm.workload.domain.model.ActionType;
import com.epam.gymcrm.workload.infrastructure.persistence.InMemoryRepositoryTestConfig;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole application with real tokens: signed here with the shared secret, then checked by the
 * service's own JwtDecoder and access rules. Kafka runs inside the test JVM ({@code @EmbeddedKafka}); the workloads
 * are kept by an in-memory fake instead of MongoDB, and the MongoDB index creation and health check are switched off,
 * so the test needs no database.
 */
@SpringBootTest(properties = {"eureka.client.enabled=false",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.data.mongodb.auto-index-creation=false",
        "management.health.mongo.enabled=false"})
@EmbeddedKafka(partitions = 1)
@Import(InMemoryRepositoryTestConfig.class)
@AutoConfigureMockMvc
class SecurityIntegrationTest {

    private static final String URL = "/api/v1/workloads";
    private static final String OTHER_SECRET = "another-secret-that-is-long-enough-0123456789";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ServiceJwtProperties properties;
    @Autowired
    private WorkloadService workloadService;

    /** A token as Gym CRM issues it, with the given scope, valid for 5 more minutes. */
    private String token(String scope) {
        return token(properties.secret(), properties.issuer(), properties.audience(), scope,
                Instant.now().plusSeconds(300));
    }

    private static String token(String secret, String issuer, String audience, String scope, Instant expiresAt) {
        SecretKeySpec key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("gym-crm")
                .audience(List.of(audience))
                .claim("scope", scope)
                .issuedAt(expiresAt.minusSeconds(600))
                .expiresAt(expiresAt)
                .build();
        return new NimbusJwtEncoder(new ImmutableSecret<>(key))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    @Test
    void readTokenMayReadAWorkload() throws Exception {
        workloadService.update(new WorkloadUpdate("anna.smirnova", "Anna", "Smirnova", true,
                LocalDate.of(2026, 12, 5), 60, ActionType.ADD));

        mockMvc.perform(get(URL + "/anna.smirnova/years/2026/months/12")
                        .header("Authorization", "Bearer " + token("workload.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trainingSummaryDuration").value(60));
    }

    @Test
    void requestWithoutTokenGets401InJson() throws Exception {
        mockMvc.perform(get(URL + "/anna.smirnova"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.type").value("UNAUTHORIZED"));
    }

    @Test
    void tokenThatIsNotAJwtGets401() throws Exception {
        mockMvc.perform(get(URL + "/anna.smirnova").header("Authorization", "Bearer not-a-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenSignedWithAnotherSecretGets401() throws Exception {
        String forged = token(OTHER_SECRET, properties.issuer(), properties.audience(), "workload.read",
                Instant.now().plusSeconds(300));

        mockMvc.perform(get(URL + "/anna.smirnova").header("Authorization", "Bearer " + forged))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenGets401() throws Exception {
        String expired = token(properties.secret(), properties.issuer(), properties.audience(), "workload.read",
                Instant.now().minusSeconds(300));

        mockMvc.perform(get(URL + "/anna.smirnova").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenFromAnotherIssuerGets401() throws Exception {
        String foreign = token(properties.secret(), "someone-else", properties.audience(), "workload.read",
                Instant.now().plusSeconds(300));

        mockMvc.perform(get(URL + "/anna.smirnova").header("Authorization", "Bearer " + foreign))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenMeantForAnotherServiceGets401() throws Exception {
        String foreign = token(properties.secret(), properties.issuer(), "another-service", "workload.read",
                Instant.now().plusSeconds(300));

        mockMvc.perform(get(URL + "/anna.smirnova").header("Authorization", "Bearer " + foreign))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenWithoutTheReadScopeMayNotReadWorkloads() throws Exception {
        mockMvc.perform(get(URL + "/anna.smirnova").header("Authorization", "Bearer " + token("workload.write")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("FORBIDDEN"));
    }

    @Test
    void healthIsOpenWithoutToken() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
