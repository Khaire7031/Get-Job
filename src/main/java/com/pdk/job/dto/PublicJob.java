package com.pdk.job.dto;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

import com.pdk.job.entity.JobPost;

public record PublicJob(UUID id, String jobTitle, String companyName, String status, LocalDateTime createdAt) {
    public static PublicJob from(JobPost job) {
        return new PublicJob(job.getId(), label(job.getJobTitle(), job), label(job.getCompanyName(), job),
                "ACTIVE", job.getCreatedAt());
    }

    private static String label(String value, JobPost job) {
        if (value == null || !value.matches("[\\p{L}][\\p{L}\\p{M} &,'()-]{0,119}")) {
            return null;
        }
        String folded = value.toLowerCase(Locale.ROOT);
        String[] privateNames = {job.getHrName(), job.getHrFirstName(), job.getHrLastName(), job.getPostedByName()};
        for (String name : privateNames) {
            if (name != null && !name.isBlank() && folded.contains(name.strip().toLowerCase(Locale.ROOT))) {
                return null;
            }
        }
        return value;
    }
}
