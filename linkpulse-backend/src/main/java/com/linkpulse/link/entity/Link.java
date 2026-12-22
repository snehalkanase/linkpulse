package com.linkpulse.link.entity;

import com.linkpulse.identity.entity.User;
import com.linkpulse.shared.persistence.BaseEntity;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.Workspace;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name="links",
        uniqueConstraints = @UniqueConstraint(columnNames = "short_url")
)
@Getter
@Setter
public class Link extends BaseEntity{

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id")
    private Organization organization;

    /** The tenant this link belongs to. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workspace_id")
    private Workspace workspace;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name="domain_id")
    private Domain domain;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "original_url", nullable = false)
    private String originalUrl;

    @Column(name = "short_url", nullable = false)
    private String shortUrl;

    private String title;

    @Column(name = "is_active")
    private Boolean isActive;

    @Column(name = "expires_at")
    private Instant expiresAt;
}
