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
            return workspaceRepository.findByOrganizationIdAndDeletedAtIsNullOrderByName(organizationId).stream()
                    .map(workspace -> WorkspaceAccess.of(workspace, WorkspaceRole.ADMIN))
                    .toList();
        }
        return membershipRepository.findInOrganization(organizationId, userId).stream()
                .map(membership -> WorkspaceAccess.of(membership.getWorkspace(), membership.getRole()))
                .toList();
    }

    /** The same, in all of the user's organizations. */
    @Transactional(readOnly = true)
    public List<WorkspaceAccess> workspacesOf(UUID userId) {
        return orgMemberRepository.findAllActive(userId).stream()
                .flatMap(member -> workspacesOf(member.getOrganization().getId(), userId, member.getRole()).stream())
                .toList();
    }

    /**
     * Checks that the user may work in the workspace, and gives their role in it. A workspace that
     * doesn't exist, or was deleted, gets the same 403 as someone else's, so that nobody can find out
     * which ids exist.
     */
    @Transactional(readOnly = true)
    public TenantContext enterWorkspace(UUID workspaceId, UUID userId) {
        return workspaceRepository.findByIdAndDeletedAtIsNull(workspaceId)
                .map(workspace -> workspace.getOrganization().getId())
                .flatMap(organizationId -> orgMemberRepository.findActive(organizationId, userId)
                        .map(OrgMember::getRole)
                        .flatMap(orgRole -> roleIn(workspaceId, userId, orgRole).map(role ->
                                new TenantContext(userId, organizationId, workspaceId, role, orgRole))))
                .orElseThrow(() -> new ForbiddenException("You don't have access to this workspace."));
    }

    /** Whether someone else than the caller can already use the caller's workspace. */
    @Transactional(readOnly = true)
    public boolean canUse(TenantContext tenant, UUID userId) {
        return orgMemberRepository.findActive(tenant.organizationId(), userId)
                .flatMap(member -> roleIn(tenant.workspaceId(), userId, member.getRole()))
                .isPresent();
    }

    private Optional<WorkspaceRole> roleIn(UUID workspaceId, UUID userId, OrgRole orgRole) {
        return orgRole.isAdminOfEveryWorkspace()
                ? Optional.of(WorkspaceRole.ADMIN)
                : membershipRepository.findByWorkspaceIdAndUserId(workspaceId, userId).map(Membership::getRole);
    }

    /** Adds the user to the organization and to its default workspace. */
    @Transactional
    public void join(Organization organization, UUID userId, OrgRole orgRole, WorkspaceRole workspaceRole) {
        addToOrganization(organization, userId, orgRole);
        addToWorkspace(workspaceService.defaultWorkspaceOf(organization.getId()), userId, workspaceRole);
    }

    /**
     * Adds the user to the workspace, and to its organization if they aren't in it yet. Roles they
     * already have stay as they are.
     */
    @Transactional
    public WorkspaceAccess joinWorkspace(Workspace workspace, UUID userId, WorkspaceRole role) {
        Organization organization = workspace.getOrganization();
        OrgRole orgRole = orgMemberRepository.findActive(organization.getId(), userId)
                .map(OrgMember::getRole)
                .orElseGet(() -> addToOrganization(organization, userId, OrgRole.MEMBER));
        WorkspaceRole workspaceRole = roleIn(workspace.getId(), userId, orgRole)
                .orElseGet(() -> addToWorkspace(workspace, userId, role));
        return WorkspaceAccess.of(workspace, workspaceRole);
    }

    private OrgRole addToOrganization(Organization organization, UUID userId, OrgRole role) {
        OrgMember member = new OrgMember();
        member.setOrganization(organization);
        member.setUserId(userId);
        member.setRole(role);
        return orgMemberRepository.save(member).getRole();
    }

    private WorkspaceRole addToWorkspace(Workspace workspace, UUID userId, WorkspaceRole role) {
        Membership membership = new Membership();
        membership.setWorkspace(workspace);
        membership.setUserId(userId);
        membership.setRole(role);
        return membershipRepository.save(membership).getRole();
    }
}
