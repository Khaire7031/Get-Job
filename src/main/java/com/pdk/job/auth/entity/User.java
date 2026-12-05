package com.pdk.job.auth.entity;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;

@Entity
@Table(name = "users")
public class User {
    public enum Role {
        CANDIDATE, HR, ADMIN;

        public static boolean allowsAuthentication(String role, boolean candidateOnly) {
            return CANDIDATE.name().equals(role) || (!candidateOnly && ADMIN.name().equals(role));
        }
    }
    public enum Status { PENDING_VERIFICATION, ACTIVE, DISABLED }

    @Id
    private UUID id;
    private String fullName;
    private String email;
    private String normalizedEmail;

    @JsonIgnore
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    private Role role;

    @Enumerated(EnumType.STRING)
    private Status status;

    private Instant emailVerifiedAt;
    private Instant createdAt;
    private Instant updatedAt;

    protected User() {
    }
}
