package com.pdk.job.auth.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import tools.jackson.databind.JsonNode;

public record AuthRequestBody(JsonNode body) {
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public AuthRequestBody {
    }

    @Override
    public String toString() {
        return "AuthRequestBody[redacted]";
    }
}
