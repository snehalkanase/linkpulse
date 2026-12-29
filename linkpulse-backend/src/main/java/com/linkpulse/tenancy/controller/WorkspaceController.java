package com.linkpulse.tenancy.controller;

import com.linkpulse.tenancy.dto.CreateWorkspaceRequest;
import com.linkpulse.tenancy.dto.UpdateWorkspaceRequest;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.OrgContext;
import com.linkpulse.tenancy.service.TenantContext;
import com.linkpulse.tenancy.service.WorkspaceAccess;
import com.linkpulse.tenancy.service.WorkspaceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The workspaces of the caller's organization. {workspaceId} in the path becomes the TenantContext. */
@RestController
@RequestMapping("/api/v1/workspaces")
@RequiredArgsConstructor
public class WorkspaceController {

    private final WorkspaceService workspaceService;
    private final MembershipService membershipService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@policy.allowsInOrganization(#org, 'MANAGE')")
    public WorkspaceAccess create(OrgContext org, @Valid @RequestBody CreateWorkspaceRequest request) {
        return workspaceService.create(org, request);
    }

    /** Only the ones the caller can use. */
    @GetMapping
    @PreAuthorize("@policy.allowsInOrganization(#org, 'VIEW')")
    public List<WorkspaceAccess> list(OrgContext org) {
        return membershipService.workspacesOf(org.organizationId(), org.userId(), org.role());
    }

    @GetMapping("/{workspaceId}")
    @PreAuthorize("@policy.allows(#tenant, 'VIEW_WORKSPACE')")
    public WorkspaceAccess get(TenantContext tenant) {
        return workspaceService.get(tenant);
    }

    @PatchMapping("/{workspaceId}")
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_WORKSPACE')")
    public WorkspaceAccess update(TenantContext tenant, @Valid @RequestBody UpdateWorkspaceRequest request) {
        return workspaceService.update(tenant, request);
    }

    /** With links in it, only when force is true. */
    @DeleteMapping("/{workspaceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@policy.allows(#tenant, 'DELETE_WORKSPACE')")
    public void delete(TenantContext tenant, @RequestParam(defaultValue = "false") boolean force) {
        workspaceService.delete(tenant, force);
    }
}
