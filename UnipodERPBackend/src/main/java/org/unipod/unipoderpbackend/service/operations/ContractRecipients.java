package org.unipod.unipoderpbackend.service.operations;

import tools.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.unipod.unipoderpbackend.model.operations.MediaContract;
import tools.jackson.databind.ObjectMapper;

/** Who hears about a contract: the assigned staff and the client contact (non-email entries are skipped later). */
final class ContractRecipients {
    private ContractRecipients() {}

    static List<String> of(MediaContract contract, ObjectMapper mapper) {
        List<String> recipients = new ArrayList<>();
        try {
            JsonNode staff = mapper.readTree(contract.getAssignedStaff() == null ? "[]" : contract.getAssignedStaff());
            if (staff.isArray()) {
                staff.forEach(entry -> recipients.add(entry.asText()));
            }
        } catch (RuntimeException ignored) {
            // Unreadable staff list: fall back to the client contact alone.
        }
        if (contract.getClientEmail() != null) {
            recipients.add(contract.getClientEmail());
        }
        return recipients;
    }
}
