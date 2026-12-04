package org.unipod.unipoderpbackend.repository.operations;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;

class DepartmentLookupTest {
    private final DepartmentLookup departments = new DepartmentLookup(mock(JdbcTemplate.class));

    @Test
    void recognizesSectorAliasesAndNameSeparatorsConsistently() {
        assertTrue(departments.isSectorName(DepartmentCode.MULTIMEDIA, " Multimedia "));
        assertTrue(departments.isSectorName(DepartmentCode.MULTIMEDIA, "MEDIA"));
        assertTrue(departments.isSectorName(DepartmentCode.TELECOMS, "Telecom-Lab"));
        assertFalse(departments.isSectorName(DepartmentCode.MULTIMEDIA, "Textile"));
        assertFalse(departments.isSectorName(DepartmentCode.MULTIMEDIA, null));
    }
}
