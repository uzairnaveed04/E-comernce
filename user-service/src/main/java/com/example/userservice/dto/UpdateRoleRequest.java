package com.example.userservice.dto;

import com.example.userservice.enums.RoleName;
import jakarta.validation.constraints.NotNull;

public record UpdateRoleRequest(
        @NotNull(message = "Role is required")
        RoleName role
) {
}
