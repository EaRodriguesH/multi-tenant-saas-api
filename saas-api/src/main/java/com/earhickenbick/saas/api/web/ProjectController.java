package com.earhickenbick.saas.api.web;

import com.earhickenbick.saas.api.dto.ProjectDtos.CreateProjectRequest;
import com.earhickenbick.saas.api.dto.ProjectDtos.PageResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.ProjectResponse;
import com.earhickenbick.saas.api.dto.ProjectDtos.UpdateProjectRequest;
import com.earhickenbick.saas.api.service.ProjectService;
import com.earhickenbick.saas.core.exception.SaasExceptions.ValidationDomainException;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    private final ProjectService service;

    public ProjectController(ProjectService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ProjectResponse> create(@Valid @RequestBody CreateProjectRequest body) {
        ProjectResponse created = service.createProject(body);
        return ResponseEntity.status(HttpStatus.CREATED)
                .eTag(String.valueOf(created.version()))
                .body(created);
    }

    @GetMapping
    public PageResponse<ProjectResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(defaultValue = "false") boolean includeDeleted,
            @RequestParam(required = false) String search
    ) {
        return service.listProjects(page, size, sortBy, direction, includeDeleted, search);
    }

    @GetMapping("/{projectId}")
    public ResponseEntity<ProjectResponse> getOne(@PathVariable UUID projectId) {
        ProjectResponse found = service.getProject(projectId);
        return ResponseEntity.ok()
                .eTag(String.valueOf(found.version()))
                .body(found);
    }

    @PutMapping("/{projectId}")
    public ResponseEntity<ProjectResponse> update(
            @PathVariable UUID projectId,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody UpdateProjectRequest body
    ) {
        Long versionHeader = parseIfMatch(ifMatch);
        ProjectResponse updated = service.updateProject(projectId, body, versionHeader);
        return ResponseEntity.ok()
                .eTag(String.valueOf(updated.version()))
                .body(updated);
    }

    @DeleteMapping("/{projectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID projectId) {
        service.softDeleteProject(projectId);
    }

    private static Long parseIfMatch(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("W/")) {
            cleaned = cleaned.substring(2).trim();
        }
        if (cleaned.startsWith("\"") && cleaned.endsWith("\"") && cleaned.length() >= 2) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }
        try {
            return Long.parseLong(cleaned);
        } catch (NumberFormatException ex) {
            throw new ValidationDomainException("Invalid If-Match version header: " + raw);
        }
    }
}
