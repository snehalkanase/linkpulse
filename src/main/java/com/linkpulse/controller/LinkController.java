package com.linkpulse.controller;

import com.linkpulse.dto.CreateLinkRequest;
import com.linkpulse.dto.LinkResponse;
import com.linkpulse.dto.UpdateLinkRequest;
import com.linkpulse.service.LinkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/links")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class LinkController {

    private final LinkService linkService;

    @PostMapping
    public ResponseEntity<LinkResponse> createLink(
            @Valid @RequestBody CreateLinkRequest request,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) UUID orgId) {
        LinkResponse response = linkService.createLink(request, userId, orgId);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @GetMapping
    public ResponseEntity<Page<LinkResponse>> listLinks(
            @RequestParam(required = false) UUID orgId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        Page<LinkResponse> links = linkService.listOrganizationLinks(orgId, search, page, size);
        return ResponseEntity.ok(links);
    }

    @GetMapping("/{id}")
    public ResponseEntity<LinkResponse> getLinkById(@PathVariable UUID id) {
        LinkResponse response = linkService.getLinkById(id);
        return ResponseEntity.ok(response);
    }

    @PutMapping("/{id}")
    public ResponseEntity<LinkResponse> updateLink(@PathVariable UUID id, @Valid @RequestBody UpdateLinkRequest request) {
        LinkResponse response = linkService.updateLink(id, request);
        return ResponseEntity.ok(response);
    }

    @PatchMapping("/{id}/toggle")
    public ResponseEntity<LinkResponse> toggleLinkActive(@PathVariable UUID id) {
        LinkResponse response = linkService.toggleLinkActive(id);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteLink(@PathVariable UUID id) {
        linkService.deleteLink(id);
        return ResponseEntity.noContent().build();
    }
}
