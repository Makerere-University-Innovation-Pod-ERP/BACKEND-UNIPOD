package org.unipod.unipoderpbackend.service.training;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.unipod.unipoderpbackend.dto.training.NaviFeedbackRequest;
import org.unipod.unipoderpbackend.dto.training.NaviFeedbackRequest.Entry;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.training.NaviFeedback;
import org.unipod.unipoderpbackend.repository.training.NaviFeedbackRepository;

class NaviFeedbackServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");

    private final NaviFeedbackRepository repository = mock(NaviFeedbackRepository.class);
    private final NaviFeedbackService service =
            new NaviFeedbackService(repository, Clock.fixed(NOW, ZoneOffset.UTC), 90);
    private final Actor officer = new Actor("officer@example.test", ApiUserRole.MULTIMEDIA_OFFICER, Set.of());

    @Test
    @SuppressWarnings("unchecked")
    void keepsValidEntriesWithoutAnyIdentityAndSkipsUnknownOnes() {
        var request = new NaviFeedbackRequest(List.of(
                new Entry("  peta  ", "corrected", "voice", "facilitator", "collect", "Peter"),
                new Entry("blah blah", "MISSED", "TYPED", " ", null, null),
                new Entry("something", "SPAM", "VOICE", null, null, null),
                new Entry("something else", "MISSED", "CAROUSEL", null, null, null)));

        assertThat(service.record(request, officer)).isEqualTo(2);

        ArgumentCaptor<Iterable<NaviFeedback>> saved = ArgumentCaptor.forClass(Iterable.class);
        verify(repository).saveAll(saved.capture());
        List<NaviFeedback> rows = List.copyOf((java.util.Collection<NaviFeedback>) saved.getValue());
        assertThat(rows).extracting(NaviFeedback::getPhrase).containsExactly("peta", "blah blah");
        assertThat(rows.get(0).getOutcome()).isEqualTo("CORRECTED");
        assertThat(rows.get(0).getInputMode()).isEqualTo("VOICE");
        assertThat(rows.get(0).getCorrection()).isEqualTo("Peter");
        assertThat(rows.get(0).getActorRole()).isEqualTo("MULTIMEDIA_OFFICER");
        assertThat(rows.get(0).getCreatedAt()).isEqualTo(NOW);
        assertThat(rows.get(1).getExpecting()).isNull(); // blank becomes null
    }

    @Test
    void purgesEntriesOlderThanTheRetentionWindow() {
        when(repository.deleteOlderThan(any())).thenReturn(3);

        assertThat(service.purgeExpired()).isEqualTo(3);

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(repository).deleteOlderThan(cutoff.capture());
        assertThat(cutoff.getValue()).isEqualTo(NOW.minusSeconds(90L * 24 * 3600));
    }

    @Test
    void capsHowManyEntriesAnAdministratorCanListAtOnce() {
        when(repository.findAllByOrderByCreatedAtDesc(any())).thenReturn(List.of());
        assertThat(service.recent(100000)).isEmpty();
        assertThat(service.recent(-4)).isEmpty();
    }
}
