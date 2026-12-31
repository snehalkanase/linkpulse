package com.linkpulse.tenancy.service;

import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.shared.exception.GoneException;
import com.linkpulse.shared.exception.NotFoundException;
import com.linkpulse.shared.mail.Mailer;
import com.linkpulse.shared.security.SecretToken;
import com.linkpulse.tenancy.dto.InvitationResponse;
import com.linkpulse.tenancy.dto.InviteRequest;
import com.linkpulse.tenancy.entity.Invitation;
import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.repository.InvitationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Invitations to join a workspace (ADR-001). The link in the email is the only copy of the token. */
@Service
@RequiredArgsConstructor
public class InvitationService {

    public static final Duration LIFETIME = Duration.ofDays(7);

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC);

    private final InvitationRepository invitationRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceService workspaceService;
    private final MembershipService membershipService;
    private final UserDirectory userDirectory;
    private final Mailer mailer;
    private final AppProperties appProperties;
    private final TransactionTemplate transaction;

    /**
     * Replaces an open invitation for the same person. If the email can't be sent, the admin gets
     * an error and can simply invite the person again.
     *
     * <p>Not @Transactional: the email is sent after the invitation was saved, see {@link Mailer}.
     */
    public InvitationResponse invite(TenantContext tenant, InviteRequest request) {
        WorkspaceAccess workspace = workspaceService.get(tenant);
        String token = SecretToken.generate();
        Invitation invitation = transaction.execute(status -> save(tenant, request, token));

        mailer.send(invitation.getEmail(), "You're invited to join " + workspace.organizationName() + " on Linkpulse",
                """
                You're invited to the workspace "%s" of %s on Linkpulse.

                Accept the invitation:
                %s/invitations/%s

                The link works once, until %s. If you didn't expect this email, you can ignore it.
                """.formatted(workspace.name(), workspace.organizationName(), appProperties.baseUrl(), token,
                        DATE.format(invitation.getExpiresAt())));
        return InvitationResponse.of(invitation);
    }

    private Invitation save(TenantContext tenant, InviteRequest request, String token) {
        String email = request.email().toLowerCase(Locale.ROOT);
        if (userDirectory.findIdByEmail(email).filter(userId -> membershipService.canUse(tenant, userId)).isPresent()) {
            throw new ConflictException(email + " can already use this workspace.");
        }
        invitationRepository.deleteOpenByEmail(tenant.workspaceId(), email);

        Invitation invitation = new Invitation();
        invitation.setWorkspace(workspaceRepository.getReferenceById(tenant.workspaceId()));
        invitation.setEmail(email);
        invitation.setRole(request.role());
        invitation.setTokenHash(SecretToken.hash(token));
        invitation.setInvitedBy(tenant.userId());
        invitation.setExpiresAt(Instant.now().plus(LIFETIME));
        return invitationRepository.save(invitation);
    }

    /** The ones nobody accepted yet, newest first. Expired ones too, so that they can be sent again. */
    @Transactional(readOnly = true)
    public List<InvitationResponse> list(TenantContext tenant) {
        return invitationRepository.findByWorkspaceIdAndAcceptedAtIsNullOrderByCreatedAtDesc(tenant.workspaceId())
                .stream().map(InvitationResponse::of).toList();
    }

    @Transactional
    public void revoke(TenantContext tenant, UUID invitationId) {
        if (invitationRepository.deleteOpenById(tenant.workspaceId(), invitationId) == 0) {
            throw new NotFoundException("Invitation not found.");
        }
    }

    /** Finds the invitation behind a link, and keeps others from using it until the transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Invitation requireOpen(String token) {
        Invitation invitation = invitationRepository.findAndLockByTokenHash(SecretToken.hash(token))
                .filter(found -> isActive(found.getWorkspace()))
                .orElseThrow(() -> new NotFoundException(
                        "This invitation doesn't exist. It may have been revoked or replaced by a newer one."));
        if (invitation.getAcceptedAt() != null) {
            throw new GoneException("This invitation was already accepted.");
        }
        if (!Instant.now().isBefore(invitation.getExpiresAt())) {
            throw new GoneException("This invitation has expired. Ask for a new one.");
        }
        return invitation;
    }

    /** The caller has checked that the invitation is for this user. */
    @Transactional(propagation = Propagation.MANDATORY)
    public WorkspaceAccess accept(Invitation invitation, UUID userId) {
        invitation.setAcceptedAt(Instant.now());
        return membershipService.joinWorkspace(invitation.getWorkspace(), userId, invitation.getRole());
    }

    private static boolean isActive(Workspace workspace) {
        return workspace.getDeletedAt() == null && workspace.getOrganization().getDeletedAt() == null;
    }
}
