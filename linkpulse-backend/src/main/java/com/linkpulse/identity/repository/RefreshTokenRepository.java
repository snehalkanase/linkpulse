package com.linkpulse.identity.repository;

import com.linkpulse.identity.entity.RefreshToken;
import com.linkpulse.shared.persistence.BaseRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends BaseRepository<RefreshToken, UUID> {
}
