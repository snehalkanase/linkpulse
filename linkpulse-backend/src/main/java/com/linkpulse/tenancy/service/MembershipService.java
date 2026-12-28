package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.ForbiddenException;
import com.linkpulse.tenancy.entity.Membership;
import com.linkpulse.tenancy.entity.OrgMember;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.MembershipRepository;
import com.linkpulse.tenancy.repository.OrgMemberRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MembershipService {

    private final WorkspaceService workspaceService;
    private final OrgMemberRepository orgMemberRepository;
    private final MembershipRepository membershipRepository;
    private final WorkspaceRepository workspaceRepository;

    /** The user's role. A 403 for someone who was removed, and for everyone once the organization is deleted. */
    @Transactional(readOnly = true)
    public OrgRole requireOrgRole(UUID organizationId, UUID userId) {
        return orgMemberRepository.findActive(organizationId, userId)
                .map(OrgMember::getRole)
                .orElseThrow(() -> new ForbiddenException("You are no longer a member of this organization."));
    }

    @Transactional(readOnly = true)
    public OrgContext enterOrganization(UUID organizationId, UUID userId) {
        return new OrgContext(userId, organizationId, requireOrgRole(organizationId, userId));
    }

    /**
     * The workspaces the user can use, by name. Organization owners and admins act as ADMIN in all
     * of them, even without a membership (ADR-001).
     */
    @Transactional(readOnly = true)
    public List<WorkspaceAccess> workspacesOf(UUID organizationId, UUID userId, OrgRole orgRole) {
        if (orgRole.isAdminOfEveryWorkspace()) {
            return workspaceRepository.findByOrganizationIdOrderByName(organizationId).stream()
                    .map(workspace -> WorkspaceAccess.of(workspace, WorkspaceRole.ADMIN))
                    .toList();
        }
        return membershipRepository.findInOrganization(organizationId, userId).stream()
                .map(membership -> WorkspaceAccess.of(membership.getWorkspace(), membership.getRole()))
                .toList();
    }

    /**
     * Checks that the user may work in the workspace, and gives their role in it. A workspace that
     * doesn't exist gets the same 403 as someone else's, so that nobody can find out which ids exist.
     */
    @Transactional(readOnly = true)
    public TenantContext enterWorkspace(UUID workspaceId, UUID userId) {
        return workspaceRepository.findById(workspaceId)
                .map(workspace -> workspace.getOrganization().getId())
                .flatMap(organizationId -> roleIn(workspaceId, organizationId, userId)
                        .map(role -> new TenantContext(userId, organizationId, workspaceId, role)))
                .orElseThrow(() -> new ForbiddenException("You don't have access to this workspace."));
    }

    /** Empty for someone outside the organization, even if they still have a membership of the workspace. */
    private Optional<WorkspaceRole> roleIn(UUID workspaceId, UUID organizationId, UUID userId) {
        return orgMemberRepository.findActive(organizationId, userId)
                .flatMap(member -> member.getRole().isAdminOfEveryWorkspace()
                        ? Optional.of(WorkspaceRole.ADMIN)
                        : membershipRepository.findByWorkspaceIdAndUserId(workspaceId, userId)
                                .map(Membership::getRole));
    }

    /** Adds the user to the organization and to its default workspace. */
    @Transactional
    public void join(Organization organization, UUID userId, OrgRole orgRole, WorkspaceRole workspaceRole) {
        Workspace workspace = workspaceService.defaultWorkspaceOf(organization.getId());

        OrgMember member = new OrgMember();
        member.setOrganization(organization);
        member.setUserId(userId);
        member.setRole(orgRole);
        orgMemberRepository.save(member);

        Membership membership = new Membership();
        membership.setWorkspace(workspace);
        membership.setUserId(userId);
        membership.setRole(workspaceRole);
        membershipRepository.save(membership);
    }
}
