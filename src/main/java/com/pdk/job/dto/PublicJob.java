package com.pdk.job.dto;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import com.pdk.job.entity.JobPost;
import com.pdk.job.service.EmailService.EmailInput;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public record PublicJob(
        UUID id, String jobTitle, String companyName, String companyLinkedinUrl,
        String location, String workMode, String employmentType, String experience, String salary,
        String domain, List<String> keySkills, String postUrl, String applicationDeadline,
        String status, LocalDateTime createdAt, LocalDateTime updatedAt) {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Pattern LABEL = Pattern.compile("[\\p{L}][\\p{L}\\p{M} &,'()+#-]{0,119}");
    private static final Pattern CONTACT_CUE = Pattern.compile(
            "\\b(contact|call|text|email|e-mail|whatsapp|telegram|signal|recruiter|reach|message|dm|mailto|linkedin|http|https)\\b",
            Pattern.CASE_INSENSITIVE);

    public static PublicJob from(JobPost job) {
        List<String> privateNames = privateNames(job);
        String company = label(job.getCompanyName(), privateNames);
        return new PublicJob(job.getId(), label(job.getJobTitle(), privateNames), company,
                companyPage(job.getCompanyLinkedinUrl(), company),
                label(job.getLocation(), privateNames), label(job.getWorkMode(), privateNames),
                label(job.getEmploymentType(), privateNames), label(job.getExperience(), privateNames),
                label(job.getSalary(), privateNames), label(job.getDomain(), privateNames),
                skills(job.getKeySkills(), privateNames), linkedInPage(job.getPostUrl(), "/jobs/view/[0-9]{1,20}/?"),
                deadline(job.getApplicationDeadline()), "ACTIVE", job.getCreatedAt(), job.getUpdatedAt());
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
