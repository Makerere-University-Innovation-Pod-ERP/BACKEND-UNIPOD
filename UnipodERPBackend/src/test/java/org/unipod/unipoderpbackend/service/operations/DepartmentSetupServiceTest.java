package org.unipod.unipoderpbackend.service.operations;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;

@SpringBootTest
@Transactional
class DepartmentSetupServiceTest {
    @Autowired
    private DepartmentSetupService setup;

    @Autowired
    private DepartmentAccess access;

    @Autowired
    private DepartmentLookup departments;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void leavesTheMultimediaDepartmentUsableAndDoesNotDuplicateRows() {
        setup.ensureMultimediaDepartment("Multimedia", "multimedia@unipod.test", "Multimedia Studio", "Block A", 12);

        assertDoesNotThrow(() -> access.requireSector(DepartmentCode.MULTIMEDIA));
        assertFalse(departments.facilityIds(DepartmentCode.MULTIMEDIA).isEmpty());

        int sectors = count("sectors", "name");
        int facilities = count("facilities", "department");

        DepartmentSetupService.Result second =
                setup.ensureMultimediaDepartment("Multimedia", "multimedia@unipod.test", "Multimedia Studio", "Block A", 12);

        assertFalse(second.sectorCreated());
        assertFalse(second.facilityCreated());
        assertEquals(sectors, count("sectors", "name"));
        assertEquals(facilities, count("facilities", "department"));
    }

    @Test
    void switchesANonActiveMultimediaDepartmentBackOn() {
        setup.ensureMultimediaDepartment("Multimedia", "multimedia@unipod.test", "Multimedia Studio", "Block A", 12);
        jdbcTemplate.update(
                "UPDATE sectors SET active = FALSE "
                        + "WHERE btrim(regexp_replace(lower(name), '[\\s_-]+', ' ', 'g')) IN ('multimedia', 'media')");

        DepartmentSetupService.Result result =
                setup.ensureMultimediaDepartment("Multimedia", "multimedia@unipod.test", "Multimedia Studio", "Block A", 12);

        assertTrue(result.sectorReactivated());
        assertDoesNotThrow(() -> access.requireSector(DepartmentCode.MULTIMEDIA));
    }

    private int count(String table, String column) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + table
                        + " WHERE btrim(regexp_replace(lower(" + column + "), '[\\s_-]+', ' ', 'g'))"
                        + " IN ('multimedia', 'media')",
                Integer.class);
        return count == null ? 0 : count;
    }
}
