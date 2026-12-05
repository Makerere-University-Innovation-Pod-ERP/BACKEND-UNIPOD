package org.unipod.unipoderpbackend.controller.equipment;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.equipment.CreateEquipmentRequest;
import org.unipod.unipoderpbackend.dto.equipment.EquipmentResponse;
import org.unipod.unipoderpbackend.dto.equipment.EquipmentFaultResponse;
import org.unipod.unipoderpbackend.dto.equipment.MarkEquipmentWorkingRequest;
import org.unipod.unipoderpbackend.dto.equipment.ReportEquipmentFaultRequest;
import org.unipod.unipoderpbackend.dto.equipment.UpdateEquipmentRepairRequest;
import org.unipod.unipoderpbackend.dto.equipment.UpdateEquipmentRequest;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.security.CurrentActor;
import org.unipod.unipoderpbackend.service.equipment.EquipmentService;

/** The multimedia equipment register. The frontend names this module "operations" (`services/equipment.js`). */
@RestController
@RequestMapping("/operations/equipment")
@Validated
public class MultimediaEquipmentController {
    private static final DepartmentCode DEPARTMENT = DepartmentCode.MULTIMEDIA;

    private final EquipmentService equipment;
    private final CurrentActor currentActor;

    public MultimediaEquipmentController(EquipmentService equipment, CurrentActor currentActor) {
        this.equipment = equipment;
        this.currentActor = currentActor;
    }

    @GetMapping
    @PreAuthorize(EquipmentRoles.READ)
    public List<EquipmentResponse> list() {
        return equipment.list(DEPARTMENT).stream().map(EquipmentResponse::from).toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize(EquipmentRoles.READ)
    public EquipmentResponse get(@PathVariable UUID id) {
        return EquipmentResponse.from(equipment.get(DEPARTMENT, id));
    }

    @GetMapping("/{id}/faults")
    @PreAuthorize(EquipmentRoles.READ)
    public List<EquipmentFaultResponse> faultHistory(@PathVariable UUID id, Authentication authentication) {
        return equipment.faultHistory(currentActor.from(authentication), DEPARTMENT, id);
    }

    @PatchMapping("/faults/{faultId}")
    @PreAuthorize(EquipmentRoles.MANAGE)
    public EquipmentFaultResponse updateRepair(
            @PathVariable UUID faultId,
            @Valid @RequestBody UpdateEquipmentRepairRequest request,
            Authentication authentication) {
        return equipment.updateRepair(currentActor.from(authentication), DEPARTMENT, faultId, request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(EquipmentRoles.MANAGE)
    public EquipmentResponse register(@Valid @RequestBody CreateEquipmentRequest request, Authentication authentication) {
        return EquipmentResponse.from(equipment.register(currentActor.from(authentication), DEPARTMENT, request));
    }

    @PutMapping("/{id}")
    @PreAuthorize(EquipmentRoles.MANAGE)
    public EquipmentResponse update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateEquipmentRequest request,
            Authentication authentication) {
        return EquipmentResponse.from(
                equipment.update(currentActor.from(authentication), DEPARTMENT, id, request));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(EquipmentRoles.MANAGE)
    public void delete(@PathVariable UUID id, Authentication authentication) {
        equipment.delete(currentActor.from(authentication), DEPARTMENT, id);
    }

    @PostMapping("/{id}/mark-working")
    @PreAuthorize(EquipmentRoles.MANAGE)
    public EquipmentResponse markWorking(@PathVariable UUID id, @Valid @RequestBody(required = false) MarkEquipmentWorkingRequest request,
                          Authentication authentication) {
        return EquipmentResponse.from(equipment.markWorking(currentActor.from(authentication), DEPARTMENT, id,
                request == null ? null : request.note()));
    }

    @PostMapping("/report-fault")
    @PreAuthorize(EquipmentRoles.REPORT)
    public EquipmentResponse reportFault(@Valid @RequestBody ReportEquipmentFaultRequest request,
                                         Authentication authentication) {
        return EquipmentResponse.from(equipment.reportFault(currentActor.from(authentication), DEPARTMENT,
                request.equipmentId(), request.description()));
    }
}
