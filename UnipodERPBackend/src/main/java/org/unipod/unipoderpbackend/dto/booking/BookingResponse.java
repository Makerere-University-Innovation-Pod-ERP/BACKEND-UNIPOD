package org.unipod.unipoderpbackend.dto.booking;

import java.time.Instant;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.booking.Booking;
import org.unipod.unipoderpbackend.model.booking.BookingStatus;

public record BookingResponse(
        UUID id,
        String reference,
        UUID facilityId,
        String facilityName,
        String facilityLocation,
        String requesterId,
        String purpose,
        Instant startsAt,
        Instant endsAt,
        int attendees,
        String operator,
        BookingStatus status,
        String rejectionReason,
        String requestType,
        boolean isEquipmentRequest,
        String equipmentName,
        String purposeDetail,
        String decisionNote,
        Instant decidedAt,
        String conditionOut,
        String conditionReturned,
        Instant returnedAt,
        String returnNotes,
        Instant createdAt,
        Instant updatedAt,
        boolean paymentRequired,
        String paymentStatus
) {
    /** NOT_REQUIRED, AWAITING_PAYMENT or PAID: what the requester still owes before this booking can be approved. */
    public static final String NOT_REQUIRED = "NOT_REQUIRED";
    public static final String AWAITING_PAYMENT = "AWAITING_PAYMENT";
    public static final String PAID = "PAID";

    public static BookingResponse from(Booking booking) {
        return new BookingResponse(
                booking.getId(),
                booking.getReference(),
                booking.getFacility().getId(),
                booking.getFacility().getName(),
                booking.getFacility().getLocation(),
                booking.getRequesterId(),
                booking.getPurpose(),
                booking.getStartsAt(),
                booking.getEndsAt(),
                booking.getAttendees(),
                booking.getOperator(),
                booking.getStatus(),
                booking.getRejectionReason(),
                booking.getRequestType(),
                booking.isEquipmentRequest(),
                booking.getEquipmentName(),
                booking.getPurposeDetail(),
                booking.getDecisionNote(),
                booking.getDecidedAt(),
                booking.getConditionOut(),
                booking.getConditionReturned(),
                booking.getReturnedAt(),
                booking.getReturnNotes(),
                booking.getCreatedAt(),
                booking.getUpdatedAt(),
                false,
                NOT_REQUIRED
        );
    }

    public BookingResponse withPayment(boolean required, String status) {
        return new BookingResponse(
                id, reference, facilityId, facilityName, facilityLocation, requesterId, purpose, startsAt, endsAt,
                attendees, operator, this.status, rejectionReason, requestType, isEquipmentRequest, equipmentName,
                purposeDetail, decisionNote, decidedAt, conditionOut, conditionReturned, returnedAt, returnNotes,
                createdAt, updatedAt, required, status);
    }

    public static BookingResponse forSubmitter(Booking booking) {
        return forSubmitter(from(booking));
    }

    /** The submitter's view hides the staff decision and return notes; the payment status stays, they are the ones who pay. */
    public static BookingResponse forSubmitter(BookingResponse response) {
        return new BookingResponse(
                response.id(), response.reference(), response.facilityId(), response.facilityName(),
                response.facilityLocation(), response.requesterId(), response.purpose(), response.startsAt(),
                response.endsAt(), response.attendees(), response.operator(), response.status(),
                response.rejectionReason(), response.requestType(), response.isEquipmentRequest(),
                response.equipmentName(), response.purposeDetail(), null, null, null, null, null, null,
                response.createdAt(), response.updatedAt(), response.paymentRequired(), response.paymentStatus()
        );
    }
}
