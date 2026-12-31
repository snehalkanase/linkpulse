package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.shared.exception.NotFoundException;
import com.linkpulse.tenancy.dto.MemberResponse;
import com.linkpulse.tenancy.entity.Membership;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.MembershipRepository;
import com.linkpulse.tenancy.repository.WorkspaceMember;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import com.linkpulse.tenancy.service.UserDirectory.Account;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Who is in a workspace. People join by accepting an invitation, see {@link InvitationService}. */
@Service
@RequiredArgsConstructor
public class MemberService {

    private final MembershipRepository membershipRepository;
    private final WorkspaceRepository workspaceRepository;
    private final UserDirectory userDirectory;

    /** Everyone who can use the workspace, by name. */
    @Transactional(readOnly = true)
    public List<MemberResponse> list(TenantContext tenant) {
        List<WorkspaceMember> members = membersOf(tenant);
        Map<UUID, Account> accounts = userDirectory
                .findAccounts(members.stream().map(WorkspaceMember::userId).toList()).stream()
                .collect(Collectors.toMap(Account::id, Function.identity()));
        return members.stream()
                .map(member -> response(member, member.role(), accounts.get(member.userId())))
                .sorted(Comparator.comparing(MemberResponse::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(MemberResponse::email))
                .toList();
    }

    @Transactional
    public MemberResponse changeRole(TenantContext tenant, UUID userId, WorkspaceRole role) {
        List<WorkspaceMember> members = lockAndGetMembers(tenant);
        WorkspaceMember member = requireChangeable(members, userId);
        if (role != WorkspaceRole.ADMIN) {
            requireAnotherAdmin(members, userId);
        }
        membershipOf(tenant, userId).setRole(role);
        return response(member, role, userDirectory.findAccounts(List.of(userId)).get(0));
    }

    /**
     * Ends the user's access to this workspace. Their links stay, and so do their account, their
     * place in the organization and their other workspaces.
     */
    @Transactional
    public void remove(TenantContext tenant, UUID userId) {
        List<WorkspaceMember> members = lockAndGetMembers(tenant);
        requireChangeable(members, userId);
        requireAnotherAdmin(members, userId);
        membershipRepository.delete(membershipOf(tenant, userId));
    }

    /** One change at a time, or the last two admins could remove each other at the same moment. */
    private List<WorkspaceMember> lockAndGetMembers(TenantContext tenant) {
        workspaceRepository.findAndLockById(tenant.workspaceId());
        return membersOf(tenant);
    }

    private List<WorkspaceMember> membersOf(TenantContext tenant) {
        return membershipRepository.findWorkspaceMembers(tenant.organizationId(), tenant.workspaceId());
    }

    private static WorkspaceMember requireChangeable(List<WorkspaceMember> members, UUID userId) {
        WorkspaceMember member = members.stream().filter(candidate -> candidate.userId().equals(userId)).findFirst()
                .orElseThrow(() -> new NotFoundException("Member not found."));
        if (member.orgRole().isAdminOfEveryWorkspace()) {
            throw new ConflictException("Owners and admins of the organization can use all of its workspaces."
                    + " That can't be changed for one workspace.");
        }
        return member;
    }

    /** Owners and admins of the organization count too, because they can manage every workspace. */
    private static void requireAnotherAdmin(List<WorkspaceMember> members, UUID userId) {
        if (members.stream().noneMatch(member ->
                member.role() == WorkspaceRole.ADMIN && !member.userId().equals(userId))) {
            throw new ConflictException("A workspace needs at least one admin. Make someone else an admin first.");
        }
    }

    private Membership membershipOf(TenantContext tenant, UUID userId) {
        return membershipRepository.findByWorkspaceIdAndUserId(tenant.workspaceId(), userId).orElseThrow();
    }

    private static MemberResponse response(WorkspaceMember member, WorkspaceRole role, Account account) {
        return new MemberResponse(member.userId(), account.name(), account.email(), role, member.orgRole());
    }
}
