package com.pdk.job.controller;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.dto.PublicJob;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;

@RestController
public class JobPostController {
    private final JobPostService jobs;

    public JobPostController(JobPostService jobs) {
        this.jobs = jobs;
    }

    @PostMapping("/api/job-posts")
    public ResponseEntity<JobPost> createJobPost(@Valid @RequestBody JobPostRequestDTO request) {
        String field = request.invalidContactField();
        if (field != null) {
            throw new ApiFailure(400, "invalid_job_contact", "Supply a valid URL or mailbox for " + field + ".");
        }
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(jobs.createJobPost(request));
    }

    @GetMapping("/api/job-posts")
    public List<PublicJob> getAllJobPosts() {
        return jobs.getAllJobPosts().stream().filter(JobPostService::isPublic).map(PublicJob::from).toList();
    }

    @GetMapping("/api/job-posts/{id}")
    public PublicJob getJobPostById(@PathVariable UUID id) {
        var job = jobs.getJobPostById(id);
        if (!JobPostService.isPublic(job)) {
            throw new ApiFailure(404, "job_not_found", "The requested job could not be found.");
        }
        return PublicJob.from(job);
    }

    @GetMapping("/api/admin/job-posts")
    public ResponseEntity<List<JobPost>> getAdminJobPosts() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jobs.getAllJobPosts());
    }

    @GetMapping("/api/admin/job-posts/{id}")
    public ResponseEntity<JobPost> getAdminJob(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jobs.getJobPostById(id));
    }
}
