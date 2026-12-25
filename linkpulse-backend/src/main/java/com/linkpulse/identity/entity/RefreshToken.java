package com.linkpulse.identity.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** Keeps a user logged in (ADR-002). Not a BaseEntity, because the table has no updated_at. */
@Entity
@Table(name = "refresh_tokens")
@Getter
@Setter
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    /** The login this token descends from; also the "sid" claim of its access tokens. */
    @Column(name = "family_id", nullable = false, updatable = false)
    private UUID familyId;

    /** SHA-256 in hex. The token itself is never stored. */
    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    /** Set when the token was replaced or its session was ended. Using it after that is a sign of theft. */
    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** The id of the token that took this one's place. */
    @Column(name = "replaced_by")
    private UUID replacedBy;

    @Column(name = "user_agent", updatable = false)
    private String userAgent;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
