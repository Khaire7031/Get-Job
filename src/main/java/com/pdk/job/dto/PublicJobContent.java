package com.pdk.job.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PublicJobContent(
        @NotBlank @Size(max = 4000) String publicJobDescription,
        @NotBlank @Size(max = 2000) String publicApplicationInstructions,
        @Size(max = 2048) String publicApplicationUrl,
        @Size(max = 2048) String publicCompanyUrl) {

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unexpected public content field.");
    }

    @Override
    public String toString() {
        return "PublicJobContent";
    }
}
