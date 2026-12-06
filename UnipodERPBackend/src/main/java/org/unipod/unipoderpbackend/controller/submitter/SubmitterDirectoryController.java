package org.unipod.unipoderpbackend.controller.submitter;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.submitter.SubmitterSummary;
import org.unipod.unipoderpbackend.service.submitter.SubmitterDirectoryService;

/** Staff-facing submitter picker used by the training, mentorship and podcast screens. */
@RestController
@RequestMapping("/operations/submitters")
public class SubmitterDirectoryController {
    private final SubmitterDirectoryService directory;

    public SubmitterDirectoryController(SubmitterDirectoryService directory) {
        this.directory = directory;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'DEPARTMENT_COORDINATOR', 'MULTIMEDIA_OFFICER', 'RECEPTIONIST')")
    public List<SubmitterSummary> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit) {
        return directory.search(q, limit);
    }
}
