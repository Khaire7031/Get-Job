package com.pdk.job.auth.dto;

import java.util.UUID;

public record AuthenticatedUser(UUID id, String fullName, String email, String role, boolean emailVerified) {
}
