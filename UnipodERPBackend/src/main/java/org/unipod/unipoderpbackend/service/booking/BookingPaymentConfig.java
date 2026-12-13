package org.unipod.unipoderpbackend.service.booking;

import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("booking.payment")
public record BookingPaymentConfig(Map<String, Boolean> requiredByRole) {
    public BookingPaymentConfig {
        requiredByRole = requiredByRole == null ? Map.of() :
                requiredByRole.entrySet().stream()
                        .collect(Collectors.toMap(
                                e -> e.getKey().toUpperCase(Locale.ROOT),
                                Map.Entry::getValue
                        ));
    }
}