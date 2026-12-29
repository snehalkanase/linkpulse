package com.linkpulse.link.repository;

import com.linkpulse.link.entity.Link;
import com.linkpulse.shared.persistence.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface LinkRepository extends BaseRepository<Link, UUID> {
    /** Instead of findById, which would also find other tenants' links (ADR-001). */
    Optional<Link> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    /** Across all workspaces, for the public redirect. */
    @EntityGraph(attributePaths = {"organization", "workspace"})
    Optional<Link> findByShortUrl(String shortUrl);

    boolean existsByShortUrl(String shortUrl);

    Page<Link> findByCreatedById(UUID userId, Pageable pageable);

    long countByWorkspaceId(UUID workspaceId);

    Page<Link> findByWorkspaceId(UUID workspaceId, Pageable pageable);

    @Query("SELECT l FROM Link l WHERE l.workspace.id = :workspaceId AND (:search IS NULL OR LOWER(l.originalUrl) LIKE LOWER(CONCAT('%', :search, '%')) OR LOWER(l.title) LIKE LOWER(CONCAT('%', :search, '%')) OR LOWER(l.shortUrl) LIKE LOWER(CONCAT('%', :search, '%')))")
    Page<Link> searchInWorkspace(@Param("workspaceId") UUID workspaceId, @Param("search") String search, Pageable pageable);
}
