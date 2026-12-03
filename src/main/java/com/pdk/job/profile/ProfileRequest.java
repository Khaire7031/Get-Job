package com.pdk.job.profile;

import java.net.URI;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.pdk.job.controller.ApiFailure;
import com.pdk.job.service.EmailService.EmailInput;
import tools.jackson.databind.JsonNode;

final class ProfileRequest {
    private static final Set<String> EDITABLE = Arrays.stream(ProfileFields.class.getRecordComponents())
            .map(component -> component.getName()).collect(Collectors.toUnmodifiableSet());
    private static final Pattern CONTROLS = Pattern.compile("[\\p{Cc}\\p{Cs}\\p{Zl}\\p{Zp}\\u202A-\\u202E\\u2066-\\u2069]");
    private static final Pattern URL_CONTROLS = Pattern.compile("(?i)%(?:0[0-9a-f]|1[0-9a-f]|7f)");

    private final JsonNode body;
    private final Map<String, String> errors = new LinkedHashMap<>();

    private ProfileRequest(JsonNode body) {
        this.body = body;
    }

    static ProfileFields parse(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw new ApiFailure(400, "invalid_request", "Supply a JSON object.");
        }
        for (String name : body.propertyNames()) {
            if (!EDITABLE.contains(name)) {
                throw new ApiFailure(400, "invalid_request", "The profile contains an unsupported field.");
            }
        }
        return new ProfileRequest(body).read();
    }

    private ProfileFields read() {
        var level = experienceLevel();
        Integer months = integer("totalExperienceMonths", 0, 720);
        if (months != null && ((level == ProfileFields.ExperienceLevel.FRESHER && months != 0)
                || (level == ProfileFields.ExperienceLevel.EXPERIENCED && months == 0))) {
            errors.put("totalExperienceMonths", "Use zero for FRESHER and a positive value for EXPERIENCED.");
        }
        var fields = new ProfileFields(
                phone(), text("currentLocation", 150), text("highestQualification", 100),
                text("degree", 150), text("institution", 200),
                integer("graduationYear", 1900, Year.now(ZoneOffset.UTC).getValue() + 10),
                level, months, text("currentCompany", 150), text("currentDesignation", 150),
                list("skills", 30, 60), text("experienceSummary", 500),
                list("certifications", 10, 150),
                url("linkedin", "linkedin.com"), url("github", "github.com"), url("portfolio", null),
                url("leetcode", "leetcode.com"), url("hackerrank", "hackerrank.com"),
                url("geeksforgeeks", "geeksforgeeks.org"));
        if (!errors.isEmpty()) {
            throw new InvalidFields(errors.entrySet().stream()
                    .map(error -> new FieldError(error.getKey(), error.getValue())).toList());
        }
        return fields;
    }

    private ProfileFields.ExperienceLevel experienceLevel() {
        String value = text("experienceLevel", 11);
        if (value != null) {
            try {
                return ProfileFields.ExperienceLevel.valueOf(value);
            } catch (IllegalArgumentException invalid) {
                errors.put("experienceLevel", "Use FRESHER or EXPERIENCED.");
            }
        }
        return null;
    }

    private String phone() {
        String value = text("phone", 32);
        if (value == null) {
            return null;
        }
        String normalized = EmailInput.phone(value);
        if (normalized == null || !normalized.matches("\\+[1-9][0-9]{6,14}") || !value.startsWith("+")) {
            errors.put("phone", "Use an international phone number starting with + and a country code.");
            return null;
        }
        return normalized;
    }

    private Integer integer(String field, int min, int max) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < min || value.intValue() > max) {
            errors.put(field, "Use an integer from %d to %d.".formatted(min, max));
            return null;
        }
        return value.intValue();
    }

    private String text(String field, int max) {
        return text(body.get(field), field, max);
    }

    private String text(JsonNode value, String field, int max) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString() || CONTROLS.matcher(value.asString()).find()) {
            errors.put(field, "Use text without control characters.");
            return null;
        }
        String trimmed = value.asString().strip();
        if (trimmed.length() > max) {
            errors.put(field, "Use at most %d characters.".formatted(max));
            return null;
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private List<String> list(String field, int maxItems, int maxLength) {
        JsonNode array = body.get(field);
        if (array == null || array.isNull()) {
            return List.of();
        }
        if (!array.isArray() || array.size() > maxItems) {
            errors.put(field, "Supply an array of at most %d text items.".formatted(maxItems));
            return List.of();
        }
        var items = new LinkedHashMap<String, String>();
        for (int index = 0; index < array.size(); index++) {
            String path = field + "[" + index + "]";
            String item = text(array.get(index), path, maxLength);
            if (item == null) {
                errors.putIfAbsent(path, "Supply a nonblank text item.");
            } else {
                items.putIfAbsent(item.toLowerCase(Locale.ROOT), item);
            }
        }
        return new ArrayList<>(items.values());
    }

    private String url(String field, String platform) {
        String value = text(field, 2048);
        if (value == null) {
            return null;
        }
        String safe = EmailInput.url(value);
        if (safe != null && safe.length() <= 2048 && !URL_CONTROLS.matcher(safe).find()) {
            URI uri = URI.create(safe);
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            boolean correctHost = platform == null || host.equals(platform) || host.endsWith("." + platform);
            int port = uri.getPort();
            if ("https".equalsIgnoreCase(uri.getScheme()) && correctHost
                    && (port == -1 || port >= 1 && port <= 65535) && (platform == null || port == -1 || port == 443)) {
                return safe;
            }
        }
        errors.put(field, platform == null ? "Supply a valid HTTPS URL." : "Supply a valid HTTPS URL on " + platform + ".");
        return null;
    }

    record FieldError(String field, String message) {}

    static final class InvalidFields extends RuntimeException {
        final List<FieldError> errors;

        InvalidFields(List<FieldError> errors) {
            super("Check the profile fields.");
            this.errors = errors;
        }
    }
}
