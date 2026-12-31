package com.linkpulse.tenancy.repository;

import com.linkpulse.shared.persistence.BaseRepository;
import com.linkpulse.tenancy.entity.Invitation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface InvitationRepository extends BaseRepository<Invitation, UUID> {

    List<Invitation> findByWorkspaceIdAndAcceptedAtIsNullOrderByCreatedAtDesc(UUID workspaceId);

    @Modifying
    @Query("delete from Invitation i where i.workspace.id = :workspaceId and i.email = :email and i.acceptedAt is null")
    void deleteOpenByEmail(UUID workspaceId, String email);

    /** @return how many were deleted: 0 if the workspace has no open invitation with this id */
    @Modifying
    @Query("delete from Invitation i where i.workspace.id = :workspaceId and i.id = :id and i.acceptedAt is null")
    int deleteOpenById(UUID workspaceId, UUID id);

    /** Makes other transactions that use the same invitation wait until this one ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Invitation i where i.tokenHash = :tokenHash")
    Optional<Invitation> findAndLockByTokenHash(String tokenHash);
}
