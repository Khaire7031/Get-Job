package com.pdk.job.dto;

import jakarta.validation.constraints.Pattern;

public class CreateJobRequest extends JobPostRequestDTO {
    @Pattern(regexp = "ACTIVE|DRAFT")
    private String status;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
