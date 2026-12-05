package org.unipod.unipoderpbackend.controller.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MediaRequestCompletionApiIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void onlyConfiguredMediaCompletionRolesCanCompleteRequests() throws Exception {
        for (String role : new String[] {"ADMINISTRATOR", "INNOVATION_COORDINATOR", "MULTIMEDIA_OFFICER"}) {
            UUID id = deliveredRequest();
            mockMvc.perform(post("/media/requests/{id}/complete", id).with(as(role)))
                    .andExpect(status().isOk());
            assertEquals("COMPLETED", statusOf(id));
        }

        for (String role : new String[] {
                "DEPARTMENT_COORDINATOR", "SECTOR_OFFICER", "FINANCE_OFFICER", "RECEPTIONIST", "SUBMITTER",
                "FACT_FINDING_OFFICER", "REVIEWER", "IP_LIAISON", "OBSERVER",
                "TELECOMS_DOMAIN_OWNER", "TEXTILE_DOMAIN_OWNER"
        }) {
            UUID id = deliveredRequest();
            mockMvc.perform(post("/media/requests/{id}/complete", id).with(as(role)))
                    .andExpect(status().isForbidden());
            assertEquals("DELIVERED", statusOf(id));
        }
    }

    private UUID deliveredRequest() {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO media_requests
                    (id, code, submitter_id, title, status, delivered_at, delivered_by, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'DELIVERED', ?, ?, ?, ?)
                """,
                id,
                "MRQ-T-" + id.toString().substring(0, 8),
                "owner@test.local",
                "Completed request",
                Timestamp.from(NOW),
                "media@test.local",
                Timestamp.from(NOW),
                Timestamp.from(NOW));
        return id;
    }

    private String statusOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM media_requests WHERE id = ?", String.class, id);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return user("media-complete-" + UUID.randomUUID() + "@test.local").roles(role);
    }
}
