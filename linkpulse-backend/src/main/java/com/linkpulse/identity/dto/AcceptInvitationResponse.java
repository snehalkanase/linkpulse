package com.linkpulse.identity.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.tenancy.service.WorkspaceAccess;

/** @param session only for a new account, which is logged in at once */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AcceptInvitationResponse(WorkspaceAccess workspace, AuthResponse session) {
}
