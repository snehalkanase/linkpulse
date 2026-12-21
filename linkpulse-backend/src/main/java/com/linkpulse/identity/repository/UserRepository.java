package com.linkpulse.identity.repository;

import com.linkpulse.identity.entity.User;
import com.linkpulse.shared.persistence.BaseRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends BaseRepository<User, UUID> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
}
