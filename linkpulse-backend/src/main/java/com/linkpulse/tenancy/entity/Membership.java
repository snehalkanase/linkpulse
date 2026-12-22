package com.linkpulse.tenancy.entity;

import com.linkpulse.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/** A user's role in one workspace. */
@Entity
@Table(name = "memberships", uniqueConstraints =
        @UniqueConstraint(name = "uk_memberships_workspace_user", columnNames = {"workspace_id", "user_id"}))
@Getter
@Setter
public class Membership extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "workspace_id", nullable = false)
    private Workspace workspace;

    /** An id, not a User: see {@link OrgMember}. */
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WorkspaceRole role;
}
