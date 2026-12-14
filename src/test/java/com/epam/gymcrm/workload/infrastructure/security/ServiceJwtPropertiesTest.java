package com.epam.gymcrm.workload.infrastructure.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServiceJwtPropertiesTest {

    private static final String SECRET = "a-secret-that-is-long-enough-for-hs256-0123";

    @Test
    void validSettingsAreAccepted() {
        ServiceJwtProperties properties = new ServiceJwtProperties(SECRET, "gym-crm", "trainer-workload-service");

        assertThat(properties.issuer()).isEqualTo("gym-crm");
        assertThat(properties.audience()).isEqualTo("trainer-workload-service");
    }

    @Test
    void missingOrShortSecretStopsTheStart() {
        assertThatThrownBy(() -> new ServiceJwtProperties(null, "gym-crm", "trainer-workload-service"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SERVICE_JWT_SECRET");
        assertThatThrownBy(() -> new ServiceJwtProperties("short", "gym-crm", "trainer-workload-service"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void emptyIssuerOrAudienceStopsTheStart() {
        assertThatThrownBy(() -> new ServiceJwtProperties(SECRET, " ", "trainer-workload-service"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("issuer");
        assertThatThrownBy(() -> new ServiceJwtProperties(SECRET, "gym-crm", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("audience");
    }

    @Test
    void secretIsNeverPrinted() {
        ServiceJwtProperties properties = new ServiceJwtProperties(SECRET, "gym-crm", "trainer-workload-service");

        assertThat(properties.toString()).doesNotContain(SECRET);
    }
}
