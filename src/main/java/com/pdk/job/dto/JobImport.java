package com.pdk.job.dto;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.JsonNode;

public final class JobImport {
    private JobImport() {}

    public record Request(List<JsonNode> jobs) {
        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Unexpected batch field.");
        }
    }

    public enum Outcome {
        READY, CREATED, INVALID, DUPLICATE_IN_BATCH, DUPLICATE_EXISTING, CONFLICT, FAILED
    }

    public record FieldError(String field, String code) {}

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Row(int rowNumber, Outcome outcome, List<FieldError> errors, UUID jobId, String status) {
        public Row(int rowNumber, Outcome outcome) {
            this(rowNumber, outcome, List.of(), null, null);
        }
    }

    public record Summary(int total, long ready, long created, long invalid, long duplicate,
                          long conflict, long failed) {}

    public record Response(Summary summary, List<Row> results) {}
}
