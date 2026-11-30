package com.pdk.job.auth.dto;

import java.util.Locale;
import java.util.Set;

import com.pdk.job.controller.ApiFailure;
import tools.jackson.databind.JsonNode;

public record VerifyEmailRequest(String normalizedEmail, String otp) {
    public static VerifyEmailRequest parse(JsonNode body) {
        if (body == null || !body.isObject() || !Set.of("email", "otp").containsAll(body.propertyNames())) {
            throw new ApiFailure(400, "invalid_request", "Supply a JSON object with the supported fields.");
        }
        String email = RegistrationRequest.email(body).toLowerCase(Locale.ROOT);
        String otp = RegistrationRequest.string(body, "otp");
        if (!otp.matches("[0-9]{6}")) {
            throw new ApiFailure(400, "invalid_otp_format", "Supply a six-digit code.");
        }
        return new VerifyEmailRequest(email, otp);
    }

    @Override
    public String toString() {
        return "VerifyEmailRequest[redacted]";
    }
}
