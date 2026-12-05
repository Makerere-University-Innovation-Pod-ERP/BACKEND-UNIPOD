package org.unipod.unipoderpbackend.service.operations;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;

/**
 * Makes the fixed operations departments usable. These departments are ordinary sector records,
 * but the operations modules resolve them by name, so a missing or switched-off row makes their
 * screens fail with "has not been set up yet". Every statement is idempotent so this is safe to
 * run on every start, including several replicas racing to create the same rows.
 */
@Service
public class DepartmentSetupService {
    private static final Logger log = LoggerFactory.getLogger(DepartmentSetupService.class);

    /** The department label stored on facilities; the training and booking code matches it by name. */
    private static final String FACILITY_DEPARTMENT = DepartmentCode.MULTIMEDIA.name();
    private static final List<String> ACCEPTED_NAMES =
            DepartmentSectorNames.of(DepartmentCode.MULTIMEDIA).stream().sorted().toList();

    private final JdbcTemplate jdbcTemplate;
    private final DepartmentLookup departments;
    private final Clock clock;

    public DepartmentSetupService(JdbcTemplate jdbcTemplate, DepartmentLookup departments, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.departments = departments;
        this.clock = clock;
    }

    /**
     * Ensures an active Multimedia sector and a bookable Multimedia facility exist. Existing rows are
     * left alone apart from switching a deactivated department back on, because the modules must have it.
     */
    @Transactional
    public Result ensureMultimediaDepartment(
            String name,
            String notificationEmail,
            String facilityName,
            String facilityLocation,
            int facilityCapacity) {
        Instant now = clock.instant();
        boolean reactivated = reactivateInactiveSectors(now);
        boolean createdSector = createSectorIfMissing(name, notificationEmail, now);
        boolean createdFacility = createFacilityIfMissing(facilityName, facilityLocation, facilityCapacity, now);
        return new Result(createdSector, reactivated, createdFacility);
    }

    private boolean createSectorIfMissing(String name, String notificationEmail, Instant now) {
        if (departments.anySectorId(DepartmentCode.MULTIMEDIA).isPresent()) {
            return false;
        }
        int inserted = jdbcTemplate.update(
                "INSERT INTO sectors (id, name, notification_email, active, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, TRUE, ?, ?, 0) ON CONFLICT DO NOTHING",
                UUID.randomUUID(), name.strip(), notificationEmail.strip(), timestamp(now), timestamp(now));
        if (inserted > 0) {
            log.info("Created the '{}' department sector.", name.strip());
        }
        return inserted > 0;
    }

    private boolean createFacilityIfMissing(String facilityName, String facilityLocation, int capacity, Instant now) {
        if (facilityName == null || facilityName.isBlank()
                || !departments.facilityIds(DepartmentCode.MULTIMEDIA).isEmpty()) {
            return false;
        }
        int inserted = jdbcTemplate.update(
                "INSERT INTO facilities (id, name, location, capacity, status, department, "
                        + "requires_safety_pass, created_by, created_at, updated_at, version) "
                        + "VALUES (?, ?, ?, ?, 'AVAILABLE', ?, FALSE, 'system', ?, ?, 0) ON CONFLICT DO NOTHING",
                UUID.randomUUID(), facilityName.strip(), blankToNull(facilityLocation), capacity,
                FACILITY_DEPARTMENT, timestamp(now), timestamp(now));
        if (inserted > 0) {
            log.info("Created the '{}' facility for the {} department.", facilityName.strip(), FACILITY_DEPARTMENT);
        }
        return inserted > 0;
    }

    private boolean reactivateInactiveSectors(Instant now) {
        String placeholders = ACCEPTED_NAMES.stream().map(alias -> "?").collect(Collectors.joining(","));
        Object[] arguments = new Object[ACCEPTED_NAMES.size() + 1];
        arguments[0] = timestamp(now);
        for (int index = 0; index < ACCEPTED_NAMES.size(); index++) {
            arguments[index + 1] = ACCEPTED_NAMES.get(index);
        }
        int reactivated = jdbcTemplate.update(
                "UPDATE sectors SET active = TRUE, updated_at = ? "
                        + "WHERE active = FALSE "
                        + "AND btrim(regexp_replace(lower(name), '[\\s_-]+', ' ', 'g')) IN (" + placeholders + ")",
                arguments);
        if (reactivated > 0) {
            log.warn("Reactivated the {} department sector because the operations modules require it.",
                    DepartmentCode.MULTIMEDIA);
        }
        return reactivated > 0;
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** What changed, so the startup runner can report it and tests can assert idempotency. */
    public record Result(boolean sectorCreated, boolean sectorReactivated, boolean facilityCreated) {
    }
}
