package org.unipod.unipoderpbackend.controller.media;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.dto.booking.AddAttendeeRequest;
import org.unipod.unipoderpbackend.dto.booking.AttendeeResponse;
import org.unipod.unipoderpbackend.dto.booking.CancelTextileBookingRequest;
import org.unipod.unipoderpbackend.dto.booking.CreateLabBookingRequest;
import org.unipod.unipoderpbackend.dto.booking.CreateTextileBookingRequest;
import org.unipod.unipoderpbackend.dto.booking.LabBookingResponse;
import org.unipod.unipoderpbackend.dto.booking.LabBookingStatus;
import org.unipod.unipoderpbackend.dto.booking.LabCalendarResponse;
import org.unipod.unipoderpbackend.dto.booking.SetAttendanceRequest;
import org.unipod.unipoderpbackend.dto.booking.TextileBookingResponse;
import org.unipod.unipoderpbackend.dto.booking.TextileBookingStatus;
import org.unipod.unipoderpbackend.dto.booking.TextileCalendarResponse;
import org.unipod.unipoderpbackend.dto.booking.TextileKind;
import org.unipod.unipoderpbackend.dto.booking.TimetableEntryResponse;
import org.unipod.unipoderpbackend.dto.media.MediaBoardOverview;
import org.unipod.unipoderpbackend.dto.media.MediaBoardRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaRequestQuoteRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaContractDocumentResponse;
import org.unipod.unipoderpbackend.dto.media.UpdateMediaDetailsRequest;
import org.unipod.unipoderpbackend.dto.media.UpdateMediaStatusRequest;
import org.unipod.unipoderpbackend.dto.training.BootcampAttendance;
import org.unipod.unipoderpbackend.dto.training.BootcampListResponse;
import org.unipod.unipoderpbackend.dto.training.BootcampResponse;
import org.unipod.unipoderpbackend.dto.training.CreateFollowUpRequest;
import org.unipod.unipoderpbackend.dto.training.CreateSessionRequest;
import org.unipod.unipoderpbackend.dto.training.CreateBootcampRequest;
import org.unipod.unipoderpbackend.dto.training.EnrollBootcampRequest;
import org.unipod.unipoderpbackend.dto.training.FollowUpResponse;
import org.unipod.unipoderpbackend.dto.training.ParticipantResponse;
import org.unipod.unipoderpbackend.dto.training.SaveBootcampAttendanceRequest;
import org.unipod.unipoderpbackend.dto.training.SessionResponse;
import org.unipod.unipoderpbackend.dto.training.UpdateFollowUpRequest;
import org.unipod.unipoderpbackend.model.auth.AccountKind;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.media.MediaBoardStatus;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.PaymentStatus;
import org.unipod.unipoderpbackend.model.training.TrainingTrack;
import org.yaml.snakeyaml.Yaml;

/**
 * Keeps the documented media board, lab, textile and bootcamp contract (openapi.yaml at the repository root)
 * equal to the code: the operations with their roles and error codes, the enums, and the fields of every schema.
 */
class DepartmentOpenApiContractTest {
    private static final Set<String> READ = Set.of("ADMINISTRATOR", "DEPARTMENT_COORDINATOR", "TEXTILE_DOMAIN_OWNER",
            "INNOVATION_COORDINATOR", "RECEPTIONIST", "REVIEWER", "SECTOR_OFFICER",
            "IP_LIAISON", "FINANCE_OFFICER", "OBSERVER");
    private static final Set<String> TELECOMS_BOOTCAMP_READ = Set.of("ADMINISTRATOR", "DEPARTMENT_COORDINATOR",
            "TELECOMS_DOMAIN_OWNER", "INNOVATION_COORDINATOR", "RECEPTIONIST", "REVIEWER",
            "SECTOR_OFFICER", "IP_LIAISON", "FINANCE_OFFICER", "OBSERVER");
    private static final Set<String> MULTIMEDIA_READ = withRole(READ, "MULTIMEDIA_OFFICER");
    private static final Set<String> MANAGE = Set.of("ADMINISTRATOR", "DEPARTMENT_COORDINATOR", "TEXTILE_DOMAIN_OWNER");
    private static final Set<String> TELECOMS_BOOTCAMP_MANAGE =
            Set.of("ADMINISTRATOR", "DEPARTMENT_COORDINATOR", "TELECOMS_DOMAIN_OWNER");
    private static final Set<String> MEDIA_MANAGE = Set.of("ADMINISTRATOR", "DEPARTMENT_COORDINATOR", "MULTIMEDIA_OFFICER");
    private static final Set<String> WRITE_ERRORS = Set.of("400", "401", "403", "404", "409", "422");

