package org.unipod.unipoderpbackend.dto.reception.frontend;
import java.util.List;
public record ReceptionOpenRequestResponse(List<String> items, String note, String dueDate, String requestedAt, String requestedBy) {}
