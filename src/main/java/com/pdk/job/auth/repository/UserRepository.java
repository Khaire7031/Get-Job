package com.pdk.job.auth.repository;

import java.util.UUID;

import com.pdk.job.auth.entity.User;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {
    @Modifying
    @Query(value = """
            INSERT INTO users (id, full_name, email, normalized_email, password_hash, role, status)
            VALUES (:id, :name, :email, :normalizedEmail, :hash, 'CANDIDATE', 'PENDING_VERIFICATION')
            ON CONFLICT ON CONSTRAINT uq_users_normalized_email DO NOTHING
            """, nativeQuery = true)
    int insertCandidate(@Param("id") UUID id, @Param("name") String name, @Param("email") String email,
            @Param("normalizedEmail") String normalizedEmail, @Param("hash") String hash);
}
