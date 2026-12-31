package com.linkpulse.tenancy.controller;

import com.linkpulse.tenancy.dto.InvitationResponse;
import com.linkpulse.tenancy.dto.InviteRequest;
import com.linkpulse.tenancy.service.InvitationService;
import com.linkpulse.tenancy.service.TenantContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** A workspace's invitations. Accepting one is in the identity module, because it can create an account. */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/invitations")
@RequiredArgsConstructor
public class InvitationController {

    private final InvitationService invitationService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_MEMBERS')")
    public InvitationResponse invite(TenantContext tenant, @Valid @RequestBody InviteRequest request) {
        return invitationService.invite(tenant, request);
    }

    @GetMapping
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_MEMBERS')")
    public List<InvitationResponse> list(TenantContext tenant) {
        return invitationService.list(tenant);
    }

    @DeleteMapping("/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_MEMBERS')")
    public void revoke(TenantContext tenant, @PathVariable UUID invitationId) {
        invitationService.revoke(tenant, invitationId);
    }
}
