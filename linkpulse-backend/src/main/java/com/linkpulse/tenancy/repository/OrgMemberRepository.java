package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.OrgMember;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrgMemberRepository extends BaseRepository<OrgMember, UUID> {
    Optional<OrgMember> findByOrganizationIdAndUserId(UUID organizationId, UUID userId);
}
