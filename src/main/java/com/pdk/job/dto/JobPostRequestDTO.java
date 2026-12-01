package com.pdk.job.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import lombok.Data;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.mail.internet.AddressException;
import com.pdk.job.service.EmailService.EmailInput;

@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
public class JobPostRequestDTO {

    private static final String SINGLE_LINE = "[^\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]*";
    private static final String MULTILINE = "[^\\p{Cf}\\p{Cc}&&[^\\r\\n\\t]]*";

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unexpected request field.");
    }

    // LinkedIn post
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String sourcePlatform;
    @Size(max = 2048) private String postUrl;
    @Size(max = 30000) @Pattern(regexp = MULTILINE) private String originalPostText;
    @Size(max = 2048) private String postImageUrl;

    // Posted by
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String postedByName;
    @Size(max = 2048) private String postedByLinkedin;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String postedByDesignation;
    @Size(max = 2048) private String postedByImageUrl;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String postedDateText;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String visibility;

    // Company
    @NotBlank @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String companyName;
    @Size(max = 2048) private String companyLinkedinUrl;
    @Size(max = 2048) private String companyWebsite;

    // Job
    @NotBlank @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String jobTitle;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String location;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String workMode;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String employmentType;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String experience;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String salary;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String domain;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String project;
    @Size(max = 30000) @Pattern(regexp = MULTILINE) private String jobDescription;

    @Size(max = 100) private List<@NotBlank @Size(max = 120) @Pattern(regexp = SINGLE_LINE) String> keySkills;
    @Size(max = 100) private List<@NotBlank @Size(max = 120) @Pattern(regexp = SINGLE_LINE) String> hashtags;

    // Primary HR
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String hrName;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String hrFirstName;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String hrLastName;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String hrDesignation;
    @Size(max = 2048) private String hrLinkedinUrl;
    private String hrEmail;

    // Additional HR / recruiter contacts
    @Size(max = 25) private List<@NotNull @Valid AdditionalContact> additionalContacts;

    // Application
    private String applicationEmail;
    @Size(max = 2048) private String applicationUrl;
    @Size(max = 30000) @Pattern(regexp = MULTILINE) private String applicationInstructions;
    @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String applicationDeadline;

    public String invalidContactField() {
        String[] fields = {"postUrl", "postImageUrl", "postedByLinkedin", "postedByImageUrl", "companyLinkedinUrl",
                "companyWebsite", "hrLinkedinUrl", "applicationUrl"};
        String[] urls = {postUrl, postImageUrl, postedByLinkedin, postedByImageUrl, companyLinkedinUrl,
                companyWebsite, hrLinkedinUrl, applicationUrl};
        for (int i = 0; i < urls.length; i++) {
            if (urls[i] != null && !validUrl(urls[i])) {
                return fields[i];
            }
        }
        if (!optionalMailbox(hrEmail)) return "hrEmail";
        if (!optionalMailbox(applicationEmail)) return "applicationEmail";
        if (additionalContacts != null && additionalContacts.stream().anyMatch(contact -> contact == null
                || !optionalMailbox(contact.getEmail())
                || (contact.getLinkedinUrl() != null && !validUrl(contact.getLinkedinUrl())))) {
            return "additionalContacts";
        }
        return null;
    }

    private static final java.util.regex.Pattern ENCODED_CONTROL =
            java.util.regex.Pattern.compile("%(?:[01][0-9a-f]|7f)", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static boolean validUrl(String value) {
        String ascii = EmailInput.url(value);
        return ascii != null && ascii.length() <= 2048 && !ENCODED_CONTROL.matcher(ascii).find();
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

        @JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Unexpected contact field.");
        }

        @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String name;
        @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String designation;
        @Size(max = 2048) private String linkedinUrl;
        private String email;
        @Size(max = 240) @Pattern(regexp = SINGLE_LINE) private String contactType;
    }
}
