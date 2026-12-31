package com.linkpulse.tenancy.dto;

import com.linkpulse.tenancy.entity.Invitation;
import com.linkpulse.tenancy.entity.WorkspaceRole;

import java.time.Instant;
import java.util.UUID;

/** Without the token, which only the invited person may have. */
public record InvitationResponse(UUID id, String email, WorkspaceRole role, Instant createdAt, Instant expiresAt) {

    public static InvitationResponse of(Invitation invitation) {
        return new InvitationResponse(invitation.getId(), invitation.getEmail(), invitation.getRole(),
                invitation.getCreatedAt(), invitation.getExpiresAt());
    }
}
