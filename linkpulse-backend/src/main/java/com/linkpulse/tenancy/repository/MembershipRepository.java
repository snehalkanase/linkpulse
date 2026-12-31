package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.Membership;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface MembershipRepository extends BaseRepository<Membership, UUID> {

    Optional<Membership> findByWorkspaceIdAndUserId(UUID workspaceId, UUID userId);

    /** With their workspaces, in one query. Not the ones that were deleted. */
    @Query("""
            select m from Membership m join fetch m.workspace w
            where w.organization.id = :organizationId and m.userId = :userId and w.deletedAt is null
            order by w.name""")
    List<Membership> findInOrganization(UUID organizationId, UUID userId);

    /** Everyone who can use the workspace: its members, and the organization's owners and admins. */
    @Query("""
            select new com.linkpulse.tenancy.repository.WorkspaceMember(o.userId, o.role, m.role)
              from OrgMember o left join Membership m on m.userId = o.userId and m.workspace.id = :workspaceId
             where o.organization.id = :organizationId and (m.id is not null or o.role in (OWNER, ADMIN))""")
    List<WorkspaceMember> findWorkspaceMembers(UUID organizationId, UUID workspaceId);
}
