package com.linkpulse.tenancy.controller;

import com.linkpulse.tenancy.dto.ChangeRoleRequest;
import com.linkpulse.tenancy.dto.MemberResponse;
import com.linkpulse.tenancy.service.MemberService;
import com.linkpulse.tenancy.service.TenantContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/members")
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;

    @GetMapping
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_MEMBERS')")
    public List<MemberResponse> list(TenantContext tenant) {
        return memberService.list(tenant);
    }

    @PatchMapping("/{userId}")
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_MEMBERS')")
    public MemberResponse changeRole(TenantContext tenant, @PathVariable UUID userId,
                                     @Valid @RequestBody ChangeRoleRequest request) {
        return memberService.changeRole(tenant, userId, request.role());
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@policy.allows(#tenant, 'MANAGE_MEMBERS')")
    public void remove(TenantContext tenant, @PathVariable UUID userId) {
        memberService.remove(tenant, userId);
    }
}
