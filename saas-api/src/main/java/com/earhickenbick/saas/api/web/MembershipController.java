package com.earhickenbick.saas.api.web;

import com.earhickenbick.saas.api.dto.AuthDtos.AuthResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.AcceptInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.CreateInvitationRequest;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationCreatedResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.InvitationSummaryResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.MemberResponse;
import com.earhickenbick.saas.api.dto.TenantAdminDtos.UpdateMemberRoleRequest;
import com.earhickenbick.saas.api.service.MembershipService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class MembershipController {

    private final MembershipService service;

    public MembershipController(MembershipService service) {
        this.service = service;
    }

    @GetMapping("/members")
    public List<MemberResponse> listMembers() {
        return service.listMembers();
    }

    @PatchMapping("/members/{memberId}/role")
    public MemberResponse updateRole(
            @PathVariable UUID memberId,
            @Valid @RequestBody UpdateMemberRoleRequest body
    ) {
        return service.updateMemberRole(memberId, body);
    }

    @PostMapping("/members/{memberId}/anonymize")
    public MemberResponse anonymizeMember(@PathVariable UUID memberId) {
        return service.anonymizeMember(memberId);
    }

    @PostMapping("/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public InvitationCreatedResponse createInvitation(@Valid @RequestBody CreateInvitationRequest body) {
        return service.inviteMember(body);
    }

    @GetMapping("/invitations")
    public List<InvitationSummaryResponse> listInvitations() {
        return service.listInvitations();
    }

    @PostMapping("/invitations/accept")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse acceptInvitation(@Valid @RequestBody AcceptInvitationRequest body) {
        return service.acceptInvitation(body);
    }
}
