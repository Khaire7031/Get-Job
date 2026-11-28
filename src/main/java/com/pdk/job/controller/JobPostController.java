package com.pdk.job.controller;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;

@RestController
@RequestMapping("/api/job-posts")
public class JobPostController {
    private final JobPostService jobs;

    public JobPostController(JobPostService jobs) {
        this.jobs = jobs;
    }

    @PostMapping
    public ResponseEntity<JobPost> createJobPost(@Valid @RequestBody JobPostRequestDTO request) {
        String field = request.invalidContactField();
        if (field != null) {
            throw new ApiFailure(400, "invalid_job_contact", "Supply a valid URL or mailbox for " + field + ".");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(jobs.createJobPost(request));
    }

    @GetMapping
    public List<JobPost> getAllJobPosts() {
        return jobs.getAllJobPosts();
    }

    @GetMapping("/{id}")
    public JobPost getJobPostById(@PathVariable UUID id) {
        return jobs.getJobPostById(id);
    }
}
