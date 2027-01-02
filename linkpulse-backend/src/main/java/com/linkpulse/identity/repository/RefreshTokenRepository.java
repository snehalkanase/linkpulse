package com.linkpulse.identity.repository;

import com.linkpulse.identity.entity.RefreshToken;
import com.linkpulse.shared.persistence.BaseRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends BaseRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Query("select t.user.id from RefreshToken t where t.tokenHash = :tokenHash")
    Optional<UUID> findUserIdByTokenHash(String tokenHash);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
    void revokeFamily(UUID familyId, Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now where t.user.id = :userId and t.revokedAt is null")
    void revokeAllOfUser(UUID userId, Instant now);

    @Modifying
    @Query("update RefreshToken t set t.revokedAt = :now"
            + " where t.user.id = :userId and t.familyId <> :familyId and t.revokedAt is null")
    void revokeOtherFamilies(UUID userId, UUID familyId, Instant now);
}
