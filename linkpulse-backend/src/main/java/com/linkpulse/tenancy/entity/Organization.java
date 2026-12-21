package com.linkpulse.tenancy.entity;

import com.linkpulse.shared.persistence.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;


@Entity
@Table(name = "organizations", uniqueConstraints = @UniqueConstraint(name = "uk_organization_code", columnNames = "code"))
@Getter
@Setter
public class Organization extends BaseEntity {

    @Column(nullable = false, unique = true, length = 50)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "plan_type")
    private String planType;

    // No collections of users, keys, domains or links here: they were never read, they made
    // the modules depend on each other in a cycle, and they serialised into endless JSON.
    // Query them from their own repositories instead.

    @OneToOne(mappedBy = "organization", fetch = FetchType.LAZY)
    private Subscription subscription;
}
