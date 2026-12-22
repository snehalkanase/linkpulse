package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.Workspace;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface WorkspaceRepository extends BaseRepository<Workspace, UUID> {
}
