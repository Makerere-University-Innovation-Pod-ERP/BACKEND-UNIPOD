package org.unipod.unipoderpbackend.controller.factfinding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManagerFactory;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.factfinding.FactFindingCheck;
import org.unipod.unipoderpbackend.model.sector.Sector;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.factfinding.FactFindingRepository;
import org.unipod.unipoderpbackend.repository.sector.SectorRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;

/**
 * The fact-finding queue runs a fixed number of SQL statements per request, whatever the page size: the page, its
 * count (needed when the page is full) and the counters. No per-row lookups.
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@Transactional
class FactFindingQueueQueryCountTest {
    private static final Instant BASE = Instant.parse("2026-11-01T08:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private SubmissionRepository submissions;

    @Autowired
    private SectorRepository sectors;

    @Autowired
    private FactFindingRepository checks;

    @Test
    void aFullPageOfTenRowsRunsThreeStatementsAndSoDoesAPageOfOne() throws Exception {
        Sector sector = sectors.saveAndFlush(new Sector(UUID.randomUUID(), "Count sector " + UUID.randomUUID(),
                "count-sector@example.test", true, BASE, BASE));
        for (int i = 0; i < 12; i++) {
            Submission brief = new Submission(UUID.randomUUID(), SubmissionCategory.GENERAL, "Counted " + i, "Purpose",
                    "Problem", "receptionist@example.test", "submitter@example.test", null, null, null, null, BASE);
            brief.applyIntakeDetails(null, null, null, null, null, null, "2026-01");
            brief.register("CASE-FC-" + UUID.randomUUID().toString().substring(0, 8), BASE.plusSeconds(60),
                    "receptionist@example.test");
            brief.forward(sector, BASE.plusSeconds(120 + i));
            if (i % 2 == 0) {
                brief.transitionTo(SubmissionStage.IN_FACT_FINDING, BASE.plusSeconds(200));
            }
            Submission saved = submissions.saveAndFlush(brief);
            if (i % 3 == 0) {
                checks.saveAndFlush(new FactFindingCheck(saved.getId(), 1, "officer@example.test"));
            }
        }
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        assertEquals(3, statementsFor("10", 10, statistics));
        assertEquals(3, statementsFor("1", 1, statistics));
    }

    private long statementsFor(String size, int expectedRows, Statistics statistics) throws Exception {
        statistics.clear();
        mockMvc.perform(get("/queues/fact-finding").param("size", size)
                        .with(user("officer@example.test").roles("FACT_FINDING_OFFICER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.items.length()").value(expectedRows))
                .andExpect(jsonPath("$.rows.totalElements").value(12))
                .andExpect(jsonPath("$.waitingForCheck").value(12));
        return statistics.getPrepareStatementCount();
    }
}
