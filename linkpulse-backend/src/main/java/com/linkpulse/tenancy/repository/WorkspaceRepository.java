package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.Workspace;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkspaceRepository extends BaseRepository<Workspace, UUID> {
    Optional<Workspace> findByOrganizationIdAndSlugAndDeletedAtIsNull(UUID organizationId, String slug);

    Optional<Workspace> findByIdAndDeletedAtIsNull(UUID id);

    /** Makes other transactions that lock the same workspace wait until this one ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Workspace w where w.id = :id")
    Optional<Workspace> findAndLockById(UUID id);

    List<Workspace> findByOrganizationIdAndDeletedAtIsNullOrderByName(UUID organizationId);
}
