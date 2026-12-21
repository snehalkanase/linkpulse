package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.Subscription;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface SubscriptionRepository extends BaseRepository<Subscription, UUID> {
    Optional<Subscription> findByOrganizationId(UUID organizationId);
}
