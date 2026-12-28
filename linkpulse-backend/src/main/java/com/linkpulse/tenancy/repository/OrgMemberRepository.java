package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.OrgMember;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrgMemberRepository extends BaseRepository<OrgMember, UUID> {
    /** Empty if the user is not a member, or if the organization was deleted. */
    @Query("""
            select m from OrgMember m
             where m.organization.id = :organizationId and m.userId = :userId
               and m.organization.deletedAt is null""")
    Optional<OrgMember> findActive(UUID organizationId, UUID userId);
}
