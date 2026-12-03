package com.pdk.job.profile;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
@Profile("development & !production & !staging")
public class ProfileStore {
    private static final TypeReference<List<String>> TEXT_LIST = new TypeReference<>() {};
    private final JdbcClient db;
    private final JsonMapper json;

    public ProfileStore(JdbcClient db, JsonMapper json) {
        this.db = db;
        this.json = json;
    }

    public record Saved(UUID id, OffsetDateTime createdAt, OffsetDateTime updatedAt, long version, ProfileFields fields) {}

    public Optional<Saved> find(UUID userId) {
        return db.sql("SELECT * FROM candidate_profiles WHERE user_id = :user")
                .param("user", userId).query(this::read).optional();
    }

    public Optional<Saved> create(UUID userId, ProfileFields fields) {
        return bind(db.sql("""
                INSERT INTO candidate_profiles (
                    id, user_id, phone, current_location, highest_qualification, degree, institution,
                    graduation_year, experience_level, total_experience_months, current_company,
                    current_designation, skills, experience_summary, certifications, linkedin, github,
                    portfolio, leetcode, hackerrank, geeksforgeeks
                ) VALUES (
                    :id, :user, :phone, :currentLocation, :highestQualification, :degree, :institution,
                    :graduationYear, :experienceLevel, :totalExperienceMonths, :currentCompany,
                    :currentDesignation, CAST(:skills AS jsonb), :experienceSummary,
                    CAST(:certifications AS jsonb), :linkedin, :github, :portfolio, :leetcode,
                    :hackerrank, :geeksforgeeks
                ) ON CONFLICT (user_id) DO NOTHING RETURNING *
                """), fields).param("id", UUID.randomUUID()).param("user", userId).query(this::read).optional();
    }

    public Optional<Saved> replace(UUID userId, UUID profileId, long version, ProfileFields fields) {
        return bind(db.sql("""
                UPDATE candidate_profiles SET
                    phone = :phone,
                    current_location = :currentLocation,
                    highest_qualification = :highestQualification,
                    degree = :degree,
                    institution = :institution,
                    graduation_year = :graduationYear,
                    experience_level = :experienceLevel,
                    total_experience_months = :totalExperienceMonths,
                    current_company = :currentCompany,
                    current_designation = :currentDesignation,
                    skills = CAST(:skills AS jsonb),
                    experience_summary = :experienceSummary,
                    certifications = CAST(:certifications AS jsonb),
                    linkedin = :linkedin,
                    github = :github,
                    portfolio = :portfolio,
                    leetcode = :leetcode,
                    hackerrank = :hackerrank,
                    geeksforgeeks = :geeksforgeeks,
                    updated_at = clock_timestamp(), version = version + 1
                WHERE user_id = :user AND id = :id AND version = :version
                RETURNING *
                """), fields).param("id", profileId).param("user", userId).param("version", version)
                .query(this::read).optional();
    }

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec sql, ProfileFields fields) {
        return sql
                .param("phone", fields.phone())
                .param("currentLocation", fields.currentLocation())
                .param("highestQualification", fields.highestQualification())
                .param("degree", fields.degree())
                .param("institution", fields.institution())
                .param("graduationYear", fields.graduationYear())
                .param("experienceLevel", fields.experienceLevel() == null ? null : fields.experienceLevel().name())
                .param("totalExperienceMonths", fields.totalExperienceMonths())
                .param("currentCompany", fields.currentCompany())
                .param("currentDesignation", fields.currentDesignation())
                .param("skills", json.writeValueAsString(fields.skills()))
                .param("experienceSummary", fields.experienceSummary())
                .param("certifications", json.writeValueAsString(fields.certifications()))
                .param("linkedin", fields.linkedin())
                .param("github", fields.github())
                .param("portfolio", fields.portfolio())
                .param("leetcode", fields.leetcode())
                .param("hackerrank", fields.hackerrank())
                .param("geeksforgeeks", fields.geeksforgeeks());
    }

    private Saved read(ResultSet row, int index) throws SQLException {
        String level = row.getString("experience_level");
        var fields = new ProfileFields(
                row.getString("phone"),
                row.getString("current_location"),
                row.getString("highest_qualification"),
                row.getString("degree"),
                row.getString("institution"),
                row.getObject("graduation_year", Integer.class),
                level == null ? null : ProfileFields.ExperienceLevel.valueOf(level),
                row.getObject("total_experience_months", Integer.class),
                row.getString("current_company"),
                row.getString("current_designation"),
                json.readValue(row.getString("skills"), TEXT_LIST),
                row.getString("experience_summary"),
                json.readValue(row.getString("certifications"), TEXT_LIST),
                row.getString("linkedin"),
                row.getString("github"),
                row.getString("portfolio"),
                row.getString("leetcode"),
                row.getString("hackerrank"),
                row.getString("geeksforgeeks"));
        return new Saved(row.getObject("id", UUID.class), row.getObject("created_at", OffsetDateTime.class),
                row.getObject("updated_at", OffsetDateTime.class), row.getLong("version"), fields);
    }
}
