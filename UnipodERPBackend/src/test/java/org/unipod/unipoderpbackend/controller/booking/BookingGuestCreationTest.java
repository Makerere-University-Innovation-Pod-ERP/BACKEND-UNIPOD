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
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.unipod.unipoderpbackend.support.OperationsTestData;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BookingGuestCreationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private static final Instant START = Instant.parse("2099-01-02T10:00:00Z");
    private static final Instant END = Instant.parse("2099-01-02T11:00:00Z");

    @Test
    void bookingCreatedWithGuestIdsSavesParticipantsAtomically() throws Exception {
        UUID facility = OperationsTestData.facility(jdbcTemplate, "Multimedia", 10);

        // Create two guest submitter accounts
        UUID guest1 = OperationsTestData.submitter(jdbcTemplate, "guest-one@example.test");
        UUID guest2 = OperationsTestData.submitter(jdbcTemplate, "guest-two@example.test");

        String bookingJson = """
                {"facilityId":"%s","purpose":"Podcast recording with guests","startsAt":"%s","endsAt":"%s",
                 "attendees":4,"operator":"podcaster@example.test","requestType":"FACILITY",
                 "guestIds":["%s","%s"]}
                """.formatted(facility, START, END, guest1, guest2);

        mockMvc.perform(post("/me/bookings").with(as("SUBMITTER"))
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson))
                .andExpect(status().isCreated());

        // Verify participants were saved
        long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM booking_participants WHERE booking_id IN " +
                        "(SELECT id FROM bookings WHERE purpose = 'Podcast recording with guests')",
                Long.class);
        // Note: can't easily get the booking id, so check via facility + purpose
        org.junit.jupiter.api.Assertions.assertTrue(count >= 2, "Expected at least 2 participants, got " + count);
    }

    @Test
    void bookingCreatedWithInvalidGuestIdRollsBack() throws Exception {
        UUID facility = OperationsTestData.facility(jdbcTemplate, "Multimedia", 10);

        UUID nonExistent = UUID.randomUUID();

        String bookingJson = """
                {"facilityId":"%s","purpose":"Bad guest booking","startsAt":"%s","endsAt":"%s",
                 "attendees":2,"operator":"podcaster@example.test","requestType":"FACILITY",
                 "guestIds":["%s"]}
                """.formatted(facility, START, END, nonExistent);

        mockMvc.perform(post("/me/bookings").with(as("SUBMITTER"))
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson))
                .andExpect(status().isBadRequest());

        // Booking should not exist because the transaction rolled back. End the
        // rollback-only test transaction first, then verify in a fresh one.
        TestTransaction.end();
        TransactionTemplate fresh = new TransactionTemplate(transactionManager);
        fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        long count = fresh.execute(status -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM bookings WHERE purpose = 'Bad guest booking'",
                Long.class));
        org.junit.jupiter.api.Assertions.assertEquals(0, count,
                "Booking with invalid guest should not exist (atomic rollback)");
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return user("guest-" + UUID.randomUUID() + "@test.local").roles(role);
    }
}