package org.unipod.unipoderpbackend.service.operations;

import tools.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.finance.InvoiceStatus;
import org.unipod.unipoderpbackend.model.operations.MediaContract;
import org.unipod.unipoderpbackend.repository.finance.InvoiceRepository;
import org.unipod.unipoderpbackend.repository.operations.MediaContractRepository;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;
import tools.jackson.databind.ObjectMapper;

/**
 * Reminds a contract's team and client once about each payment milestone that is due within the
 * lead window or already overdue (B-BE5). A milestone whose invoice is paid is skipped. The marker
 * is saved in the same transaction as the notification, so a retry or a second run never repeats it.
 */
@Service
public class MediaContractMilestoneReminders {
    private static final Logger log = LoggerFactory.getLogger(MediaContractMilestoneReminders.class);
    private static final ZoneId KAMPALA = ZoneId.of("Africa/Kampala");
    private static final Limit BATCH = Limit.of(200);

    private final MediaContractRepository contracts;
    private final InvoiceRepository invoices;
    private final StandardNotifications notifications;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final long leadDays;
    private final TransactionTemplate transaction;

    public MediaContractMilestoneReminders(
            MediaContractRepository contracts,
            InvoiceRepository invoices,
            StandardNotifications notifications,
            ObjectMapper mapper,
            Clock clock,
            @Value("${media.contracts.milestone-reminder-lead-days:3}") long leadDays,
            PlatformTransactionManager transactionManager) {
        this.contracts = contracts;
        this.invoices = invoices;
        this.notifications = notifications;
        this.mapper = mapper;
        this.clock = clock;
        this.leadDays = leadDays;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** One sweep over signed and running contracts; returns how many reminders were sent. */
    public int sendDueReminders() {
        int sent = 0;
        for (UUID id : contracts.findOpenIds(BATCH)) {
            try {
                sent += transaction.execute(status -> remindContract(id));
            } catch (RuntimeException exception) {
                log.warn("Milestone reminders skipped contract {}: {}", id, exception.getMessage());
            }
        }
        return sent;
    }

    /** Runs inside the transaction the sweep opens for each contract (a self-call would bypass @Transactional). */
    int remindContract(UUID id) {
        MediaContract contract = contracts.findByIdForUpdate(id).orElse(null);
        if (contract == null || !("SIGNED".equals(contract.getStatus()) || "IN_PROGRESS".equals(contract.getStatus()))) {
            return 0;
        }
        List<ContractMilestones.Milestone> milestones = ContractMilestones.parse(read(contract.getMilestonePaymentDates()));
        LocalDate horizon = LocalDate.now(clock.withZone(KAMPALA)).plusDays(leadDays);
        Set<String> sentKeys = new HashSet<>();
        read(contract.getMilestoneRemindersSent()).forEach(key -> sentKeys.add(key.asText()));
        Set<Integer> paid = null;

        List<String> recipients = ContractRecipients.of(contract, mapper);
        int sent = 0;
        for (ContractMilestones.Milestone milestone : milestones) {
            if (milestone.date() == null || milestone.date().isAfter(horizon) || sentKeys.contains(milestone.reminderKey())) {
                continue;
            }
            if (paid == null) {
                paid = paidMilestones(contract, milestones.size());
            }
            sentKeys.add(milestone.reminderKey());
            if (paid.contains(milestone.index())) {
                continue;
            }
            notifications.milestoneDue(contract.getId(), contract.getCode(), milestone.label(), milestone.date(), recipients);
            sent++;
        }
        if (sentKeys.size() != read(contract.getMilestoneRemindersSent()).size()) {
            contract.setMilestoneRemindersSent(write(new ArrayList<>(sentKeys)), clock.instant());
            contracts.save(contract);
        }
        return sent;
    }

    /** 1-based milestone positions whose invoice is already paid (invoices are stored in milestone order). */
    private Set<Integer> paidMilestones(MediaContract contract, int milestoneCount) {
        List<UUID> ids = new ArrayList<>();
        read(contract.getInvoiceIds()).forEach(node -> {
            try {
                ids.add(UUID.fromString(node.asText()));
            } catch (IllegalArgumentException ignored) {
                // A stored id we cannot read simply does not count as paid.
            }
        });
        Set<Integer> paid = new HashSet<>();
        if (ids.size() != milestoneCount) {
            return paid;
        }
        var byId = new java.util.HashMap<UUID, InvoiceStatus>();
        invoices.findAllById(ids).forEach(invoice -> byId.put(invoice.getId(), invoice.getStatus()));
        for (int i = 0; i < ids.size(); i++) {
            if (byId.get(ids.get(i)) == InvoiceStatus.PAID) {
                paid.add(i + 1);
            }
        }
        return paid;
    }

    private JsonNode read(String json) {
        try {
            return mapper.readTree(json == null ? "[]" : json);
        } catch (RuntimeException exception) {
            return mapper.createArrayNode();
        }
    }

    private String write(List<String> keys) {
        try {
            return mapper.writeValueAsString(keys);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Could not store milestone reminder markers.", exception);
        }
    }
}
