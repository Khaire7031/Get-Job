package com.pdk.job.controller;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.pdk.job.dto.AdminJob;
import com.pdk.job.dto.CreateJobRequest;
import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.dto.JobStatusRequest;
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
    public ResponseEntity<AdminJob> createJobPost(@Valid @RequestBody CreateJobRequest request) {
        validateContacts(request);
        return adminResponse(HttpStatus.CREATED, jobs.createJobPost(request));
    }

    @GetMapping("/api/job-posts")
    public ResponseEntity<List<PublicJob>> getAllJobPosts(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ApiFailure(400, "invalid_job_page", "Use page >= 0 and size between 1 and 100.");
        }
        var result = jobs.discover(page, size);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Total-Count", Long.toString(result.total()))
                .body(result.jobs());
    }

    @GetMapping("/api/job-posts/{id}")
    public ResponseEntity<PublicJob> getJobPostById(@PathVariable UUID id) {
        var detail = jobs.publicDetail(id);
        var response = ResponseEntity.ok().cacheControl(CacheControl.noStore());
        if (!detail.indexingEligible()) {
            response.header("X-Robots-Tag", "noindex, nofollow");
        }
        return response.body(detail);
    }

    @GetMapping("/api/admin/job-posts")
    public ResponseEntity<List<AdminJob>> getAdminJobPosts() {
        var now = jobs.now();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(jobs.getAllJobPosts().stream().map(job -> AdminJob.from(job, now)).toList());
    }

    @GetMapping("/api/admin/job-posts/{id}")
    public ResponseEntity<AdminJob> getAdminJob(@PathVariable UUID id) {
        return adminResponse(HttpStatus.OK, jobs.getJobPostById(id));
    }

    @PutMapping("/api/admin/job-posts/{id}")
    public ResponseEntity<AdminJob> replaceJob(@PathVariable UUID id,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody JobPostRequestDTO request) {
        validateContacts(request);
        return adminResponse(HttpStatus.OK, jobs.replaceJob(id, version(ifMatch), request));
    }

    @PutMapping("/api/admin/job-posts/{id}/public-content")
    public ResponseEntity<AdminJob> reviewPublicContent(@PathVariable UUID id,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody com.pdk.job.dto.PublicJobContent request) {
        return adminResponse(HttpStatus.OK, jobs.reviewPublicContent(id, version(ifMatch), request));
    }

    @PatchMapping("/api/admin/job-posts/{id}/status")
    public ResponseEntity<AdminJob> changeStatus(@PathVariable UUID id,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody JobStatusRequest request) {
        return adminResponse(HttpStatus.OK, jobs.changeStatus(id, version(ifMatch),
                JobStatusRequest.Status.valueOf(request.status())));
    }

    @DeleteMapping("/api/admin/job-posts/{id}")
    public ResponseEntity<Void> archiveJob(@PathVariable UUID id,
            @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        JobPost archived = jobs.changeStatus(id, version(ifMatch), JobStatusRequest.Status.ARCHIVED);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).eTag(etag(archived)).build();
    }

    private ResponseEntity<AdminJob> adminResponse(HttpStatus status, JobPost job) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).eTag(etag(job)).body(AdminJob.from(job, jobs.now()));
    }

    private static String etag(JobPost job) {
        return "\"" + job.getVersion() + "\"";
    }

    private static long version(String ifMatch) {
        if (ifMatch == null) {
            throw new ApiFailure(428, "job_version_required", "Supply the current job ETag using If-Match.");
        }
        if (ifMatch.matches("\"(?:0|[1-9][0-9]{0,18})\"")) {
            try {
                return Long.parseLong(ifMatch.substring(1, ifMatch.length() - 1));
            } catch (NumberFormatException invalid) {
                // Outside the supported version range.
            }
        }
        throw new ApiFailure(400, "invalid_job_version", "Supply one strong job ETag using If-Match.");
    }

    private static void validateContacts(JobPostRequestDTO request) {
        String field = request.invalidContactField();
        if (field != null) {
            throw new ApiFailure(400, "invalid_job_contact", "Supply a valid URL or mailbox for " + field + ".");
        }
    }
}
