package com.linkpulse.tenancy.service;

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

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MembershipService {

    private final WorkspaceRepository workspaceRepository;
    private final OrgMemberRepository orgMemberRepository;
    private final MembershipRepository membershipRepository;

    /** Adds the user to the organization and to its default workspace. */
    @Transactional
    public void join(Organization organization, UUID userId, OrgRole orgRole, WorkspaceRole workspaceRole) {
        Workspace workspace = workspaceRepository
                .findByOrganizationIdAndSlug(organization.getId(), Workspace.DEFAULT_SLUG)
                .orElseThrow(() -> new IllegalStateException(
                        "Organization " + organization.getId() + " has no default workspace"));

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
