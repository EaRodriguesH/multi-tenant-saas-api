package com.earhickenbick.saas.api.web;

import com.earhickenbick.saas.api.dto.ProjectDtos.PageResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AuditLogResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.ChangePlanRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.PlanUsageResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.TenantExportResponse;
import com.earhickenbick.saas.api.service.AuditService;
import com.earhickenbick.saas.api.service.TenantAdminService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenant")
public class TenantAdminController {

    private final TenantAdminService adminService;
    private final AuditService auditService;

    public TenantAdminController(TenantAdminService adminService, AuditService auditService) {
        this.adminService = adminService;
        this.auditService = auditService;
    }

    @GetMapping("/plan")
    public PlanUsageResponse getPlan() {
        return adminService.getPlanUsage();
    }

    @PutMapping("/plan")
    public PlanUsageResponse changePlan(@Valid @RequestBody ChangePlanRequest body) {
        return adminService.changePlan(body);
    }

    @GetMapping("/audit-logs")
    public PageResponse<AuditLogResponse> listAuditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String action
    ) {
        return auditService.listAuditLogs(page, size, action);
    }

    @PostMapping("/export")
    public TenantExportResponse exportData() {
        return adminService.exportTenantData();
    }
}
