package com.pdk.job.dto;

import java.util.List;

import lombok.Data;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.mail.internet.AddressException;
import com.pdk.job.service.EmailService.EmailInput;

@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
public class JobPostRequestDTO {

    // LinkedIn post
    private String sourcePlatform;
    @Size(max = 2048) private String postUrl;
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
    @NotBlank @Size(max = 240) @Pattern(regexp = "[^\\p{Cc}\\p{Zl}\\p{Zp}]+") private String companyName;
    private String companyLinkedinUrl;
    private String companyWebsite;

    // Job
    @NotBlank @Size(max = 240) @Pattern(regexp = "[^\\p{Cc}\\p{Zl}\\p{Zp}]+") private String jobTitle;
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
    private List<@NotNull @Valid AdditionalContact> additionalContacts;

    // Application
    private String applicationEmail;
    private String applicationUrl;
    private String applicationInstructions;
    private String applicationDeadline;

    public String invalidContactField() {
        String[] fields = {"postUrl", "postImageUrl", "postedByLinkedin", "postedByImageUrl", "companyLinkedinUrl",
                "companyWebsite", "hrLinkedinUrl", "applicationUrl"};
        String[] urls = {postUrl, postImageUrl, postedByLinkedin, postedByImageUrl, companyLinkedinUrl,
                companyWebsite, hrLinkedinUrl, applicationUrl};
        for (int i = 0; i < urls.length; i++) {
            if (urls[i] != null && EmailInput.url(urls[i]) == null) {
                return fields[i];
            }
        }
        if (!optionalMailbox(hrEmail)) return "hrEmail";
        if (!optionalMailbox(applicationEmail)) return "applicationEmail";
        if (additionalContacts != null && additionalContacts.stream().anyMatch(contact -> contact == null
                || !optionalMailbox(contact.getEmail())
                || (contact.getLinkedinUrl() != null && EmailInput.url(contact.getLinkedinUrl()) == null))) {
            return "additionalContacts";
        }
        return null;
    }

    private static boolean optionalMailbox(String value) {
        if (value == null) return true;
        try {
            EmailInput.mailbox(value);
            return true;
        } catch (AddressException e) {
            return false;
        }
    }

    @Data
    @lombok.ToString(onlyExplicitlyIncluded = true)
    public static class AdditionalContact {

        private String name;
        private String designation;
        private String linkedinUrl;
        private String email;
        private String contactType;
    }
}