package com.epam.gymcrm.workload.infrastructure.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole application with real tokens: signed here the way Gym CRM signs them, then checked by the
 * service's own JwtDecoder and access rules.
 */
@SpringBootTest(properties = "eureka.client.enabled=false")
@AutoConfigureMockMvc
class SecurityIntegrationTest {

    private static final String URL = "/api/v1/workloads";
    private static final String BODY = """
            {"trainerUsername": "anna.smirnova", "trainerFirstName": "Anna", "trainerLastName": "Smirnova",
             "isActive": true, "trainingDate": "2026-12-05", "trainingDuration": 60, "actionType": "ADD"}
            """;
    private static final String OTHER_SECRET = "another-secret-that-is-long-enough-0123456789";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ServiceJwtProperties properties;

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
    void gymCrmTokenMayReportATrainingAndReadItBack() throws Exception {
        mockMvc.perform(post(URL).header("Authorization", "Bearer " + token("workload.write"))
                        .contentType(APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());

        mockMvc.perform(get(URL + "/anna.smirnova/years/2026/months/12")
                        .header("Authorization", "Bearer " + token("workload.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trainingSummaryDuration").value(60));
    }

    @Test
    void requestWithoutTokenGets401InJson() throws Exception {
        mockMvc.perform(post(URL).contentType(APPLICATION_JSON).content(BODY))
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
        String forged = token(OTHER_SECRET, properties.issuer(), properties.audience(), "workload.write",
                Instant.now().plusSeconds(300));

        mockMvc.perform(post(URL).header("Authorization", "Bearer " + forged)
                        .contentType(APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenGets401() throws Exception {
        String expired = token(properties.secret(), properties.issuer(), properties.audience(), "workload.write",
                Instant.now().minusSeconds(300));

        mockMvc.perform(post(URL).header("Authorization", "Bearer " + expired)
                        .contentType(APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenFromAnotherIssuerGets401() throws Exception {
        String foreign = token(properties.secret(), "someone-else", properties.audience(), "workload.write",
                Instant.now().plusSeconds(300));

        mockMvc.perform(post(URL).header("Authorization", "Bearer " + foreign)
                        .contentType(APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenMeantForAnotherServiceGets401() throws Exception {
        String foreign = token(properties.secret(), properties.issuer(), "another-service", "workload.write",
                Instant.now().plusSeconds(300));

        mockMvc.perform(post(URL).header("Authorization", "Bearer " + foreign)
                        .contentType(APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void readOnlyTokenMayNotReportATraining() throws Exception {
        mockMvc.perform(post(URL).header("Authorization", "Bearer " + token("workload.read"))
                        .contentType(APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("FORBIDDEN"));
    }

    @Test
    void writeOnlyTokenMayNotReadWorkloads() throws Exception {
        mockMvc.perform(get(URL + "/anna.smirnova").header("Authorization", "Bearer " + token("workload.write")))
                .andExpect(status().isForbidden());
    }

    @Test
    void healthIsOpenWithoutToken() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }
}
