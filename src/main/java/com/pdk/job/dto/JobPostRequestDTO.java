package com.pdk.job.dto;

import java.util.List;

import lombok.Data;

@Data
public class JobPostRequestDTO {

    // LinkedIn post
    private String sourcePlatform;
    private String postUrl;
    private String originalPostText;
    private String postImageUrl;

    // Posted by
    private String postedByName;
    private String postedByLinkedin;
    private String postedByDesignation;
    private String postedByImageUrl;
    private String postedDateText;
    private String visibility;

    // Company
    private String companyName;
    private String companyLinkedinUrl;
    private String companyWebsite;

    // Job
    private String jobTitle;
    private String location;
    private String workMode;
    private String employmentType;
    private String experience;
    private String salary;
    private String domain;
    private String project;
    private String jobDescription;

    private List<String> keySkills;
    private List<String> hashtags;

    // Primary HR
    private String hrName;
    private String hrFirstName;
    private String hrLastName;
    private String hrDesignation;
    private String hrLinkedinUrl;
    private String hrEmail;

    // Additional HR / recruiter contacts
    private List<AdditionalContact> additionalContacts;

    // Application
    private String applicationEmail;
    private String applicationUrl;
    private String applicationInstructions;
    private String applicationDeadline;

    @Data
    public static class AdditionalContact {

        private String name;
        private String designation;
        private String linkedinUrl;
        private String email;
        private String contactType;
    }
}