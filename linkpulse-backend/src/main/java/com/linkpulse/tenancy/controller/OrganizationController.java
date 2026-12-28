package com.linkpulse.tenancy.controller;

import com.linkpulse.tenancy.dto.OrganizationResponse;
import com.linkpulse.tenancy.dto.RenameOrganizationRequest;
import com.linkpulse.tenancy.service.OrgContext;
import com.linkpulse.tenancy.service.OrganizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own organization. Signing up creates it, see AuthController. */
@RestController
@RequestMapping("/api/v1/orgs/current")
@RequiredArgsConstructor
public class OrganizationController {

    private final OrganizationService organizationService;

    @GetMapping
    @PreAuthorize("@policy.allowsInOrganization(#org, 'VIEW')")
    public OrganizationResponse get(OrgContext org) {
        return organizationService.get(org);
    }

    @PatchMapping
    @PreAuthorize("@policy.allowsInOrganization(#org, 'MANAGE')")
    public OrganizationResponse rename(OrgContext org, @Valid @RequestBody RenameOrganizationRequest request) {
        return organizationService.rename(org, request.name());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@policy.allowsInOrganization(#org, 'DELETE')")
    public void delete(OrgContext org) {
        organizationService.delete(org);
    }
}
