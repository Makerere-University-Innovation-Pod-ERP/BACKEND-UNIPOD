package org.unipod.unipoderpbackend.controller.operations;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.unipod.unipoderpbackend.dto.operations.MediaContractDocumentResponse;
import org.unipod.unipoderpbackend.dto.operations.MediaContractRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaContractStatusRequest;
import org.unipod.unipoderpbackend.dto.operations.UpdateMediaContractRequest;
import org.unipod.unipoderpbackend.service.operations.MediaContractService;

@RestController
@RequestMapping("/media/contracts")
@Validated
public class MediaContractController {
    private final MediaContractService contracts;
    public MediaContractController(MediaContractService contracts) { this.contracts = contracts; }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','FINANCE_OFFICER','MULTIMEDIA_OFFICER')")
    public List<Map<String,Object>> list() { return contracts.list(); }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','FINANCE_OFFICER','MULTIMEDIA_OFFICER')")
    public Map<String,Object> get(@PathVariable UUID id) { return contracts.get(id); }

    @GetMapping("/template")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','FINANCE_OFFICER','MULTIMEDIA_OFFICER')")
    public ResponseEntity<Resource> template() {
        Resource resource = new ClassPathResource("static/signed-contract-template.txt");
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_PLAIN)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"signed-contract-template.txt\"")
                .body(resource);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','FINANCE_OFFICER','MULTIMEDIA_OFFICER')")
    public Map<String,Object> create(@Valid @RequestBody MediaContractRequest request, Authentication auth) {
        if (Boolean.TRUE.equals(request.generate_invoices())
                && auth.getAuthorities().stream().noneMatch(authority ->
                        authority.getAuthority().equals("ROLE_ADMINISTRATOR")
                                || authority.getAuthority().equals("ROLE_FINANCE_OFFICER"))) {
            throw new AccessDeniedException("Only finance roles can generate invoices from a media contract.");
        }
        return contracts.create(request, auth.getName());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','MULTIMEDIA_OFFICER')")
    public Map<String,Object> update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateMediaContractRequest request,
            Authentication auth) {
        return contracts.update(id, request, auth.getName());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','MULTIMEDIA_OFFICER')")
    public void delete(@PathVariable UUID id, Authentication auth) { contracts.delete(id, auth.getName()); }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','MULTIMEDIA_OFFICER')")
    public Map<String,Object> transition(
            @PathVariable UUID id,
            @Valid @RequestBody MediaContractStatusRequest request,
            Authentication auth) {
        return contracts.transition(id, request, auth.getName());
    }

    @PostMapping(path = "/{id}/document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','MULTIMEDIA_OFFICER')")
    public MediaContractDocumentResponse uploadDocument(
            @PathVariable UUID id,
            @RequestParam(value = "name", required = false) @Size(max = 255) String name,
            @RequestParam("file") MultipartFile file,
            Authentication auth) {
        return contracts.uploadSignedContract(id, name, file, auth.getName());
    }

    @GetMapping("/{id}/document/file")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR','INNOVATION_COORDINATOR','DEPARTMENT_COORDINATOR','SECTOR_OFFICER','FINANCE_OFFICER','MULTIMEDIA_OFFICER')")
    public ResponseEntity<StreamingResponseBody> downloadDocument(@PathVariable UUID id) {
        MediaContractService.DownloadedContractDocument downloaded = contracts.downloadSignedContract(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        String filename = downloaded.document().getOriginalFilename();
        if (filename == null || filename.isBlank()) {
            filename = downloaded.document().getName();
        }
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8)
                .build());
        headers.set("X-Content-Type-Options", "nosniff");
        if (downloaded.document().getFileSize() != null) {
            headers.setContentLength(downloaded.document().getFileSize());
        }
        return ResponseEntity.ok()
                .headers(headers)
                .body(output -> {
                    try (var input = downloaded.content()) {
                        input.transferTo(output);
                    }
                });
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ProblemDetail> missingFilePart(MissingServletRequestPartException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "The required file part is missing.");
        problem.setTitle("Bad request");
        problem.setProperty("code", "INVALID_REQUEST");
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
