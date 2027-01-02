package com.linkpulse.identity.repository;

import com.linkpulse.identity.entity.User;
import com.linkpulse.shared.persistence.BaseRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends BaseRepository<User, UUID> {
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);

    /** Makes other transactions that lock the same user wait until this one ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findAndLockById(UUID id);

    /** The same lock, with the latest password hash even if the user was already loaded. */
    @Query(value = "select password_hash from users where id = :id for no key update", nativeQuery = true)
    String findAndLockPasswordHash(UUID id);
}
