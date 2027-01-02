package com.linkpulse.identity.entity;

import com.linkpulse.shared.persistence.BaseEntity;
import com.linkpulse.tenancy.entity.Organization;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;


@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(columnNames = "email")
})
@DynamicUpdate // Saves only what changed, or saving something else could bring back a password that was just replaced.
@Getter
@Setter
public class User extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id")
    private Organization organization;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    /** Whether they confirmed their email address. Until then they can't create links. */
    @Column(name = "is_verified", nullable = false)
    private boolean isVerified;
}
