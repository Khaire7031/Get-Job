package com.pdk.job.dto;

import java.net.URI;
import java.time.Instant;
import com.pdk.job.service.JobPostService.JobPostService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.EmailService.EmailInput;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public record PublicJob(
        UUID id, String jobTitle, String companyName, String companyLinkedinUrl,
        String location, String workMode, String employmentType, String experience, String salary,
        String domain, List<String> keySkills, String postUrl, String applicationDeadline,
        String status, LocalDateTime createdAt, LocalDateTime updatedAt,
        Instant publishedAt, Instant publicVisibleAt, boolean earlyAccess, boolean applicationAvailable,
        boolean emailApplicationAvailable, boolean indexingEligible,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicJobDescription,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicApplicationInstructions,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicApplicationUrl,
        @JsonInclude(JsonInclude.Include.NON_NULL) String publicCompanyUrl) {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Pattern LABEL = Pattern.compile("[\\p{L}][\\p{L}\\p{M} &,'()+#-]{0,119}");
    private static final Pattern CONTACT_CUE = Pattern.compile(
            "\\b(contact|call|text|email|e-mail|whatsapp|telegram|signal|recruiter|reach|message|dm|mailto|linkedin|http|https)\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern REVIEW_TEXT = Pattern.compile("[\\p{L}\\p{M}\\p{N} .,;:!?()'&/+\\u2019\\u2013\\u2014#\\-\\r\\n\\t]+");
    private static final Pattern CONTACT_VALUE = Pattern.compile(
            "(?:\\p{N}[\\s.()+/-]*){7}|\\b[\\p{L}\\p{N}-]+\\.[\\p{L}]{2,}\\b"
            + "|\\b[\\p{L}\\p{N}._%+-]+\\s+(?:at|\\(at\\))\\s+[\\p{L}\\p{N}-]+"
            + "\\s+(?:dot|\\(dot\\))\\s+[\\p{L}]{2,}\\b", Pattern.CASE_INSENSITIVE);

    public static PublicJob from(JobPost job) {
        return summary(job, Instant.EPOCH);
    }

    public static PublicJob summary(JobPost job, Instant now) {
        return project(job, null, now);
    }

    public static PublicJob detail(JobPost job) {
        return detail(job, Instant.EPOCH);
    }

    public static boolean hasReviewedContent(JobPost job) {
        return invalidReviewedField(job, reviewedContent(job)) == null;
    }

    private static PublicJobContent reviewedContent(JobPost job) {
        return new PublicJobContent(job.getPublicJobDescription(), job.getPublicApplicationInstructions(),
                job.getPublicApplicationUrl(), job.getPublicCompanyUrl());
    }

    public static PublicJob detail(JobPost job, Instant now) {
        var content = reviewedContent(job);
        return project(job, invalidReviewedField(job, content) == null ? content : null, now);
    }

    private static PublicJob project(JobPost job, PublicJobContent content, Instant now) {
        boolean open = JobPostService.isOpen(job, now);
        boolean emailAvailable = open && JobPostService.hasEmailRecipient(job);
        List<String> privateNames = privateNames(job);
        String company = label(job.getCompanyName(), privateNames);
        return new PublicJob(job.getId(), label(job.getJobTitle(), privateNames), company,
                companyPage(job.getCompanyLinkedinUrl(), company),
                label(job.getLocation(), privateNames), label(job.getWorkMode(), privateNames),
                label(job.getEmploymentType(), privateNames), label(job.getExperience(), privateNames),
                label(job.getSalary(), privateNames), label(job.getDomain(), privateNames),
                skills(job.getKeySkills(), privateNames), linkedInPage(job.getPostUrl(), "/jobs/view/[0-9]{1,20}/?"),
                deadline(job.getApplicationDeadline()), job.getStatus(), job.getCreatedAt(), job.getUpdatedAt(),
                job.getPublishedAt(), job.getPublicVisibleAt(),
                open && now.isBefore(job.getPublicVisibleAt()),
                emailAvailable || (open && job.getPublicApplicationUrl() != null), emailAvailable,
                open && !now.isBefore(job.getPublicVisibleAt()),
                content == null ? null : content.publicJobDescription(),
                content == null ? null : content.publicApplicationInstructions(),
                content == null ? null : content.publicApplicationUrl(),
                content == null ? null : content.publicCompanyUrl());
    }

    public static String invalidReviewedField(JobPost job, PublicJobContent content) {
        List<String> names = privateNames(job);
        if (!safeReviewedText(content.publicJobDescription(), 4000, names)) {
            return "publicJobDescription";
        }
        if (!safeReviewedText(content.publicApplicationInstructions(), 2000, names)) {
            return "publicApplicationInstructions";
        }
        if (!safeReviewedLink(content.publicApplicationUrl(), false, names)) {
            return "publicApplicationUrl";
        }
        if (!safeReviewedLink(content.publicCompanyUrl(), true, names)) {
            return "publicCompanyUrl";
        }
        return null;
    }

    private static boolean safeReviewedText(String value, int limit, List<String> names) {
        if (value == null || value.isBlank() || value.length() > limit || !REVIEW_TEXT.matcher(value).matches()) {
            return false;
        }
        String normalized = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC);
        String folded = fold(normalized);
        return REVIEW_TEXT.matcher(normalized).matches() && !CONTACT_CUE.matcher(normalized).find()
                && !CONTACT_VALUE.matcher(normalized).find()
                && names.stream().noneMatch(name -> name != null && containsName(folded, name));
    }

    private static boolean safeReviewedLink(String value, boolean company, List<String> names) {
        if (value == null) {
            return true;
        }
        String safe = EmailInput.url(value);
        if (value.length() > 2048 || !value.equals(safe)) {
            return false;
        }
        URI uri = URI.create(safe);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getRawPath();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getPort() != -1
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !host.matches("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")
                || host.matches(".*\\.(?:local|localhost|internal|test|invalid)")
                || !path.matches("(?:/[A-Za-z0-9._~-]+)*/?")
                || !path.equals(uri.normalize().getRawPath())
                || names.stream().anyMatch(name -> name != null && containsName(fold(host + path), name))) {
            return false;
        }
        if (host.equals("linkedin.com") || host.equals("www.linkedin.com")) {
            return path.matches(company ? "/company/[A-Za-z0-9-]+/?" : "/jobs/view/[0-9]{1,20}/?");
        }
        return !host.contains("linkedin")
                && !host.matches("(?:.*\\.)?(?:wa\\.me|whatsapp\\.com|t\\.me|telegram\\.me|telegram\\.org|signal\\.me)")
                && !path.toLowerCase(Locale.ROOT).matches(".*/(?:in|profile|people|contact|mailto|redirect|login)(?:/.*)?");
    }

    private static List<String> privateNames(JobPost job) {
        List<String> names = new ArrayList<>();
        names.add(job.getHrName());
        names.add(job.getHrFirstName());
        names.add(job.getHrLastName());
        names.add(job.getPostedByName());
        JsonNode contacts = json(job.getAdditionalContacts());
        if (contacts != null && contacts.isArray()) {
            for (JsonNode contact : contacts) {
                JsonNode name = contact.get("name");
                if (name != null && name.isString()) {
                    names.add(name.asString());
                }
            }
        }
        return names;
    }

    private static String label(String value, List<String> privateNames) {
        if (value == null || !LABEL.matcher(value).matches()) {
            return null;
        }
        String normalized = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC);
        if (!LABEL.matcher(normalized).matches() || CONTACT_CUE.matcher(normalized).find()) {
            return null;
        }
        String folded = fold(normalized);
        for (String name : privateNames) {
            if (name != null && !name.isBlank() && containsName(folded, name)) {
                return null;
            }
        }
        return value;
    }

    private static boolean containsName(String value, String name) {
        String normalizedName = fold(name);
        return !normalizedName.isEmpty() && value.contains(normalizedName);
    }

    private static String fold(String value) {
        return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}\\p{M}]+", " ").strip();
    }

    private static List<String> skills(String value, List<String> privateNames) {
        JsonNode skills = json(value);
        if (skills == null || !skills.isArray() || skills.size() > 100) {
            return List.of();
        }
        List<String> safe = new ArrayList<>();
        for (JsonNode skill : skills) {
            if (skill.isString()) {
                String text = label(skill.asString(), privateNames);
                if (text != null) {
                    safe.add(text);
                }
            }
        }
        return List.copyOf(safe);
    }

    private static JsonNode json(String value) {
        if (value == null || value.length() > 400000) {
            return null;
        }
        try {
            return MAPPER.readTree(value);
        } catch (JacksonException invalid) {
            return null;
        }
    }

    public static String deadline(String value) {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            return null;
        }
        try {
            return LocalDate.parse(value).toString();
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private static String companyPage(String value, String company) {
        if (company == null || !company.matches("[A-Za-z]+(?: [A-Za-z]+)*")) {
            return null;
        }
        String slug = company.toLowerCase(Locale.ROOT).replace(' ', '-');
        return linkedInPage(value, "/company/" + slug + "/?");
    }

    private static String linkedInPage(String value, String allowedPath) {
        String safe = EmailInput.url(value);
        if (safe == null) {
            return null;
        }
        URI url = URI.create(safe);
        String host = url.getHost();
        if (("www.linkedin.com".equalsIgnoreCase(host) || "linkedin.com".equalsIgnoreCase(host))
                && url.getPort() == -1 && url.getRawQuery() == null && url.getRawFragment() == null
                && url.getRawPath().matches(allowedPath)) {
            return safe;
        }
        return null;
    }
}
