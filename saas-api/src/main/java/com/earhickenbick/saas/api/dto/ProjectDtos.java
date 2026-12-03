package com.earhickenbick.saas.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ProjectDtos {

    private ProjectDtos() {
    }

    public record CreateProjectRequest(
            @NotBlank @Size(min = 2, max = 40)
            @Pattern(regexp = "^[A-Z0-9][A-Z0-9_-]{1,39}$", message = "code must be uppercase alphanumeric with hyphens or underscores")
            String code,
            @NotBlank @Size(min = 2, max = 120)
            String name,
            @Size(max = 500)
            String description
    ) {
    }

    public record UpdateProjectRequest(
            @NotBlank @Size(min = 2, max = 120)
            String name,
            @Size(max = 500)
            String description,
            Long expectedVersion
    ) {
    }

    public record ProjectResponse(
            UUID id,
            UUID tenantId,
            String code,
            String name,
            String description,
            Instant deletedAt,
            UUID createdBy,
            Instant createdAt,
            Instant updatedAt,
            long version
    ) {
    }

    public record PageResponse<T>(
            List<T> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }
}
