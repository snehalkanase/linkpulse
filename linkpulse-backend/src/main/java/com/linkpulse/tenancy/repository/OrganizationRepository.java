package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.Organization;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface OrganizationRepository extends BaseRepository<Organization, UUID> {
    Optional<Organization> findByCode(String code);

    boolean existsByCode(String code);
}
