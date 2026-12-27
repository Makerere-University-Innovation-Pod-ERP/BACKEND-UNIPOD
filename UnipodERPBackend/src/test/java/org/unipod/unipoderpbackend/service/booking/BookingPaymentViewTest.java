package org.unipod.unipoderpbackend.service.booking;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.dto.booking.BookingResponse;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.booking.Booking;
import org.unipod.unipoderpbackend.model.booking.Facility;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.finance.InvoiceStatus;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.booking.BookingParticipantRepository;
import org.unipod.unipoderpbackend.repository.booking.BookingRepository;
import org.unipod.unipoderpbackend.repository.booking.FacilityRepository;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;
import org.unipod.unipoderpbackend.repository.operations.MachineBookingEligibilityRepository;
import org.unipod.unipoderpbackend.repository.operations.TimetableBlockRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.submitter.SubmitterDirectoryService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BookingPaymentViewTest {
    private static final UUID ID = UUID.randomUUID();
    private static final String EMAIL = "student@example.org";

    private final BookingRepository bookings = mock(BookingRepository.class);
    private final ApiUserRepository users = mock(ApiUserRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);

    private BookingService service(Map<String, Boolean> requiredByRole) {
        return new BookingService(
                bookings, mock(FacilityRepository.class), mock(NotificationService.class), mock(AuditTrail.class),
                mock(TimetableBlockRepository.class), mock(MachineBookingEligibilityRepository.class),
                mock(DepartmentLookup.class), Clock.fixed(Instant.parse("2026-11-16T09:00:00Z"), ZoneOffset.UTC),
                mock(BookingParticipantRepository.class), mock(SubmitterDirectoryService.class), users, invoices,
                new BookingPaymentConfig(requiredByRole));
    }

    private BookingResponse get(BookingService service) {
        Booking booking = mock(Booking.class);
        Facility facility = mock(Facility.class);
        when(booking.getId()).thenReturn(ID);
        when(booking.getFacility()).thenReturn(facility);
        when(booking.getRequesterId()).thenReturn(EMAIL);
        when(bookings.findById(ID)).thenReturn(Optional.of(booking));
        return service.get(ID);
    }

    private void requesterIs(ApiUserRole role) {
        ApiUser user = mock(ApiUser.class);
        when(user.getRole()).thenReturn(role);
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
    }

    private void invoiceIs(InvoiceStatus status) {
        Invoice invoice = mock(Invoice.class);
        when(invoice.getStatus()).thenReturn(status);
        when(invoices.findFirstBySourceTypeAndSourceIdOrderByCreatedAtDescIdDesc(
                eq(InvoiceSourceType.BOOKING), any())).thenReturn(Optional.of(invoice));
    }

    @Test
    void freeWhenNoRoleIsChargedAndNothingIsLookedUp() {
        BookingResponse response = get(service(Map.of()));

        assertFalse(response.paymentRequired());
        assertEquals("NOT_REQUIRED", response.paymentStatus());
        verifyNoInteractions(users, invoices);
    }

    @Test
    void awaitingPaymentWhenTheRequesterRoleIsChargedAndNothingIsPaid() {
        requesterIs(ApiUserRole.SUBMITTER);

        BookingResponse response = get(service(Map.of("SUBMITTER", true)));

        assertTrue(response.paymentRequired());
        assertEquals("AWAITING_PAYMENT", response.paymentStatus());
    }

    @Test
    void paidOnceTheBookingInvoiceIsPaid() {
        requesterIs(ApiUserRole.SUBMITTER);
        invoiceIs(InvoiceStatus.PAID);

        BookingResponse response = get(service(Map.of("SUBMITTER", true)));

        assertTrue(response.paymentRequired());
        assertEquals("PAID", response.paymentStatus());
    }

    @Test
    void freeForARoleThatIsNotCharged() {
        requesterIs(ApiUserRole.MULTIMEDIA_OFFICER);

        BookingResponse response = get(service(Map.of("SUBMITTER", true)));

        assertFalse(response.paymentRequired());
        assertEquals("NOT_REQUIRED", response.paymentStatus());
    }
}
