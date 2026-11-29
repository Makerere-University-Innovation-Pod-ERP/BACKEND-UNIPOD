package org.unipod.unipoderpbackend.dto.reception.frontend;
import java.util.List;
public record ReceptionMissingInfoRequest(List<String> items, String note, String dueDate) {}
