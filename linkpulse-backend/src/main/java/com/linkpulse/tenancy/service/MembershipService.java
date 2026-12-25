package com.linkpulse.tenancy.service;

import com.linkpulse.tenancy.entity.Membership;
import com.linkpulse.tenancy.entity.OrgMember;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.Workspace;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.MembershipRepository;
import com.linkpulse.tenancy.repository.OrgMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MembershipService {

    private final WorkspaceService workspaceService;
    private final OrgMemberRepository orgMemberRepository;
    private final MembershipRepository membershipRepository;

    /** The user's role in the organization, or empty if they are not (or no longer) a member. */
    @Transactional(readOnly = true)
    public Optional<OrgRole> orgRoleOf(UUID organizationId, UUID userId) {
        return orgMemberRepository.findByOrganizationIdAndUserId(organizationId, userId).map(OrgMember::getRole);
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
