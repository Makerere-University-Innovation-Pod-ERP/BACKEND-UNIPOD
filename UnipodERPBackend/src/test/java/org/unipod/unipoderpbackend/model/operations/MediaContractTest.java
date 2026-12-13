package org.unipod.unipoderpbackend.model.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.unipod.unipoderpbackend.exception.operations.InvalidOperationsRequestException;
import org.unipod.unipoderpbackend.exception.operations.SignedContractDocumentRequiredException;

class MediaContractTest {
    private static final Instant T0 = Instant.parse("2026-12-10T08:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    @Test
    void signingRequiresADocumentAndLeavesTheContractDraft() {
        MediaContract contract = draftContract();

        assertThrows(SignedContractDocumentRequiredException.class,
                () -> contract.transitionTo(MediaContractStatus.SIGNED, null, "coord@test.local", T1));

        assertEquals("DRAFT", contract.getStatus());
        assertNull(contract.getSignedContractDocId());
        assertNull(contract.getSignedBy());
        assertNull(contract.getSignedAt());
        assertEquals(T0, contract.getUpdatedAt());
    }

    @Test
    void signingRecordsTheDocumentTheSignerAndTheSigningTime() {
        MediaContract contract = draftContract();
        UUID documentId = UUID.randomUUID();

        contract.transitionTo(MediaContractStatus.SIGNED, documentId, "coord@test.local", T1);

        assertEquals("SIGNED", contract.getStatus());
        assertEquals(documentId, contract.getSignedContractDocId());
        assertEquals("coord@test.local", contract.getSignedBy());
        assertEquals(T1, contract.getSignedAt());
        assertEquals(T1, contract.getUpdatedAt());
    }

    @Test
    void signingCanUseADocumentAlreadyAttachedToTheDraft() {
        MediaContract contract = draftContract();
        UUID documentId = UUID.randomUUID();
        contract.updateDetails("Client", "Media event", LocalDate.of(2027, 1, 15), null, 1_000,
                "UGX", "[]", documentId, "[]", T1);

        contract.transitionTo(MediaContractStatus.SIGNED, null, "coord@test.local", T1.plusSeconds(60));

        assertEquals(documentId, contract.getSignedContractDocId());
        assertNotNull(contract.getSignedAt());
    }

    @Test
    void aDocumentCannotBeSuppliedWhenTheContractIsNotBeingSigned() {
        MediaContract contract = draftContract();

        assertThrows(InvalidOperationsRequestException.class,
                () -> contract.transitionTo(MediaContractStatus.CANCELLED, UUID.randomUUID(),
                        "coord@test.local", T1));

        assertEquals("DRAFT", contract.getStatus());
    }

    private static MediaContract draftContract() {
        return new MediaContract(UUID.randomUUID(), "MCTR-2026-0001", "Client", "Media event",
                LocalDate.of(2027, 1, 15), null, 1_000, "UGX", "[]", null, "[]",
                "creator@test.local", T0);
    }
}
