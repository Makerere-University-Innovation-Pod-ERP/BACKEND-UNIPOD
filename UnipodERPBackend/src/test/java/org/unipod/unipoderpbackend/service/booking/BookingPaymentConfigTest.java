package org.unipod.unipoderpbackend.service.booking;

import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BookingPaymentConfigTest {

    @Test
    void defaultsToNoPaymentRequired() {
        BookingPaymentConfig config = new BookingPaymentConfig(Map.of());
        assertThat(config.requiredByRole()).isEmpty();
    }

    @Test
    void reportsPaymentRequiredForConfiguredRole() {
        BookingPaymentConfig config = new BookingPaymentConfig(Map.of("PUBLIC", true));
        assertThat(config.requiredByRole().get("PUBLIC")).isTrue();
    }
}