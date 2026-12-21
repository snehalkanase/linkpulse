package com.linkpulse.tenancy.controller;

import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.OrganizationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/organizations")
public class OrganizationController {

    private final OrganizationService organizationService;

    public OrganizationController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    // Create a new organization
    @PostMapping
    public ResponseEntity<Organization> createOrganization(
            @RequestBody Organization organization) {

        Organization savedOrganization =
                organizationService.createOrganization(organization);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(savedOrganization);
    }

    // Get all organizations
    @GetMapping
    public ResponseEntity<List<Organization>> getAllOrganizations() {
        return ResponseEntity.ok(
                organizationService.getAllOrganizations()
        );
    }
}