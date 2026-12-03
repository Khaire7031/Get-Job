package com.pdk.job.dto;

import java.time.LocalDateTime;
import java.time.Instant;
import com.pdk.job.service.JobPostService.JobPostService;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.pdk.job.entity.JobPost;

public record AdminJob(
        UUID id,
        String sourcePlatform,
        String postUrl,
        String originalPostText,
        String postImageUrl,
        String postedByName,
        String postedByLinkedin,
        String postedByDesignation,
        String postedByImageUrl,
        String postedDateText,
        String visibility,
        String companyName,
        String companyLinkedinUrl,
        String companyWebsite,
        String jobTitle,
        String location,
        String workMode,
        String employmentType,
        String experience,
        String salary,
        String domain,
        String project,
        String jobDescription,
        String keySkills,
        String hashtags,
        String hrName,
        String hrFirstName,
        String hrLastName,
        String hrDesignation,
        String hrLinkedinUrl,
        String hrEmail,
        String additionalContacts,
        String applicationEmail,
        String applicationUrl,
        String applicationInstructions,
        String applicationDeadline,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Instant publishedAt,
        Instant publicVisibleAt,
        boolean earlyAccess,
        boolean publiclyDiscoverable,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicJobDescription,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicApplicationInstructions,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicApplicationUrl,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicCompanyUrl) {
    @Override
    public String toString() {
        return "AdminJob[id=" + id + "]";
    }

    public static AdminJob from(JobPost job) {
        return from(job, Instant.EPOCH);
    }

    public static AdminJob from(JobPost job, Instant now) {
        return new AdminJob(
                job.getId(),
                job.getSourcePlatform(),
                job.getPostUrl(),
                job.getOriginalPostText(),
                job.getPostImageUrl(),
                job.getPostedByName(),
                job.getPostedByLinkedin(),
                job.getPostedByDesignation(),
                job.getPostedByImageUrl(),
                job.getPostedDateText(),
                job.getVisibility(),
                job.getCompanyName(),
                job.getCompanyLinkedinUrl(),
                job.getCompanyWebsite(),
                job.getJobTitle(),
                job.getLocation(),
                job.getWorkMode(),
                job.getEmploymentType(),
                job.getExperience(),
                job.getSalary(),
                job.getDomain(),
                job.getProject(),
                job.getJobDescription(),
                job.getKeySkills(),
                job.getHashtags(),
                job.getHrName(),
                job.getHrFirstName(),
                job.getHrLastName(),
                job.getHrDesignation(),
                job.getHrLinkedinUrl(),
                job.getHrEmail(),
                job.getAdditionalContacts(),
                job.getApplicationEmail(),
                job.getApplicationUrl(),
                job.getApplicationInstructions(),
                job.getApplicationDeadline(),
                job.getStatus(),
                job.getCreatedAt(),
                job.getUpdatedAt(),
                job.getPublishedAt(),
                job.getPublicVisibleAt(),
                JobPostService.isOpen(job, now) && now.isBefore(job.getPublicVisibleAt()),
                JobPostService.isDiscoverable(job, now),
                job.getPublicJobDescription(),
                job.getPublicApplicationInstructions(),
                job.getPublicApplicationUrl(),
                job.getPublicCompanyUrl());
    }
}
