package com.pdk.job.entity;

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

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    // LinkedIn post details
    private String sourcePlatform;
    private String postUrl;

    @Column(columnDefinition = "TEXT")
    private String originalPostText;

    private String postImageUrl;

    // Person who posted the job
    private String postedByName;
    private String postedByLinkedin;
    private String postedByDesignation;
    private String postedByImageUrl;
    private String postedDateText;
    private String visibility;

    // Company details
    private String companyName;
    private String companyLinkedinUrl;
    private String companyWebsite;

    // Job details
    private String jobTitle;
    private String location;
    private String workMode;
    private String employmentType;
    private String experience;
    private String salary;
    private String domain;
    private String project;

    @Column(columnDefinition = "TEXT")
    private String jobDescription;

    // Skills and hashtags stored as JSON strings
    @Column(columnDefinition = "TEXT")
    private String keySkills;

    @Column(columnDefinition = "TEXT")
    private String hashtags;

    // Primary HR details
    private String hrName;
    private String hrFirstName;
    private String hrLastName;
    private String hrDesignation;
    private String hrLinkedinUrl;
    private String hrEmail;

    // Additional HR / recruiter contacts as JSON
    @Column(columnDefinition = "TEXT")
    private String additionalContacts;

    // Application details
    private String applicationEmail;
    private String applicationUrl;

    @Column(columnDefinition = "TEXT")
    private String applicationInstructions;

    private String applicationDeadline;

    // Job management
    private String status;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}