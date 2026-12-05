package org.unipod.unipoderpbackend.dto.reception.frontend;
import java.util.List;
public record ReceptionForwardRequest(String departmentId, List<String> checkedItemIds, String comment) {}
