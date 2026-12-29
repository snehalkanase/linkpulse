package com.linkpulse.tenancy.entity;

import com.linkpulse.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** The tenant boundary: product data belongs to a workspace, not to the organization (ADR-001). */
@Entity
@Table(name = "workspaces")
@Getter
@Setter
public class Workspace extends BaseEntity {

    public static final String DEFAULT_NAME = "Default";
    public static final String DEFAULT_SLUG = "default";

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(nullable = false)
    private String name;

    /** Unique among the organization's workspaces, not counting deleted ones (V8.2). */
    @Column(nullable = false, length = 63)
    private String slug;

    /** Set when the workspace was deleted. Its data stays, but nobody can use it. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** The workspace every organization starts with; V4 creates the same one for older organizations. */
    public static Workspace defaultFor(Organization organization) {
        Workspace workspace = new Workspace();
        workspace.setOrganization(organization);
        workspace.setName(DEFAULT_NAME);
        workspace.setSlug(DEFAULT_SLUG);
        return workspace;
    }
}
