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

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BookingConflictExclusionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final Instant START = Instant.parse("2099-01-02T10:00:00Z");
    private static final Instant END = Instant.parse("2099-01-02T11:00:00Z");

    @Test
    void overlappingBookingsOnSameFacilityReturnConflict() throws Exception {
        UUID facility = OperationsTestData.facility(jdbcTemplate, "Multimedia", 10);

        String bookingJson = """
                {"facilityId":"%s","purpose":"Podcast recording","startsAt":"%s","endsAt":"%s",
                 "attendees":2,"operator":"podcaster@example.test","requestType":"FACILITY"}
                """.formatted(facility, START, END);

        // First booking succeeds
        mockMvc.perform(post("/api/me/bookings").with(as("SUBMITTER"))
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson))
                .andExpect(status().isCreated());

        // Overlapping second booking → 409 conflict
        mockMvc.perform(post("/api/me/bookings").with(as("SUBMITTER"))
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail")
                        .value("The facility is already booked for that time."));
    }

    @Test
    void nonOverlappingBookingsOnSameFacilityAreAllowed() throws Exception {
        UUID facility = OperationsTestData.facility(jdbcTemplate, "Multimedia", 10);

        Instant laterStart = END.plusSeconds(3600);
        Instant laterEnd = laterStart.plusSeconds(3600);

        String firstJson = """
                {"facilityId":"%s","purpose":"Podcast recording","startsAt":"%s","endsAt":"%s",
                 "attendees":2,"operator":"podcaster@example.test","requestType":"FACILITY"}
                """.formatted(facility, START, END);

        String secondJson = """
                {"facilityId":"%s","purpose":"Podcast recording","startsAt":"%s","endsAt":"%s",
                 "attendees":2,"operator":"podcaster@example.test","requestType":"FACILITY"}
                """.formatted(facility, laterStart, laterEnd);

        mockMvc.perform(post("/api/me/bookings").with(as("SUBMITTER"))
                        .contentType(MediaType.APPLICATION_JSON).content(firstJson))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/me/bookings").with(as("SUBMITTER"))
                        .contentType(MediaType.APPLICATION_JSON).content(secondJson))
                .andExpect(status().isCreated());
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(String role) {
        return user("conflict-" + UUID.randomUUID() + "@test.local").roles(role);
    }
}