    private static Map<String, Object> spec;

    @BeforeAll
    static void loadSpec() throws IOException {
        try (Reader reader = Files.newBufferedReader(Path.of("..", "openapi.yaml"), StandardCharsets.UTF_8)) {
            spec = new Yaml().load(reader);
        }
    }

    @Test
    void documentsEveryMediaOperation() {
        assertOperation("/operations/media/overview", "get", "getMediaBoardOverview", "Media", MULTIMEDIA_READ, Set.of("200", "401", "403"));
        assertOperation("/operations/media/requests", "get", "listMediaBoardRequests", "Media", MULTIMEDIA_READ, Set.of("200", "401", "403"));
        assertOperation("/operations/media/requests/{id}/status", "patch", "changeMediaRequestStatus", "Media", MEDIA_MANAGE,
                with("200"));
        assertOperation("/operations/media/requests/{id}/details", "patch", "updateMediaRequestDetails", "Media", MEDIA_MANAGE,
                with("200"));
    }

    @Test
    void documentsMediaRequestAndContractRoleGates() {
        Set<String> contractRead = Set.of("ADMINISTRATOR", "INNOVATION_COORDINATOR", "DEPARTMENT_COORDINATOR",
                "SECTOR_OFFICER", "FINANCE_OFFICER", "MULTIMEDIA_OFFICER");
        Set<String> contractManage = Set.of("ADMINISTRATOR", "INNOVATION_COORDINATOR", "DEPARTMENT_COORDINATOR",
                "SECTOR_OFFICER", "MULTIMEDIA_OFFICER");
        Set<String> requestCreate = Set.of("ADMINISTRATOR", "INNOVATION_COORDINATOR", "DEPARTMENT_COORDINATOR",
                "SECTOR_OFFICER", "MULTIMEDIA_OFFICER");
        Set<String> quoteRoles = Set.of("ADMINISTRATOR", "INNOVATION_COORDINATOR", "DEPARTMENT_COORDINATOR",
                "MULTIMEDIA_OFFICER", "FINANCE_OFFICER");

        assertOperation("/media/contracts", "get", "listMediaContracts", "Media", contractRead, Set.of("200", "401", "403"));
        assertOperation("/media/contracts", "post", "createMediaContract", "Media", contractRead,
                Set.of("201", "400", "401", "403", "404", "422"));
        assertOperation("/media/contracts/{id}/status", "patch", "transitionMediaContract", "Media", contractManage,
                Set.of("200", "400", "401", "403", "404", "409", "422"));
        assertOperation("/media/contracts/{id}/document", "post", "uploadMediaContractDocument", "Media",
                contractManage, Set.of("201", "400", "401", "403", "404", "409", "413", "422"));
        assertOperation("/media/contracts/{id}/document/file", "get", "downloadMediaContractDocument", "Media",
                contractRead, Set.of("200", "401", "403", "404"));
        assertOperation("/media/requests", "get", "listMediaRequests", "Media", Set.of(), Set.of("200", "400", "401"));
        assertOperation("/media/requests", "post", "createMediaRequest", "Media", requestCreate,
                Set.of("201", "400", "401", "403", "404", "422"));
        assertOperation("/media/requests/quote-options", "get", "listMediaQuoteOptions", "Media", quoteRoles,
                Set.of("200", "401", "403"));
        assertOperation("/media/requests/{id}", "get", "getMediaRequest", "Media", Set.of(), Set.of("200", "401", "404"));
        assertOperation("/media/requests/{id}/quote", "post", "quoteMediaRequest", "Media", quoteRoles,
                Set.of("200", "400", "401", "403", "404", "409", "422"));
        assertOperation("/media/requests/{id}/deliver", "post", "deliverMediaRequest", "Media", requestCreate,
                Set.of("200", "400", "401", "403", "404", "422"));
        assertOperation("/media/requests/{id}/complete", "post", "completeMediaRequest", "Media",
                Set.of("ADMINISTRATOR", "INNOVATION_COORDINATOR", "MULTIMEDIA_OFFICER"),
                Set.of("200", "401", "403", "404", "409"));
    }

