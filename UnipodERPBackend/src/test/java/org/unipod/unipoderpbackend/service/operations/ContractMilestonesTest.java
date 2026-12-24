package org.unipod.unipoderpbackend.service.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ContractMilestonesTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void readsLabelDateAndAmountAndToleratesPlainStrings() {
        List<ContractMilestones.Milestone> milestones = ContractMilestones.parse(mapper.readTree(
                "[{\"label\":\"Deposit\",\"date\":\"2026-12-30\",\"amount\":400},\"Final payment\",{\"date\":\"nonsense\"}]"));

        assertEquals(3, milestones.size());
        assertEquals("Deposit", milestones.get(0).label());
        assertEquals(LocalDate.parse("2026-12-30"), milestones.get(0).date());
        assertEquals(400L, milestones.get(0).amount());
        assertEquals("Final payment", milestones.get(1).label());
        assertNull(milestones.get(1).date());
        assertNull(milestones.get(2).date());
        assertEquals("Milestone 3", milestones.get(2).label());
    }

    @Test
    void aNonArrayOrMissingValueGivesNoMilestones() {
        assertTrue(ContractMilestones.parse(null).isEmpty());
        assertTrue(ContractMilestones.parse(mapper.readTree("{\"a\":1}")).isEmpty());
    }

    @Test
    void flagsMilestonesThatAddUpToMoreThanTheAgreedPrice() {
        var milestones = ContractMilestones.parse(mapper.readTree("[{\"amount\":600},{\"amount\":600},{\"label\":\"No amount\"}]"));

        var over = ContractMilestones.check(milestones, 1000);
        assertTrue(over.overScheduled());
        assertEquals(1200, over.scheduledTotal());
        assertEquals(200, over.overBy());

        var fine = ContractMilestones.check(milestones, 1200);
        assertFalse(fine.overScheduled());
        assertEquals(0, fine.overBy());
    }

    @Test
    void theReminderKeyChangesWhenTheDateMoves() {
        var first = new ContractMilestones.Milestone(1, "Deposit", LocalDate.parse("2026-12-30"), null);
        var moved = new ContractMilestones.Milestone(1, "Deposit", LocalDate.parse("2027-01-10"), null);

        assertEquals("1:2026-12-30", first.reminderKey());
        assertFalse(first.reminderKey().equals(moved.reminderKey()));
    }
}
