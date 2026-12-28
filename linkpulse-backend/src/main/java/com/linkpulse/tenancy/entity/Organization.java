package com.linkpulse.tenancy.entity;

import com.linkpulse.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "organizations")
@Getter
@Setter
public class Organization extends BaseEntity {

    @Column(nullable = false)
    private String name;

    @Column(name = "plan_type")
    private String planType = "FREE";

    /** Set when an owner deleted the organization. Its data stays, but nobody can use it. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    // No collections of users, keys, domains or links here: they were never read, they made
    // the modules depend on each other in a cycle, and they serialised into endless JSON.
    // Query them from their own repositories instead.

    @OneToOne(mappedBy = "organization", fetch = FetchType.LAZY)
    private Subscription subscription;
}
