package com.pdk.job.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.Pattern;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonSetter;
import tools.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import lombok.Data;

@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
public class EmailRequestDTO {
    private static final java.util.regex.Pattern UUID_TEXT = java.util.regex.Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    @NotNull private UUID jobId;

    @JsonSetter("jobId")
    private void readJobId(JsonNode value) {
        jobId = value != null && value.isString() && UUID_TEXT.matcher(value.asString()).matches()
                ? UUID.fromString(value.asString()) : null;
    }

    @JsonAnySetter
    private void rejectUnknownField(String name, JsonNode value) {
        throw new IllegalArgumentException("Unsupported application field");
    }
    @NotBlank @Size(max = 120) private String candidateName;
    @NotBlank @Email @Size(max = 254) private String candidateEmail;
    @NotBlank @Size(max = 32) private String phone;
    private static final String SAFE_TEXT = "[^\\p{Cc}\\p{Zl}\\p{Zp}\\u202A-\\u202E\\u2066-\\u2069]*";

    @Size(max = 150) @Pattern(regexp = SAFE_TEXT) private String education;
    @Size(max = 150) @Pattern(regexp = SAFE_TEXT) private String institution;
    @Size(max = 500) @Pattern(regexp = SAFE_TEXT) private String experienceSummary;
    @Size(max = 12) private List<@NotBlank @Size(max = 60) @Pattern(regexp = SAFE_TEXT) String> skills;
    @Size(max = 5) private List<@NotBlank @Size(max = 150) @Pattern(regexp = SAFE_TEXT) String> certifications;

    @JsonSetter("skills")
    private void readSkills(JsonNode value) {
        skills = readTextList(value);
    }

    @JsonSetter("certifications")
    private void readCertifications(JsonNode value) {
        certifications = readTextList(value);
    }

    private static List<String> readTextList(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isArray()) {
            throw new IllegalArgumentException("Expected an array of text entries");
        }
        List<String> entries = new ArrayList<>();
        for (JsonNode entry : value) {
            if (!entry.isString()) {
                throw new IllegalArgumentException("Expected a text entry");
            }
            entries.add(entry.asString());
        }
        return entries;
    }

    @Size(max = 2048) private String linkedin;
    @Size(max = 2048) private String github;
    @Size(max = 2048) private String leetcode;
    @Size(max = 2048) private String hackerrank;
    @Size(max = 2048) private String geeksforgeeks;
    @NotNull(message = "Explicit reply-sharing consent is required") @AssertTrue(message = "Explicit reply-sharing consent is required")
    private Boolean replySharingConsent;

    @JsonSetter("replySharingConsent")
    private void readReplySharingConsent(JsonNode value) {
        replySharingConsent = value != null && value.isBoolean() ? value.booleanValue() : null;
    }
}
