package org.unipod.unipoderpbackend.controller.factfinding;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.sector.Sector;
import org.unipod.unipoderpbackend.model.submission.RecommendationLetterStatus;
import org.unipod.unipoderpbackend.model.submission.ServiceRequester;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.sector.SectorRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * GET /queues/fact-finding: the officer's queue of briefs waiting for the first check (screen F1). Briefs are built
 * the same way as the other fact-finding tests (register, forward to a sector, the model's transitions); the check is
 * saved, completed and turned into "needs more information" through the real fact-finding endpoints.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FactFindingQueueApiIntegrationTest {
    private static final String QUEUE = "/queues/fact-finding";
    private static final String OFFICER = "officer@example.test";
    private static final String OWNER = "f1-queue-owner@example.test";
    private static final Instant BASE = Instant.parse("2026-11-01T08:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SubmissionRepository submissions;

    @Autowired
    private SectorRepository sectors;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper objectMapper;

    // ---- 1-5: rows through the real workflow -----------------------------------------------

    @Test
    void noMatchingBriefsGiveAnEmptyQueue() throws Exception {
        brief(SubmissionStage.SUBMITTED, SubmissionCategory.GENERAL);

        queue(officer())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.rows.items").isEmpty())
                .andExpect(jsonPath("$.rows.totalElements").value(0))
                .andExpect(jsonPath("$.rows.page").value(0))
                .andExpect(jsonPath("$.rows.size").value(25));
    }

    @Test
    void aForwardedBriefIsWaitingWithNoCheck() throws Exception {
        Submission brief = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);

        queue(officer())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.items", hasSize(1)))
                .andExpect(jsonPath("$.rows.totalElements").value(1))
                .andExpect(jsonPath("$.rows.items[0].briefId").value(brief.getId().toString()))
                .andExpect(jsonPath("$.rows.items[0].title").value("F1 queue brief"))
                .andExpect(jsonPath("$.rows.items[0].trackingReference").value(brief.getCode()))
                .andExpect(jsonPath("$.rows.items[0].briefType").value("general"))
                .andExpect(jsonPath("$.rows.items[0].stage").value("FORWARDED"))
                .andExpect(jsonPath("$.rows.items[0].forwardedAt").value(storedForwardedAt(brief).toString()))
                .andExpect(jsonPath("$.rows.items[0].checkState").value("NOT_STARTED"));
    }

    @Test
    void afterTheOfficerSavesADraftTheRowShowsDraft() throws Exception {
        Submission forwarded = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        Submission inFactFinding = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.GENERAL);
        saveDraft(forwarded, Map.of("missingItems", "Budget"));
        saveDraft(inFactFinding, Map.of("titleClear", true));

        JsonNode items = json(queue(officer()).andExpect(status().isOk()).andReturn()).get("rows").get("items");
        assertEquals(2, items.size());
        Map<String, JsonNode> byId = new LinkedHashMap<>();
        items.forEach(item -> byId.put(item.get("briefId").asString(), item));
        assertEquals("FORWARDED", byId.get(forwarded.getId().toString()).get("stage").asString());
        assertEquals("DRAFT", byId.get(forwarded.getId().toString()).get("checkState").asString());
        assertEquals("IN_FACT_FINDING", byId.get(inFactFinding.getId().toString()).get("stage").asString());
        assertEquals("DRAFT", byId.get(inFactFinding.getId().toString()).get("checkState").asString());
    }

    @Test
    void afterTheOfficerCompletesTheCheckTheBriefLeavesTheQueue() throws Exception {
        Submission brief = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.GENERAL);
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("titleClear", true);
        answers.put("purposeClear", true);
        answers.put("evidenceEnough", true);
        answers.put("relevantToHub", true);
        long version = saveDraft(brief, answers);
        queue(officer()).andExpect(jsonPath("$.rows.items", hasSize(1)));

        mockMvc.perform(json(post("/cases/{id}/fact-finding/complete", brief.getId()), Map.of("version", version))
                        .with(officer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("READY_FOR_REVIEW"));

        queue(officer()).andExpect(jsonPath("$.rows.items").isEmpty())
                .andExpect(jsonPath("$.rows.totalElements").value(0));
    }

    @Test
    void afterTheOfficerAsksForMoreInformationTheBriefLeavesTheQueue() throws Exception {
        Submission brief = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.GENERAL);
        long version = saveDraft(brief, Map.of("missingItems", "A costed budget"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", version);
        body.put("caseVersion", caseVersion(brief));
        body.put("guidanceNote", "Please add a costed budget.");
        body.put("dueDate", LocalDate.now(ZoneId.of("Africa/Kampala")).plusDays(7).toString());
        body.put("requestedChanges", List.of("Budget table"));

        mockMvc.perform(json(post("/cases/{id}/fact-finding/needs-information", brief.getId()), body)
                        .with(officer()))
                .andExpect(status().isOk());

        queue(officer()).andExpect(jsonPath("$.rows.items").isEmpty())
                .andExpect(jsonPath("$.rows.totalElements").value(0));
    }

    // ---- 6-7: types and order ----------------------------------------------------------------

    @Test
    void serviceRequestsNeverAppearButStudentAndGeneralBriefsDo() throws Exception {
        Set<String> expected = new HashSet<>();
        for (SubmissionStage stage : List.of(SubmissionStage.FORWARDED, SubmissionStage.IN_FACT_FINDING)) {
            expected.add(brief(stage, SubmissionCategory.STUDENT).getId().toString());
            expected.add(brief(stage, SubmissionCategory.GENERAL).getId().toString());
            brief(stage, SubmissionCategory.SERVICE_REQUEST);
        }

        JsonNode rows = json(queue(officer()).andExpect(status().isOk()).andReturn()).get("rows");
        Set<String> returned = new HashSet<>();
        Set<String> types = new HashSet<>();
        rows.get("items").forEach(item -> {
            returned.add(item.get("briefId").asString());
            types.add(item.get("briefType").asString());
        });
        assertEquals(expected, returned);
        assertEquals(Set.of("student", "general"), types);
        assertEquals(4, rows.get("totalElements").asInt());
    }

    @Test
    void oldestForwardedFirstAndNeverForwardedLast() throws Exception {
        Submission newer = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        Submission oldest = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.STUDENT);
        Submission middle = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        Submission never = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        forwardedAt(newer, BASE.plusSeconds(3000));
        forwardedAt(oldest, BASE.plusSeconds(1000));
        forwardedAt(middle, BASE.plusSeconds(2000));
        forwardedAt(never, null);

        queue(officer())
                .andExpect(jsonPath("$.rows.items", hasSize(4)))
                .andExpect(jsonPath("$.rows.items[0].briefId").value(oldest.getId().toString()))
                .andExpect(jsonPath("$.rows.items[1].briefId").value(middle.getId().toString()))
                .andExpect(jsonPath("$.rows.items[2].briefId").value(newer.getId().toString()))
                .andExpect(jsonPath("$.rows.items[3].briefId").value(never.getId().toString()))
                .andExpect(jsonPath("$.rows.items[3].forwardedAt").value(nullValue()));
    }

    // ---- 8: paging -------------------------------------------------------------------------------

    @Test
    void twentyFiveBriefsPageAsTenTenAndFive() throws Exception {
        for (int i = 0; i < 25; i++) {
            Submission brief = brief(i % 2 == 0 ? SubmissionStage.FORWARDED : SubmissionStage.IN_FACT_FINDING,
                    SubmissionCategory.GENERAL);
            forwardedAt(brief, BASE.plusSeconds(100L * (25 - i)));
        }
        List<String> seen = new ArrayList<>();
        int[] sizes = {10, 10, 5};
        for (int page = 0; page < 3; page++) {
            JsonNode rows = json(queue(officer(), Map.of("page", String.valueOf(page), "size", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rows.totalElements").value(25))
                    .andExpect(jsonPath("$.rows.totalPages").value(3))
                    .andReturn()).get("rows");
            assertEquals(sizes[page], rows.get("items").size());
            rows.get("items").forEach(item -> seen.add(item.get("briefId").asString()));
        }
        assertEquals(25, seen.size());
        assertEquals(25, new HashSet<>(seen).size());

        queue(officer(), Map.of("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.items", hasSize(25)))
                .andExpect(jsonPath("$.rows.size").value(100));
    }

    @ParameterizedTest
    @CsvSource({"page, -1", "size, 0", "size, 101"})
    void outOfRangePagingIsRejectedLikeTheRefinementQueue(String parameter, String value) throws Exception {
        MvcResult refinement = mockMvc.perform(get("/queues/refinement").param(parameter, value).with(officer()))
                .andReturn();
        queue(officer(), Map.of(parameter, value))
                .andExpect(status().isUnprocessableContent())
                .andExpect(status().is(refinement.getResponse().getStatus()))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.title").value(json(refinement).get("title").asString()))
                .andExpect(jsonPath("$.detail").value(json(refinement).get("detail").asString()))
                .andExpect(jsonPath("$.errors[0].field").value(parameter));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page", "size"})
    void malformedPagingIsABadRequestLikeTheRefinementQueue(String parameter) throws Exception {
        MvcResult refinement = mockMvc.perform(get("/queues/refinement").param(parameter, "abc").with(officer()))
                .andReturn();
        queue(officer(), Map.of(parameter, "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(status().is(refinement.getResponse().getStatus()))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.title").value(json(refinement).get("title").asString()))
                .andExpect(jsonPath("$.detail").value(json(refinement).get("detail").asString()));
    }

    // ---- 9: roles ----------------------------------------------------------------------------------

    @Test
    void coordinatorAndAdministratorCanRead() throws Exception {
        brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        for (RequestPostProcessor reader : List.of(user("coord@example.test").roles("INNOVATION_COORDINATOR"),
                user("admin@example.test").roles("ADMINISTRATOR"))) {
            queue(reader).andExpect(status().isOk()).andExpect(jsonPath("$.rows.items", hasSize(1)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"REVIEWER", "SUBMITTER", "RECEPTIONIST", "SECTOR_OFFICER", "IP_LIAISON", "OBSERVER"})
    void otherRolesAreForbidden(String role) throws Exception {
        queue(user("someone@example.test").roles(role))
                .andExpect(status().isForbidden())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.detail").value("You do not have permission to perform this action."));
    }

    @Test
    void unauthenticatedIsUnauthorized() throws Exception {
        mockMvc.perform(get(QUEUE))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.detail").value("A valid bearer token is required."));
    }

    // ---- 10-11: read-only and the contract ----------------------------------------------------

    @Test
    void readingTheQueueWritesNothing() throws Exception {
        brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        Submission withDraft = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.GENERAL);
        saveDraft(withDraft, Map.of("missingItems", "Budget"));
        entityManager.flush();
        Map<String, Object> before = tableCounts();

        for (RequestPostProcessor reader : List.of(officer(), user("coord@example.test").roles("INNOVATION_COORDINATOR"),
                user("admin@example.test").roles("ADMINISTRATOR"))) {
            queue(reader).andExpect(status().isOk());
        }
        entityManager.flush();

        assertEquals(before, tableCounts());
    }

    @Test
    void jsonFieldNamesMatchTheRecordsExactly() throws Exception {
        Submission withDate = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        Submission withoutDate = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.STUDENT);
        saveDraft(withoutDate, Map.of("missingItems", "Budget"));
        forwardedAt(withoutDate, null);

        JsonNode response = json(queue(officer()).andExpect(status().isOk()).andReturn());

        assertEquals(Set.of("rows", "waitingForCheck", "updatedRecently"), new HashSet<>(response.propertyNames()));
        assertEquals(Set.of("items", "page", "size", "totalElements", "totalPages"),
                new HashSet<>(response.get("rows").propertyNames()));
        JsonNode items = response.get("rows").get("items");
        assertEquals(2, items.size());
        Set<String> rowKeys = Set.of("briefId", "title", "trackingReference", "briefType", "stage", "forwardedAt",
                "checkState");
        boolean sawNullForwardedAt = false;
        for (JsonNode item : items) {
            assertEquals(rowKeys, new HashSet<>(item.propertyNames()));
            sawNullForwardedAt |= item.get("forwardedAt").isNull();
        }
        assertEquals(true, sawNullForwardedAt);
        assertEquals(withDate.getId().toString(), items.get(0).get("briefId").asString());
    }

    // ---- counters ----------------------------------------------------------------------------------
    // No integration test replaces the Clock bean, so the 14-day window is exercised with dates seeded through
    // native SQL relative to the database's now() (the app and the database run on the same machine clock).

    @Test
    void theResponseCarriesBothCountersForAMixedSet() throws Exception {
        Submission recent = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        Submission old = brief(SubmissionStage.FORWARDED, SubmissionCategory.STUDENT);
        Submission oldWithFreshDraft = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.GENERAL);
        Submission oldWithOldDraft = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.GENERAL);
        brief(SubmissionStage.FORWARDED, SubmissionCategory.SERVICE_REQUEST);
        saveDraft(oldWithFreshDraft, Map.of("missingItems", "Budget"));
        saveDraft(oldWithOldDraft, Map.of("missingItems", "Budget"));
        updatedDaysAgo(recent, 3);
        updatedDaysAgo(old, 30);
        updatedDaysAgo(oldWithFreshDraft, 30);
        updatedDaysAgo(oldWithOldDraft, 30);
        checkUpdatedDaysAgo(oldWithOldDraft, 20);

        queue(officer())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.totalElements").value(4))
                .andExpect(jsonPath("$.waitingForCheck").value(4))
                .andExpect(jsonPath("$.updatedRecently").value(2));
    }

    @Test
    void theCountersAreTheSameOnEveryPageAndCoverAllRows() throws Exception {
        for (int i = 0; i < 25; i++) {
            Submission brief = brief(i % 2 == 0 ? SubmissionStage.FORWARDED : SubmissionStage.IN_FACT_FINDING,
                    SubmissionCategory.GENERAL);
            forwardedAt(brief, BASE.plusSeconds(100L * (25 - i)));
            updatedDaysAgo(brief, i < 7 ? 1 : 40);
        }
        for (int page = 0; page < 3; page++) {
            queue(officer(), Map.of("page", String.valueOf(page), "size", "10"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rows.items", hasSize(page < 2 ? 10 : 5)))
                    .andExpect(jsonPath("$.rows.totalElements").value(25))
                    .andExpect(jsonPath("$.waitingForCheck").value(25))
                    .andExpect(jsonPath("$.updatedRecently").value(7));
        }
    }

    @Test
    void anEmptyQueueHasBothCountersZero() throws Exception {
        queue(officer())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.totalElements").value(0))
                .andExpect(jsonPath("$.waitingForCheck").value(0))
                .andExpect(jsonPath("$.updatedRecently").value(0));
    }

    @Test
    void completingDropsWaitingAndADraftOnAnOldBriefRaisesUpdatedRecently() throws Exception {
        Submission toComplete = brief(SubmissionStage.IN_FACT_FINDING, SubmissionCategory.GENERAL);
        Submission oldBrief = brief(SubmissionStage.FORWARDED, SubmissionCategory.GENERAL);
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("titleClear", true);
        answers.put("purposeClear", true);
        answers.put("evidenceEnough", true);
        answers.put("relevantToHub", true);
        long version = saveDraft(toComplete, answers);
        updatedDaysAgo(toComplete, 30);
        checkUpdatedDaysAgo(toComplete, 30);
        updatedDaysAgo(oldBrief, 30);
        queue(officer())
                .andExpect(jsonPath("$.waitingForCheck").value(2))
                .andExpect(jsonPath("$.updatedRecently").value(0));

        mockMvc.perform(json(post("/cases/{id}/fact-finding/complete", toComplete.getId()), Map.of("version", version))
                        .with(officer()))
                .andExpect(status().isOk());
        queue(officer())
                .andExpect(jsonPath("$.waitingForCheck").value(1))
                .andExpect(jsonPath("$.updatedRecently").value(0));

        saveDraft(oldBrief, Map.of("missingItems", "Budget"));
        queue(officer())
                .andExpect(jsonPath("$.waitingForCheck").value(1))
                .andExpect(jsonPath("$.updatedRecently").value(1));
    }

    private void updatedDaysAgo(Submission brief, int days) {
        entityManager.flush();
        jdbcTemplate.update("UPDATE submissions SET updated_at = now() - make_interval(days => ?) WHERE id = ?",
                days, brief.getId());
        entityManager.clear();
    }

    private void checkUpdatedDaysAgo(Submission brief, int days) {
        entityManager.flush();
        jdbcTemplate.update("UPDATE fact_finding_checks SET updated_at = now() - make_interval(days => ?) "
                + "WHERE brief_id = ?", days, brief.getId());
        entityManager.clear();
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private Map<String, Object> tableCounts() {
        return jdbcTemplate.queryForMap("""
                SELECT (SELECT count(*) FROM fact_finding_checks) AS checks,
                       (SELECT count(*) FROM submissions) AS submissions,
                       (SELECT count(*) FROM audit_log) AS audit,
                       (SELECT count(*) FROM notification_outbox) AS outbox,
                       (SELECT max(updated_at) FROM submissions) AS last_submission_update,
                       (SELECT max(updated_at) FROM fact_finding_checks) AS last_check_update
                """);
    }

    private ResultActions queue(RequestPostProcessor caller) throws Exception {
        return queue(caller, Map.of());
    }

    private ResultActions queue(RequestPostProcessor caller, Map<String, String> params) throws Exception {
        entityManager.flush();
        MockHttpServletRequestBuilder request = get(QUEUE).with(caller);
        params.forEach(request::param);
        return mockMvc.perform(request);
    }

    private long saveDraft(Submission brief, Map<String, Object> answers) throws Exception {
        return json(mockMvc.perform(json(put("/cases/{id}/fact-finding", brief.getId()), answers).with(officer()))
                .andExpect(status().isOk()).andReturn()).get("version").asLong();
    }

    private long caseVersion(Submission brief) throws Exception {
        entityManager.flush();
        return json(mockMvc.perform(get("/cases/{id}", brief.getId())
                        .with(user("coord@example.test").roles("INNOVATION_COORDINATOR")))
                .andExpect(status().isOk()).andReturn()).get("submission").get("version").asLong();
    }

    private void forwardedAt(Submission brief, Instant value) {
        entityManager.flush();
        jdbcTemplate.update("UPDATE submissions SET forwarded_at = ? WHERE id = ?",
                value == null ? null : Timestamp.from(value), brief.getId());
        entityManager.clear();
    }

    private Instant storedForwardedAt(Submission brief) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("SELECT forwarded_at FROM submissions WHERE id = ?", Timestamp.class,
                brief.getId()).toInstant();
    }

    /**
     * A registered brief of {@code category} in {@code target}, forwarded to a sector and moved with the model's
     * lifecycle transitions; student and service-request briefs carry the details the model requires.
     */
    private Submission brief(SubmissionStage target, SubmissionCategory category) {
        boolean student = category == SubmissionCategory.STUDENT;
        Submission brief = new Submission(UUID.randomUUID(), category, "F1 queue brief", "Purpose", "Problem",
                "receptionist@example.test", OWNER, student ? "2100700001" : null,
                student ? "BSc Computer Science" : null, student ? "Dr. Supervisor" : null,
                student ? RecommendationLetterStatus.SUBMITTED : null, OWNER, "F1 Owner", BASE);
        if (category == SubmissionCategory.SERVICE_REQUEST) {
            brief.applyIntakeDetails(null, "3D printing", ServiceRequester.STUDENT, null, "A printed prototype",
                    BASE.plusSeconds(86_400), "2026-01");
        } else {
            brief.applyIntakeDetails(null, null, null, null, null, null, "2026-01");
        }
        brief.register("CASE-FQ-" + UUID.randomUUID().toString().substring(0, 8), BASE.plusSeconds(60),
                "receptionist@example.test");
        if (target != SubmissionStage.SUBMITTED) {
            Sector sector = sectors.saveAndFlush(new Sector(UUID.randomUUID(), "Sector " + UUID.randomUUID(),
                    "sector-" + UUID.randomUUID() + "@example.test", true, BASE, BASE));
            brief.forward(sector, BASE.plusSeconds(120));
            if (target == SubmissionStage.IN_FACT_FINDING) {
                brief.transitionTo(SubmissionStage.IN_FACT_FINDING, BASE.plusSeconds(180));
            }
        }
        return submissions.saveAndFlush(brief);
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Map<String, ?> body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static RequestPostProcessor officer() {
        return user(OFFICER).roles("FACT_FINDING_OFFICER");
    }
}
