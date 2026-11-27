
package com.pdk.job.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;

@RestController
@RequestMapping("/api/job-posts")
public class JobPostController {

    private final JobPostService jobPostService;

    public JobPostController(JobPostService jobPostService) {
        this.jobPostService = jobPostService;
    }

    // Create a job post
    @PostMapping
    public ResponseEntity<?> createJobPost(
            @RequestBody JobPostRequestDTO request) {
        try {
            JobPost savedJob = jobPostService.createJobPost(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(savedJob);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(e.getMessage());
        }
    }

    // Get all job posts
    @GetMapping
    public ResponseEntity<List<JobPost>> getAllJobPosts() {
        List<JobPost> jobs = jobPostService.getAllJobPosts();
        return ResponseEntity.ok(jobs);
    }

    // Get a job post by ID
    @GetMapping("/{id}")
    public ResponseEntity<?> getJobPostById(@PathVariable UUID id) {
        try {
            JobPost job = jobPostService.getJobPostById(id);
            return ResponseEntity.ok(job);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(e.getMessage());
        }
    }
}
