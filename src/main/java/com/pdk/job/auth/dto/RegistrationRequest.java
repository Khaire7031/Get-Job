package com.pdk.job.auth.dto;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.pdk.job.controller.ApiFailure;
import tools.jackson.databind.JsonNode;

public record RegistrationRequest(String fullName, String email, String password) {
    private static final Set<String> FIELDS = Set.of("fullName", "email", "password");
    private static final Pattern EMAIL = Pattern.compile(
            "[a-zA-Z0-9!#$%&'*+/=?^_\\x60{|}~.-]+@[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?(?:\\.[a-zA-Z0-9](?:[a-zA-Z0-9-]*[a-zA-Z0-9])?)+");

    public static RegistrationRequest parse(JsonNode body, int minPasswordLength) {
        if (body == null || !body.isObject()) {
            throw new ApiFailure(400, "invalid_request", "Supply a JSON object.");
        }
        for (String field : body.propertyNames()) {
            if (!FIELDS.contains(field)) {
                throw new ApiFailure(400, "unsupported_registration_field", "Supply only supported registration fields.");
            }
        }
        return new RegistrationRequest(validatedName(string(body, "fullName")), email(body), password(body, minPasswordLength));
    }

    public static String validatedName(String suppliedName) {
        String name = suppliedName.strip();
        if (name.isBlank() || name.codePointCount(0, name.length()) > 120 || unsafe(suppliedName)) {
            throw new ApiFailure(400, "invalid_registration_input", "Supply a valid full name.");
        }
        return name;
    }

    public static String email(JsonNode body) {
        String supplied = string(body, "email");
        String email = supplied.strip();
        if (unsafe(supplied) || !validEmail(email)) {
            throw new ApiFailure(400, "invalid_email", "Supply a valid email address.");
        }
        return email;
    }

    public static String password(JsonNode body, int minPasswordLength) {
        return password(body, "password", minPasswordLength);
    }

    public static String password(JsonNode body, String field, int minPasswordLength) {
        String password = string(body, field);
        int length = password.codePointCount(0, password.length());
        if (length < minPasswordLength || length > 128 || password.isBlank() || unsafe(password)
                || password.getBytes(StandardCharsets.UTF_8).length > 512) {
            throw new ApiFailure(400, "invalid_password", "Supply a password within the allowed length and encoding limits.");
        }
        return password;
    }

    public String normalizedEmail() {
        return email.toLowerCase(Locale.ROOT);
    }

    @Override
    public String toString() {
        return "RegistrationRequest[redacted]";
    }

    public static boolean validEmail(String email) {
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            return false;
        }
        int separator = email.indexOf('@');
        String local = email.substring(0, separator);
        if (local.length() > 64 || local.startsWith(".") || local.endsWith(".") || local.contains("..")) {
            return false;
        }
        for (String label : email.substring(separator + 1).split("\\.")) {
            if (label.length() > 63) {
                return false;
            }
        }
        return true;
    }

    public static String string(JsonNode body, String field) {
        JsonNode value = body.path(field);
        return value.isString() ? value.stringValue() : "";
    }

    private static boolean unsafe(String value) {
        return value.codePoints().anyMatch(code -> Character.isISOControl(code)
                || Character.getType(code) == Character.SURROGATE || code == 0x2028 || code == 0x2029);
    }
}
