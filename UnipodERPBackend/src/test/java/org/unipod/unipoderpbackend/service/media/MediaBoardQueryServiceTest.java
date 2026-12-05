package org.unipod.unipoderpbackend.service.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;
import org.unipod.unipoderpbackend.repository.operations.MediaRequestRepository;

class MediaBoardQueryServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-12T05:00:00Z");

    private final MediaRequestRepository requests = mock(MediaRequestRepository.class);
    private final MediaPaymentStatusResolver paymentStatus = mock(MediaPaymentStatusResolver.class);
    private final MediaBoardQueryService service = new MediaBoardQueryService(
            requests, Clock.fixed(NOW, ZoneOffset.UTC), paymentStatus);

    @Test
    void resolvesPaymentForTheWholeBoardInOneBatch() {
        MediaRequest first = request("Photography");
        MediaRequest second = request("Podcast");
        MediaRequestRepository.BoardRow firstRow = mock(MediaRequestRepository.BoardRow.class);
        MediaRequestRepository.BoardRow secondRow = mock(MediaRequestRepository.BoardRow.class);
        when(firstRow.getRequest()).thenReturn(first);
        when(firstRow.getStudio()).thenReturn(null);
        when(secondRow.getRequest()).thenReturn(second);
        when(secondRow.getStudio()).thenReturn(null);
        when(requests.findBoard()).thenReturn(List.of(firstRow, secondRow));
        when(paymentStatus.statuses(List.of(first, second))).thenReturn(Map.of(
                first.getId(), "AWAITING_PROOF", second.getId(), "CONFIRMED"));

        var cards = service.requests();

        assertEquals(2, cards.size());
        assertEquals("AWAITING_PROOF", cards.get(0).payment().status());
        assertEquals("CONFIRMED", cards.get(1).payment().status());
        verify(paymentStatus).statuses(List.of(first, second));
        verify(paymentStatus, never()).status(any(MediaRequest.class));
    }

    private static MediaRequest request(String title) {
        UUID id = UUID.randomUUID();
        return new MediaRequest(
                id, "MRQ-" + id.toString().substring(0, 8), null, null, "owner@example.test", title, NOW);
    }
}
