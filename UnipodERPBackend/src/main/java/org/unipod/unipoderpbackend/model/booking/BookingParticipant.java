package org.unipod.unipoderpbackend.model.booking;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A submitter taking part in a booking (a podcast guest, for example) without being its requester. */
@Entity
@Table(name = "booking_participants")
public class BookingParticipant {
    @EmbeddedId
    private Key id;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    protected BookingParticipant() {
    }

    public BookingParticipant(UUID bookingId, UUID userId, Instant addedAt) {
        this.id = new Key(bookingId, userId);
        this.addedAt = addedAt;
    }

    public UUID getBookingId() {
        return id.bookingId;
    }

    public UUID getUserId() {
        return id.userId;
    }

    public Instant getAddedAt() {
        return addedAt;
    }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "booking_id", nullable = false)
        private UUID bookingId;

        @Column(name = "user_id", nullable = false)
        private UUID userId;

        protected Key() {
        }

        public Key(UUID bookingId, UUID userId) {
            this.bookingId = bookingId;
            this.userId = userId;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key
                    && Objects.equals(bookingId, key.bookingId) && Objects.equals(userId, key.userId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(bookingId, userId);
        }
    }
}
