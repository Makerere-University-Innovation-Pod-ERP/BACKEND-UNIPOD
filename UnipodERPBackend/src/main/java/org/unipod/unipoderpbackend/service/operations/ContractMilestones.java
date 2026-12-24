package org.unipod.unipoderpbackend.service.operations;

import tools.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * A contract's payment milestones read from their stored JSON: a label, a due date and an optional
 * amount. Strings and malformed entries are tolerated, because older contracts stored plain text.
 */
final class ContractMilestones {
    record Milestone(int index, String label, LocalDate date, Long amount) {
        /** Stable marker for "this milestone's reminder was sent"; changes if the date is moved. */
        String reminderKey() {
            return index + ":" + date;
        }
    }

    /** How the scheduled amounts compare with the agreed price (decision 5: flag, do not block). */
    record Check(long scheduledTotal, long agreedPrice) {
        boolean overScheduled() {
            return scheduledTotal > agreedPrice;
        }

        long overBy() {
            return Math.max(0, scheduledTotal - agreedPrice);
        }
    }

    private ContractMilestones() {}

    static List<Milestone> parse(JsonNode node) {
        List<Milestone> milestones = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return milestones;
        }
        int index = 0;
        for (JsonNode entry : node) {
            index++;
            if (!entry.isObject()) {
                milestones.add(new Milestone(index, entry.asText(), null, null));
                continue;
            }
            String label = entry.hasNonNull("label") ? entry.get("label").asText() : "Milestone " + index;
            milestones.add(new Milestone(index, label, date(entry), entry.hasNonNull("amount") ? entry.get("amount").asLong() : null));
        }
        return milestones;
    }

    static Check check(List<Milestone> milestones, long agreedPrice) {
        long total = 0;
        for (Milestone milestone : milestones) {
            total += milestone.amount() == null ? 0 : milestone.amount();
        }
        return new Check(total, agreedPrice);
    }

    private static LocalDate date(JsonNode entry) {
        for (String key : new String[] {"date", "due_date", "dueDate"}) {
            if (entry.hasNonNull(key)) {
                try {
                    return LocalDate.parse(entry.get(key).asText().strip());
                } catch (DateTimeParseException ignored) {
                    return null;
                }
            }
        }
        return null;
    }
}
