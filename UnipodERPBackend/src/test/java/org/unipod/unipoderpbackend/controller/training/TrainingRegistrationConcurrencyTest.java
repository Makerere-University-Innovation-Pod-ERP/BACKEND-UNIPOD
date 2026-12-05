package org.unipod.unipoderpbackend.controller.training;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.unipod.unipoderpbackend.model.training.TrainingParticipant;
import org.unipod.unipoderpbackend.model.training.TrainingSession;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingSessionRepository;
import org.unipod.unipoderpbackend.support.OperationsTestData;

/**
 * Not transactional on purpose: every request must commit on its own thread, so the database
 * lock (not a shared test transaction) is what keeps the seat count honest.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TrainingRegistrationConcurrencyTest {
    private static final int ATTEMPTS = 8;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TrainingSessionRepository sessions;

    @Autowired
    private TrainingParticipantRepository participants;

    @Autowired
    private Clock clock;

    private UUID departmentId;
    private UUID sessionId;

    @BeforeEach
    void seed() {
        departmentId = TrainingFixtures.department(jdbcTemplate);
    }

    @AfterEach
    void cleanUp() {
        // audit_log is append-only, so the audit lines these requests wrote are left behind.
        if (sessionId != null) {
            jdbcTemplate.update("DELETE FROM training_participants WHERE session_id = ?", sessionId);
            jdbcTemplate.update("DELETE FROM training_sessions WHERE id = ?", sessionId);
        }
        jdbcTemplate.update("DELETE FROM sectors WHERE id = ?", departmentId);
    }

    @Test
    void neverSeatsMoreAttendeesThanTheCapacity() throws Exception {
        int capacity = 3;
        sessionId = saveSession(capacity);

        List<Integer> statuses = raceRegistrations(index -> "R-" + index);

        assertEquals(capacity, statuses.stream().filter(code -> code == 201).count());
        assertEquals(ATTEMPTS - capacity, statuses.stream().filter(code -> code == 409).count());
        assertEquals(capacity, seatsHeld());
    }

    @Test
    void theSameRegNumberRacingForAFreeSeatIsAcceptedOnlyOnce() throws Exception {
        sessionId = saveSession(ATTEMPTS);

        List<Integer> statuses = raceRegistrations(index -> "R-SAME");

        assertEquals(1, statuses.stream().filter(code -> code == 201).count());
        assertEquals(ATTEMPTS - 1, statuses.stream().filter(code -> code == 409).count());
        assertEquals(1, seatsHeld());
    }

    @Test
    void confirmingTheSamePaymentAtOnceSucceedsOnlyOnce() throws Exception {
        TrainingSession paid = sessions.saveAndFlush(TrainingFixtures.session(
                departmentId, clock.instant().plus(Duration.ofDays(3)), null, 5, 50_000, true));
        sessionId = paid.getId();
        TrainingParticipant participant = participants.saveAndFlush(
                TrainingFixtures.participant(sessionId, "R-PAY", 50_000));
        UUID invoiceId = OperationsTestData.invoice(
                jdbcTemplate, "SESSION", participant.getId().toString(), "payer@test.local", "PAID", clock.instant());
        participant.attachInvoice(invoiceId);
        participants.saveAndFlush(participant);

        List<Integer> statuses = race(index -> post(
                "/operations/training/sessions/{id}/participants/{pid}/confirm-payment", sessionId, participant.getId()));

        assertEquals(1, statuses.stream().filter(code -> code == 200).count());
        assertEquals(ATTEMPTS - 1, statuses.stream().filter(code -> code == 409).count());
        Integer audited = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_log WHERE entity_id = ? AND action = 'training.participant.payment_confirmed'",
                Integer.class, participant.getId());
        assertEquals(1, audited, "only the request that won may leave an audit line");
    }

    private List<Integer> raceRegistrations(IntFunction<String> regNumberFor) throws Exception {
        return race(index -> post("/operations/training/sessions/{id}/participants", sessionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Racer", "regNumber": "%s", "department": "Engineering", "acceptedRulesVersion": "e7f677ce01de201e8ba7130f7d8dd9fd"}
                        """.formatted(regNumberFor.apply(index))));
    }

    /** Fires {@code ATTEMPTS} requests at the same instant, each as its own administrator, and returns their statuses. */
    private List<Integer> race(IntFunction<MockHttpServletRequestBuilder> requestFor) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(ATTEMPTS);
        CountDownLatch ready = new CountDownLatch(ATTEMPTS);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int index = 0; index < ATTEMPTS; index++) {
                MockHttpServletRequestBuilder request = requestFor.apply(index)
                        .with(user("racer-" + UUID.randomUUID() + "@test.local").roles("ADMINISTRATOR"));
                Callable<Integer> attempt = () -> {
                    ready.countDown();
                    go.await();
                    return mockMvc.perform(request).andReturn().getResponse().getStatus();
                };
                results.add(pool.submit(attempt));
            }
            assertTrue(ready.await(30, TimeUnit.SECONDS), "the racing threads did not all start");
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(60, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID saveSession(int capacity) {
        TrainingSession session = sessions.saveAndFlush(TrainingFixtures.session(
                departmentId, clock.instant().plus(Duration.ofDays(3)), null, capacity, 0, true));
        return session.getId();
    }

    private long seatsHeld() {
        Long seats = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM training_participants WHERE session_id = ? AND status <> 'CANCELLED'",
                Long.class, sessionId);
        return seats;
    }
}
