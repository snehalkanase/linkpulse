package com.linkpulse.tenancy.entity;

import com.linkpulse.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Entity
@Table(name = "org_members", uniqueConstraints =
        @UniqueConstraint(name = "uk_org_members_org_user", columnNames = {"organization_id", "user_id"}))
@Getter
@Setter
public class OrgMember extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    /** An id, not a User: the identity module depends on tenancy, so tenancy can't depend on it. */
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrgRole role;
}