    @Test
    void documentsEveryLabAndBootcampOperation() {
        assertOperation("/telecoms/lab-bookings", "get", "getLabCalendar", "Telecoms", READ,
                Set.of("200", "400", "401", "403", "422"));
        assertOperation("/telecoms/lab-bookings", "post", "createLabBooking", "Telecoms", MANAGE,
                Set.of("201", "400", "401", "403", "409", "422"));
        assertOperation("/telecoms/bootcamps", "get", "listBootcamps", "Telecoms", TELECOMS_BOOTCAMP_READ,
                Set.of("200", "401", "403"));
        assertOperation("/telecoms/bootcamps", "post", "createBootcamp", "Telecoms", TELECOMS_BOOTCAMP_MANAGE,
                Set.of("201", "400", "401", "403", "409", "422"));
        assertOperation("/telecoms/bootcamps/{id}/enroll", "post", "enrollInBootcamp", "Telecoms",
                TELECOMS_BOOTCAMP_MANAGE, with("200"));
        assertOperation("/telecoms/bootcamps/{id}/attendance", "post", "saveBootcampAttendance", "Telecoms",
                TELECOMS_BOOTCAMP_MANAGE, with("200"));
    }

    @Test
    void documentsEveryTextileOperation() {
        assertOperation("/textile/bookings", "get", "getTextileCalendar", "Textile", READ,
                Set.of("200", "400", "401", "403", "422"));
        assertOperation("/textile/bookings", "post", "createTextileBooking", "Textile", MANAGE,
                Set.of("201", "400", "401", "403", "409", "422"));
        assertOperation("/textile/bookings/{id}/cancel", "post", "cancelTextileBooking", "Textile", MANAGE, with("200"));
        assertOperation("/textile/bookings/{id}/attendees", "post", "addTextileAttendee", "Textile", MANAGE, with("201"));
        assertOperation("/textile/bookings/{id}/attendees/{attendeeId}", "put", "setTextileAttendance", "Textile", MANAGE,
                with("200"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void documentsTextileOrderPermissionsAndPriceQuantityLimit() {
        Set<String> creators = Set.of("ADMINISTRATOR", "DEPARTMENT_COORDINATOR", "TEXTILE_DOMAIN_OWNER", "RECEPTIONIST");
        assertOperation("/textile/orders", "get", "listTextileOrders", "Textile", READ,
                Set.of("200", "401", "403"));
        assertOperation("/textile/orders", "post", "createTextileOrder", "Textile", creators,
                Set.of("201", "400", "401", "403", "422"));
        assertOperation("/textile/orders/{id}", "get", "getTextileOrder", "Textile", READ,
                Set.of("200", "401", "403", "404"));
        assertOperation("/textile/orders/{id}", "put", "updateTextileDraft", "Textile", creators,
                Set.of("200", "400", "401", "403", "404", "409", "422"));
        assertOperation("/textile/orders/{id}/photo", "get", "getTextileOrderPhoto", "Textile", READ,
                Set.of("200", "401", "403", "404"));
        assertOperation("/textile/price-list", "get", "listTextilePriceItems", "Textile", READ,
                Set.of("200", "401", "403"));

        Map<String, Object> priceQuantity = (Map<String, Object>) properties("TextileQuoteRequest")
                .get("priceQuantity");
        assertEquals(2_147_483_647, ((Number) priceQuantity.get("maximum")).intValue());
    }

    @Test
    void enumsMatchTheCode() {
        assertEquals(names(MediaBoardStatus.values()), enumValues("MediaBoardStatus"));
        assertEquals(names(PaymentStatus.values()), enumValues("PaymentStatus"));
        assertEquals(withRole(names(PaymentStatus.values()), "FREE"), propertyEnum("MediaBoardPayment", "status"));
        assertEquals(names(ApiUserRole.values()), enumValues("ApiUserRole"));
        assertEquals(names(NotificationType.values()), propertyEnum("Notification", "type"));
        assertEquals(names(AccountKind.values()), propertyEnum("TrainingParticipant", "participantType"));
        assertEquals(names(TrainingTrack.values()), propertyEnum("CreateTrainingSessionRequest", "track"));
        assertEquals(names(TextileKind.values()), propertyEnum("TextileBooking", "kind"));
        assertEquals(names(TextileBookingStatus.values()), propertyEnum("TextileBooking", "status"));
        assertEquals(names(LabBookingStatus.values()), propertyEnum("LabBooking", "status"));
        assertEquals(names(BootcampAttendance.values()), propertyEnum("SaveBootcampAttendanceRequest", "attendance", "status"));
    }

    @Test
    void schemaFieldsMatchTheResponseAndRequestRecords() {
        assertFields("MediaBoardRequest", MediaBoardRequest.class);
        assertFields("MediaBoardOverview", MediaBoardOverview.class);
        assertFields("UpdateMediaStatusRequest", UpdateMediaStatusRequest.class);
        assertFields("UpdateMediaDetailsRequest", UpdateMediaDetailsRequest.class);
        assertFields("MediaRequestQuoteRequest", MediaRequestQuoteRequest.class);
        assertFields("MediaContractDocument", MediaContractDocumentResponse.class);
        assertFields("TimetableEntry", TimetableEntryResponse.class);
        assertFields("LabBooking", LabBookingResponse.class);
        assertFields("LabCalendar", LabCalendarResponse.class);
        assertFields("CreateLabBookingRequest", CreateLabBookingRequest.class);
        assertFields("TextileAttendee", AttendeeResponse.class);
        assertFields("TextileBooking", TextileBookingResponse.class);
        assertFields("TextileCalendar", TextileCalendarResponse.class);
        assertFields("CreateTextileBookingRequest", CreateTextileBookingRequest.class);
        assertFields("CancelTextileBookingRequest", CancelTextileBookingRequest.class);
        assertFields("AddAttendeeRequest", AddAttendeeRequest.class);
        assertFields("SetAttendanceRequest", SetAttendanceRequest.class);
        assertFields("Bootcamp", BootcampResponse.class);
        assertFields("BootcampList", BootcampListResponse.class);
        assertFields("CreateBootcampRequest", CreateBootcampRequest.class);
        assertFields("EnrollBootcampRequest", EnrollBootcampRequest.class);
        assertFields("SaveBootcampAttendanceRequest", SaveBootcampAttendanceRequest.class);
        assertFields("TrainingSession", SessionResponse.class);
        assertFields("TrainingParticipant", ParticipantResponse.class);
        assertFields("CreateTrainingSessionRequest", CreateSessionRequest.class);
        assertFields("MentorshipFollowUp", FollowUpResponse.class);
        assertFields("CreateMentorshipFollowUpRequest", CreateFollowUpRequest.class);
        assertFields("UpdateMentorshipFollowUpRequest", UpdateFollowUpRequest.class);
        assertFields("MediaBoardPayment", MediaBoardRequest.Payment.class);
    }

    @Test
    void documentsTrainingAndFollowUpLimits() {
        assertEquals(2_000, constraint("CreateTrainingSessionRequest", "modules", "maxLength"));
        assertEquals(200, constraint("CreateTrainingSessionRequest", "certificateTitle", "maxLength"));
        assertEquals(0, constraint("CreateTrainingSessionRequest", "studentFee", "minimum"));
        assertEquals(0, constraint("CreateTrainingSessionRequest", "publicFee", "minimum"));
        assertEquals(1_000, constraint("CreateMentorshipFollowUpRequest", "outcome", "maxLength"));
        assertEquals(1_000, constraint("CreateMentorshipFollowUpRequest", "nextSteps", "maxLength"));
        assertEquals(100, constraint("CreateMentorshipFollowUpRequest", "progressPercent", "maximum"));
        assertEquals(1_000, constraint("UpdateMentorshipFollowUpRequest", "outcome", "maxLength"));
        assertEquals(1_000, constraint("UpdateMentorshipFollowUpRequest", "nextSteps", "maxLength"));
        assertEquals(100, constraint("UpdateMentorshipFollowUpRequest", "progressPercent", "maximum"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void nestedBootcampObjectsMatchTheCode() {
        Map<String, Object> bootcamp = (Map<String, Object>) properties("Bootcamp");
        Map<String, Object> enrolled = (Map<String, Object>) ((Map<String, Object>) bootcamp.get("enrolled")).get("items");
        Map<String, Object> attendance = (Map<String, Object>) ((Map<String, Object>) bootcamp.get("attendance")).get("items");
        assertEquals(components(BootcampResponse.Participant.class),
                new TreeSet<>(((Map<String, Object>) enrolled.get("properties")).keySet()));
        assertEquals(components(BootcampResponse.AttendanceEntry.class),
                new TreeSet<>(((Map<String, Object>) attendance.get("properties")).keySet()));
        Map<String, Object> request = (Map<String, Object>) ((Map<String, Object>) properties("SaveBootcampAttendanceRequest")
                .get("attendance")).get("items");
        assertEquals(components(SaveBootcampAttendanceRequest.Entry.class),
                new TreeSet<>(((Map<String, Object>) request.get("properties")).keySet()));
    }

    // ----- helpers

    private static Set<String> with(String success) {
        Set<String> codes = new TreeSet<>(WRITE_ERRORS);
        codes.add(success);
        return codes;
    }

    private static Set<String> withRole(Set<String> roles, String role) {
        Set<String> updated = new TreeSet<>(roles);
        updated.add(role);
        return updated;
    }

    @SuppressWarnings("unchecked")
    private static int constraint(String schemaName, String propertyName, String constraintName) {
        Map<String, Object> property = (Map<String, Object>) properties(schemaName).get(propertyName);
        return ((Number) property.get(constraintName)).intValue();
    }

    @SuppressWarnings("unchecked")
    private static void assertOperation(
            String path, String method, String operationId, String tag, Set<String> roles, Set<String> responses) {
        Map<String, Object> operation = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>)
                spec.get("paths")).get(path)).get(method);
        assertEquals(operationId, operation.get("operationId"), path + " " + method);
        assertEquals(List.of(tag), operation.get("tags"), path + " " + method);
        assertEquals(roles, Set.copyOf((List<String>) operation.get("x-required-roles")), path + " " + method);
        assertEquals(responses, ((Map<String, Object>) operation.get("responses")).keySet(), path + " " + method);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> schema(String name) {
        return (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>) spec.get("components"))
                .get("schemas")).get(name);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> properties(String name) {
        return (Map<String, Object>) schema(name).get("properties");
    }

    /** Every record component is a documented property, and every documented property is a component. */
    private static void assertFields(String schemaName, Class<? extends Record> type) {
        assertEquals(components(type), new TreeSet<>(properties(schemaName).keySet()), schemaName);
    }

    @SuppressWarnings("unchecked")
    private static Set<String> enumValues(String name) {
        return new TreeSet<>((List<String>) schema(name).get("enum"));
    }

    @SuppressWarnings("unchecked")
    private static Set<String> propertyEnum(String schemaName, String... path) {
        Map<String, Object> node = properties(schemaName);
        Map<String, Object> property = (Map<String, Object>) node.get(path[0]);
        for (int index = 1; index < path.length; index++) {
            property = (Map<String, Object>) ((Map<String, Object>) ((Map<String, Object>) property.get("items"))
                    .get("properties")).get(path[index]);
        }
        return new TreeSet<>((List<String>) property.get("enum"));
    }

    private static Set<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> components(Class<? extends Record> type) {
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
