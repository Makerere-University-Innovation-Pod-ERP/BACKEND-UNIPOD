package org.unipod.unipoderpbackend.controller.operations;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.unipod.unipoderpbackend.dto.operations.TimetableBlockRequest;
import org.unipod.unipoderpbackend.dto.operations.TimetableBlockResponse;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.repository.operations.DepartmentLookup;
import org.unipod.unipoderpbackend.service.operations.TimetableService;

@RestController
@RequestMapping("/timetable/blocks")
public class TimetableController {
    private final TimetableService timetable;
    private final DepartmentLookup departments;
    public TimetableController(TimetableService timetable, DepartmentLookup departments) {
        this.timetable = timetable;
        this.departments = departments;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR',"
            + "'RECEPTIONIST','FACT_FINDING_OFFICER','REVIEWER','SECTOR_OFFICER',"
            + "'FINANCE_OFFICER','SUBMITTER','OBSERVER','MULTIMEDIA_OFFICER')")
    public List<TimetableBlockResponse> list(
            @RequestParam(required = false) UUID facility_id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            Authentication authentication) {
        if (isMultimediaOfficer(authentication)
                && (facility_id == null
                || !departments.facilityIds(DepartmentCode.MULTIMEDIA).contains(facility_id))) {
            throw new AccessDeniedException("Timetable access is limited to Multimedia facilities.");
        }
        return timetable.list(facility_id, from, to);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR')")
    public List<TimetableBlockResponse> create(@Valid @RequestBody TimetableBlockRequest request, Authentication auth) {
        return timetable.create(request, auth.getName());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR')")
    public void delete(@PathVariable UUID id) { timetable.delete(id); }

    private static boolean isMultimediaOfficer(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_MULTIMEDIA_OFFICER"));
    }
}

