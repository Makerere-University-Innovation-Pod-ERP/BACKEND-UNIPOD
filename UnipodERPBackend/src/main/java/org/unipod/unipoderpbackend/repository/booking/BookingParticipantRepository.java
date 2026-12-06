package org.unipod.unipoderpbackend.repository.booking;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.booking.Booking;
import org.unipod.unipoderpbackend.model.booking.BookingParticipant;

public interface BookingParticipantRepository extends JpaRepository<BookingParticipant, BookingParticipant.Key> {
    @Query("select p from BookingParticipant p where p.id.bookingId = :bookingId order by p.addedAt, p.id.userId")
    List<BookingParticipant> findByBookingId(@Param("bookingId") UUID bookingId);

    /** Bookings a submitter was added to, soonest-ending first is left to the caller; newest start first here. */
    @Query("""
            select b from Booking b join fetch b.facility
            where b.id in (select p.id.bookingId from BookingParticipant p where p.id.userId = :userId)
            order by b.startsAt desc, b.id desc
            """)
    List<Booking> findBookingsForParticipant(@Param("userId") UUID userId);
}
