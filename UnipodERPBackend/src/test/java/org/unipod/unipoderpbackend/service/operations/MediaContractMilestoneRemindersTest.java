package org.unipod.unipoderpbackend.service.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.mockito.ArgumentCaptor;
import org.unipod.unipoderpbackend.model.finance.Invoice;
import org.unipod.unipoderpbackend.model.finance.InvoiceStatus;
import org.unipod.unipoderpbackend.model.operations.MediaContract;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.operations.MediaContractRepository;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;
import tools.jackson.databind.json.JsonMapper;

class MediaContractMilestoneRemindersTest {
    private static final Instant NOW = Instant.parse("2026-12-24T08:00:00Z");
    private static final UUID CONTRACT_ID = UUID.randomUUID();

    private final MediaContractRepository contracts = mock(MediaContractRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final StandardNotifications notifications = mock(StandardNotifications.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final MediaContractMilestoneReminders reminders = new MediaContractMilestoneReminders(
            contracts, invoices, notifications, JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC), 3, transactions);

    private MediaContract contract(String status, String milestones) {
        MediaContract contract = new MediaContract(CONTRACT_ID, "MCTR-2026-0001", "Acme", "Launch", LocalDate.parse("2027-01-30"),
                null, 1000, "UGX", milestones, null, "[\"producer@example.test\"]", "admin@example.test", NOW);
        contract.setClientEmail("client@example.test", NOW);
        if (!"DRAFT".equals(status)) {
            ReflectionTestUtilsShim.setStatus(contract, status);
        }
        when(contracts.findByIdForUpdate(CONTRACT_ID)).thenReturn(Optional.of(contract));
        return contract;
    }

    @Test
    void remindsOnceForAMilestoneDueWithinTheLeadWindowAndRemembersIt() {
        MediaContract contract = contract("SIGNED",
                "[{\"label\":\"Deposit\",\"date\":\"2026-12-26\"},{\"label\":\"Final\",\"date\":\"2027-02-01\"}]");

        assertEquals(1, reminders.remindContract(CONTRACT_ID));

        ArgumentCaptor<List<String>> to = ArgumentCaptor.forClass(List.class);
        verify(notifications).milestoneDue(any(), anyString(), anyString(), any(LocalDate.class), to.capture());
        assertEquals(List.of("producer@example.test", "client@example.test"), to.getValue());
        assertTrue(contract.getMilestoneRemindersSent().contains("1:2026-12-26"));
        verify(contracts).save(contract);

        // A second sweep sends nothing new.
        assertEquals(0, reminders.remindContract(CONTRACT_ID));
        verify(notifications, times(1)).milestoneDue(any(), anyString(), anyString(), any(), any());
    }

    @Test
    void anOverdueMilestoneIsRemindedToo() {
        contract("IN_PROGRESS", "[{\"label\":\"Deposit\",\"date\":\"2026-12-01\"}]");

        assertEquals(1, reminders.remindContract(CONTRACT_ID));
    }

    @Test
    void aPaidMilestoneIsMarkedButNotRemindedAbout() {
        UUID invoiceId = UUID.randomUUID();
        MediaContract contract = contract("SIGNED", "[{\"label\":\"Deposit\",\"date\":\"2026-12-25\"}]");
        contract.setInvoiceIds("[\"" + invoiceId + "\"]", NOW);
        Invoice invoice = mock(Invoice.class);
        when(invoice.getId()).thenReturn(invoiceId);
        when(invoice.getStatus()).thenReturn(InvoiceStatus.PAID);
        when(invoices.findAllById(any())).thenReturn(List.of(invoice));

        assertEquals(0, reminders.remindContract(CONTRACT_ID));

        verify(notifications, never()).milestoneDue(any(), anyString(), anyString(), any(), any());
        assertTrue(contract.getMilestoneRemindersSent().contains("1:2026-12-25"));
    }

    @Test
    void aDraftOrFarOffContractIsIgnored() {
        contract("DRAFT", "[{\"label\":\"Deposit\",\"date\":\"2026-12-25\"}]");
        assertEquals(0, reminders.remindContract(CONTRACT_ID));

        contract("SIGNED", "[{\"label\":\"Deposit\",\"date\":\"2027-03-01\"},{\"label\":\"No date\"}]");
        assertEquals(0, reminders.remindContract(CONTRACT_ID));
        verify(notifications, never()).milestoneDue(any(), anyString(), anyString(), any(), any());
    }

    @Test
    void theSweepKeepsGoingWhenOneContractFails() {
        UUID broken = UUID.randomUUID();
        when(contracts.findOpenIds(any())).thenReturn(List.of(broken, CONTRACT_ID));
        when(contracts.findByIdForUpdate(broken)).thenThrow(new IllegalStateException("boom"));
        contract("SIGNED", "[{\"label\":\"Deposit\",\"date\":\"2026-12-26\"}]");

        assertEquals(1, reminders.sendDueReminders());
    }

    /** MediaContract has no public status setter; the transition rules are covered by its own tests. */
    private static final class ReflectionTestUtilsShim {
        static void setStatus(MediaContract contract, String status) {
            org.springframework.test.util.ReflectionTestUtils.setField(contract, "status", status);
        }
    }
}
