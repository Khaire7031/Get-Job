package com.pdk.job.entity;

import java.time.Instant;
import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.util.UUID;

@Entity
@Table(name = "job_posts")
@Getter
@Setter
public class JobPost {

    @Transient
    private Instant publishedAt;
    @Transient
    private Instant publicVisibleAt;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    // LinkedIn post details
    @Column(columnDefinition = "TEXT")
    private String sourcePlatform;
    @Column(columnDefinition = "TEXT")
    private String postUrl;

    @Column(columnDefinition = "TEXT")
    private String originalPostText;

    @Column(columnDefinition = "TEXT")
    private String postImageUrl;

    // Person who posted the job
    @Column(columnDefinition = "TEXT")
    private String postedByName;
    @Column(columnDefinition = "TEXT")
    private String postedByLinkedin;
    @Column(columnDefinition = "TEXT")
    private String postedByDesignation;
    @Column(columnDefinition = "TEXT")
    private String postedByImageUrl;
    @Column(columnDefinition = "TEXT")
    private String postedDateText;
    @Column(columnDefinition = "TEXT")
    private String visibility;

    // Company details
    @Column(columnDefinition = "TEXT")
    private String companyName;
    @Column(columnDefinition = "TEXT")
    private String companyLinkedinUrl;
    @Column(columnDefinition = "TEXT")
    private String companyWebsite;

    // Job details
    @Column(columnDefinition = "TEXT")
    private String jobTitle;
    @Column(columnDefinition = "TEXT")
    private String location;
    @Column(columnDefinition = "TEXT")
    private String workMode;
    @Column(columnDefinition = "TEXT")
    private String employmentType;
    @Column(columnDefinition = "TEXT")
    private String experience;
    @Column(columnDefinition = "TEXT")
    private String salary;
    @Column(columnDefinition = "TEXT")
    private String domain;
    @Column(columnDefinition = "TEXT")
    private String project;

    @Column(columnDefinition = "TEXT")
    private String jobDescription;

    // Skills and hashtags stored as JSON strings
    @Column(columnDefinition = "TEXT")
    private String keySkills;

    @Column(columnDefinition = "TEXT")
    private String hashtags;

    // Primary HR details
    @Column(columnDefinition = "TEXT")
    private String hrName;
    @Column(columnDefinition = "TEXT")
    private String hrFirstName;
    @Column(columnDefinition = "TEXT")
    private String hrLastName;
    @Column(columnDefinition = "TEXT")
    private String hrDesignation;
    @Column(columnDefinition = "TEXT")
    private String hrLinkedinUrl;
    @Column(columnDefinition = "TEXT")
    private String hrEmail;

    // Additional HR / recruiter contacts as JSON
    @Column(columnDefinition = "TEXT")
    private String additionalContacts;

    // Application details
    @Column(columnDefinition = "TEXT")
    private String applicationEmail;
    @Column(columnDefinition = "TEXT")
    private String applicationUrl;

    @Column(columnDefinition = "TEXT")
    private String applicationInstructions;

    @Column(columnDefinition = "TEXT")
    private String applicationDeadline;

    @Column(columnDefinition = "TEXT")
    private String publicJobDescription;
    @Column(columnDefinition = "TEXT")
    private String publicApplicationInstructions;
    @Column(columnDefinition = "TEXT")
    private String publicApplicationUrl;
    @Column(columnDefinition = "TEXT")
    private String publicCompanyUrl;

    // Job management
    @Column(columnDefinition = "TEXT")
    private String status;

    @Version
    private long version;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
