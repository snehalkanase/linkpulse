package com.linkpulse.tenancy.dto;

import com.linkpulse.tenancy.entity.WorkspaceRole;
import jakarta.validation.constraints.NotNull;

public record ChangeRoleRequest(@NotNull WorkspaceRole role) {
}
