package com.linkpulse.identity.repository;

import com.linkpulse.identity.entity.UserToken;
import com.linkpulse.identity.entity.UserToken.Purpose;
import com.linkpulse.shared.persistence.BaseRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserTokenRepository extends BaseRepository<UserToken, UUID> {

    /** Only the id, so that the token can be read after its user is locked. */
    @Query("select t.user.id from UserToken t where t.tokenHash = :tokenHash and t.purpose = :purpose")
    Optional<UUID> findUserId(String tokenHash, Purpose purpose);

    Optional<UserToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("delete from UserToken t where t.user.id = :userId and t.purpose = :purpose")
    void deleteByUserIdAndPurpose(UUID userId, Purpose purpose);
}
