package org.unipod.unipoderpbackend.controller.booking;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.support.OperationsTestData;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MultimediaBookingApiIntegrationTest {
    private static final Instant START = Instant.parse("2099-01-02T10:00:00Z");
    private static final Instant END = Instant.parse("2099-01-02T11:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void multimediaOfficerCanReadOnlyMultimediaBookingsAndTimetable() throws Exception {
        UUID multimediaFacility = OperationsTestData.facility(jdbcTemplate, "Multimedia", 10);
        UUID textileFacility = OperationsTestData.facility(jdbcTemplate, "Textile", 10);
        UUID multimediaBooking = OperationsTestData.booking(
                jdbcTemplate, multimediaFacility, START, END, "APPROVED", 2, "Podcast recording");
        OperationsTestData.booking(
                jdbcTemplate, textileFacility, START, END, "APPROVED", 2, "Workshop booking");
        OperationsTestData.timetableBlock(
                jdbcTemplate, multimediaFacility, "Podcast production class", START, END);
        OperationsTestData.timetableBlock(
                jdbcTemplate, textileFacility, "Textile class", START, END);

        mockMvc.perform(get("/bookings?date=2099-01-02&size=100").with(multimediaOfficer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(multimediaBooking.toString()));

        mockMvc.perform(get("/timetable/blocks")
                        .param("facility_id", multimediaFacility.toString())
                        .param("from", START.toString())
                        .param("to", END.toString())
                        .with(multimediaOfficer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Podcast production class"));

        mockMvc.perform(get("/timetable/blocks")
                        .param("facility_id", textileFacility.toString())
                        .param("from", START.toString())
                        .param("to", END.toString())
                        .with(multimediaOfficer()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/bookings/{id}", multimediaBooking).with(multimediaOfficer()))
                .andExpect(status().isForbidden());
    }

    @Test
    void multimediaOfficerCanRequestOnlyFacilityBookingsForMultimedia() throws Exception {
        UUID multimediaFacility = OperationsTestData.facility(jdbcTemplate, "Multimedia", 10);
        UUID textileFacility = OperationsTestData.facility(jdbcTemplate, "Textile", 10);

        mockMvc.perform(post("/bookings")
                        .with(multimediaOfficer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingRequest(multimediaFacility, "FACILITY", false)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.facilityId").value(multimediaFacility.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"));

        mockMvc.perform(post("/bookings")
                        .with(multimediaOfficer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingRequest(textileFacility, "FACILITY", false)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/bookings")
                        .with(multimediaOfficer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bookingRequest(multimediaFacility, "EQUIPMENT", true)))
                .andExpect(status().isForbidden());
    }

    private String bookingRequest(UUID facilityId, String requestType, boolean equipmentRequest)
            throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "facilityId", facilityId,
                "purpose", "Podcast recording test",
                "startsAt", START.toString(),
                "endsAt", END.toString(),
                "attendees", 2,
                "requestType", requestType,
                "isEquipmentRequest", equipmentRequest
        ));
    }

    private static RequestPostProcessor multimediaOfficer() {
        return user("multimedia-" + UUID.randomUUID() + "@test.local").roles("MULTIMEDIA_OFFICER");
    }
}
