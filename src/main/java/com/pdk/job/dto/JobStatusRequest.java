package com.pdk.job.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record JobStatusRequest(
        @NotNull @Pattern(regexp = "DRAFT|ACTIVE|CLOSED|EXPIRED|ARCHIVED") String status) {
    public enum Status { DRAFT, ACTIVE, CLOSED, EXPIRED, ARCHIVED }

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unexpected request field.");
    }
}
