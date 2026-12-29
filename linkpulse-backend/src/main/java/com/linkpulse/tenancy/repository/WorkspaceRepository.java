package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.Workspace;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkspaceRepository extends BaseRepository<Workspace, UUID> {
    Optional<Workspace> findByOrganizationIdAndSlugAndDeletedAtIsNull(UUID organizationId, String slug);

    Optional<Workspace> findByIdAndDeletedAtIsNull(UUID id);

    List<Workspace> findByOrganizationIdAndDeletedAtIsNullOrderByName(UUID organizationId);
}
