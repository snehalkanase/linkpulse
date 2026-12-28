package com.linkpulse.link.controller;

import com.linkpulse.link.dto.CreateLinkRequest;
import com.linkpulse.link.dto.LinkResponse;
import com.linkpulse.link.dto.UpdateLinkRequest;
import com.linkpulse.link.service.LinkService;
import com.linkpulse.shared.web.PageResponse;
import com.linkpulse.tenancy.service.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/links")
@RequiredArgsConstructor
public class LinkController {

    /** Keeps the row offset (page * size) well inside the range a query can take. */
    private static final int MAX_PAGE = 1_000_000;

    private final LinkService linkService;

    @PostMapping
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_OWN_LINKS')")
    public ResponseEntity<LinkResponse> createLink(
            @Valid @RequestBody CreateLinkRequest request,
            TenantContext tenant) {
        LinkResponse response = linkService.createLink(request, tenant);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @GetMapping
    @PreAuthorize("@policy.allows(#tenant, 'VIEW_LINKS')")
    public ResponseEntity<PageResponse<LinkResponse>> listLinks(
            TenantContext tenant,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") @Min(0) @Max(MAX_PAGE) int page,
            @RequestParam(defaultValue = "10") @Min(1) int size) {
        PageResponse<LinkResponse> links = linkService.listLinks(tenant, search, page, size);
        return ResponseEntity.ok(links);
    }

    @GetMapping("/{id}")
    @PreAuthorize("@policy.allows(#tenant, 'VIEW_LINKS')")
    public ResponseEntity<LinkResponse> getLinkById(@PathVariable UUID id, TenantContext tenant) {
        LinkResponse response = linkService.getLinkById(id, tenant);
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{id}")
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_OWN_LINKS')")
    public ResponseEntity<LinkResponse> updateLink(@PathVariable UUID id, TenantContext tenant,
                                                   @Valid @RequestBody UpdateLinkRequest request) {
        LinkResponse response = linkService.updateLink(id, request, tenant);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{id}/toggle")
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_OWN_LINKS')")
    public ResponseEntity<LinkResponse> toggleLinkActive(@PathVariable UUID id, TenantContext tenant) {
        LinkResponse response = linkService.toggleLinkActive(id, tenant);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_OWN_LINKS')")
    public ResponseEntity<Void> deleteLink(@PathVariable UUID id, TenantContext tenant) {
        linkService.deleteLink(id, tenant);
        return ResponseEntity.noContent().build();
    }
}
