package org.unipod.unipoderpbackend.controller.booking;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.support.OperationsTestData;

@SpringBootTest(
        properties = {
                "booking.payment.required-by-role.ADMINISTRATOR=true",
                "booking.payment.required-by-role.SUBMITTER=false"
        }
)
@AutoConfigureMockMvc
@Transactional
class BookingPaymentGateTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final Instant START = Instant.parse("2099-01-02T10:00:00Z");
    private static final Instant END = Instant.parse("2099-01-02T11:00:00Z");

    @Test
    void approvingWithoutPaidInvoiceReturnsPaymentRequired() throws Exception {
        String requesterEmail = "payment-" + UUID.randomUUID() + "@test.local";
        // The requester must exist as an ADMINISTRATOR for the payment gate to check them
        jdbcTemplate.update(
                "INSERT INTO api_users (id, email, password_hash, role, enabled, created_at, updated_at) "
                        + "VALUES (?, ?, 'hash', 'ADMINISTRATOR', TRUE, ?, ?)",
                UUID.randomUUID(), requesterEmail,
                java.sql.Timestamp.from(Instant.parse("2026-11-12T05:00:00Z")),
                java.sql.Timestamp.from(Instant.parse("2026-11-12T05:00:00Z")));

        UUID facility = OperationsTestData.facility(jdbcTemplate, "Multimedia", 10);

        String bookingJson = """
                {"facilityId":"%s","purpose":"Podcast recording","startsAt":"%s","endsAt":"%s",
                 "attendees":2,"operator":"%s","requestType":"FACILITY"}
                """.formatted(facility, START, END, requesterEmail);

        String bookingId = mockMvc.perform(post("/api/me/bookings").with(user(requesterEmail).roles("ADMINISTRATOR"))
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        // Approve without a paid invoice → 409 PAYMENT_REQUIRED
        mockMvc.perform(post("/api/bookings/{id}/approve", extractId(bookingId)).with(user(requesterEmail).roles("ADMINISTRATOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_REQUIRED"));
    }

    private static String extractId(String json) {
        return java.util.regex.Pattern.compile("\"id\":\"([^\"]+)\"")
                .matcher(json).results().findFirst().get().group(1);
    }
}