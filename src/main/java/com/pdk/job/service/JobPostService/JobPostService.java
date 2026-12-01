package com.pdk.job.service.JobPostService;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.CreateJobRequest;
import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.dto.JobStatusRequest.Status;
import com.pdk.job.dto.PublicJob;
import com.pdk.job.entity.JobPost;
import com.pdk.job.repository.JobPostRepository;
import tools.jackson.databind.json.JsonMapper;

@Service
public class JobPostService {
    private static final String DUPLICATE_POST_MESSAGE = "This LinkedIn post has already been added.";
    private static final String POST_URL_CONSTRAINT = "uq_job_posts_post_url";
    private static final Map<Status, EnumSet<Status>> TRANSITIONS = Map.of(
            Status.DRAFT, EnumSet.of(Status.ACTIVE, Status.ARCHIVED),
            Status.ACTIVE, EnumSet.of(Status.CLOSED, Status.EXPIRED, Status.ARCHIVED),
            Status.CLOSED, EnumSet.of(Status.ACTIVE, Status.ARCHIVED),
            Status.EXPIRED, EnumSet.of(Status.ACTIVE, Status.ARCHIVED),
            Status.ARCHIVED, EnumSet.noneOf(Status.class));

    private final JobPostRepository jobPostRepository;
    private final JsonMapper jsonMapper;

    public JobPostService(JobPostRepository jobPostRepository, JsonMapper jsonMapper) {
        this.jobPostRepository = jobPostRepository;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public JobPost createJobPost(JobPostRequestDTO request) {
        if (request.getPostUrl() != null && jobPostRepository.existsByPostUrl(request.getPostUrl())) {
            throw new ApiFailure(409, "duplicate_job", DUPLICATE_POST_MESSAGE);
        }

        JobPost job = new JobPost();
        replaceFields(job, request);
        job.setStatus("ACTIVE");
        if (request instanceof CreateJobRequest creation) {
            if ("DRAFT".equals(creation.getStatus())) {
                job.setStatus("DRAFT");
            } else if (isPublic(job) || "ACTIVE".equals(creation.getStatus())) {
                requirePublicationEligibility(job);
            }
        }

        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        job.setCreatedAt(now);
        job.setUpdatedAt(now);
        return save(job);
    }

    @Transactional
    public JobPost replaceJob(UUID id, long version, JobPostRequestDTO request) {
        JobPost job = requireVersion(id, version);
        if ("ARCHIVED".equalsIgnoreCase(job.getStatus())) {
            throw invalidTransition();
        }
        replaceFields(job, request);
        job.setPublicJobDescription(null);
        job.setPublicApplicationInstructions(null);
        job.setPublicApplicationUrl(null);
        job.setPublicCompanyUrl(null);
        if (isPublic(job)) {
            requirePublicationEligibility(job);
        }
        return modify(job);
    }

    @Transactional
    public JobPost reviewPublicContent(UUID id, long version, com.pdk.job.dto.PublicJobContent content) {
        JobPost job = requireVersion(id, version);
        if ("ARCHIVED".equalsIgnoreCase(job.getStatus())) {
            throw invalidTransition();
        }
        String invalidField = PublicJob.invalidReviewedField(job, content);
        if (invalidField != null) {
            throw new ApiFailure(422, "unsafe_public_content", "Revise " + invalidField + " before approval.");
        }
        job.setPublicJobDescription(content.publicJobDescription());
        job.setPublicApplicationInstructions(content.publicApplicationInstructions());
        job.setPublicApplicationUrl(content.publicApplicationUrl());
        job.setPublicCompanyUrl(content.publicCompanyUrl());
        return modify(job);
    }

    @Transactional
    public JobPost changeStatus(UUID id, long version, Status target) {
        JobPost job = requireVersion(id, version);
        return changeStatus(job, target);
    }

    private JobPost changeStatus(JobPost job, Status target) {
        String stored = job.getStatus();
        if (target.name().equalsIgnoreCase(stored)) {
            return job;
        }
        Status current = null;
        if (stored != null) {
            try {
                current = Status.valueOf(stored.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException unknown) {
                // Unknown legacy statuses can only be archived explicitly.
            }
        }
        if (target != Status.ARCHIVED && (current == null || !TRANSITIONS.get(current).contains(target))) {
            throw invalidTransition();
        }
        if (target == Status.ACTIVE) {
            requirePublicationEligibility(job);
        }
        job.setStatus(target.name());
        return modify(job);
    }

    private JobPost requireVersion(UUID id, long version) {
        JobPost job = getJobPostById(id);
        if (job.getVersion() != version) {
            throw staleJob(null);
        }
        return job;
    }

    private JobPost modify(JobPost job) {
        // PostgreSQL stores microseconds. Ensure the version changes even for an identical replacement.
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        LocalDateTime previous = job.getUpdatedAt();
        job.setUpdatedAt(previous != null && !now.isAfter(previous) ? previous.plusNanos(1000) : now);
        return save(job);
    }

    private void replaceFields(JobPost job, JobPostRequestDTO request) {
        try {
            job.setSourcePlatform(request.getSourcePlatform());
            job.setPostUrl(request.getPostUrl());
            job.setOriginalPostText(request.getOriginalPostText());
            job.setPostImageUrl(request.getPostImageUrl());

            job.setPostedByName(request.getPostedByName());
            job.setPostedByLinkedin(request.getPostedByLinkedin());
            job.setPostedByDesignation(request.getPostedByDesignation());
            job.setPostedByImageUrl(request.getPostedByImageUrl());
            job.setPostedDateText(request.getPostedDateText());
            job.setVisibility(request.getVisibility());

            job.setCompanyName(request.getCompanyName());
            job.setCompanyLinkedinUrl(request.getCompanyLinkedinUrl());
            job.setCompanyWebsite(request.getCompanyWebsite());

            job.setJobTitle(request.getJobTitle());
            job.setLocation(request.getLocation());
            job.setWorkMode(request.getWorkMode());
            job.setEmploymentType(request.getEmploymentType());
            job.setExperience(request.getExperience());
            job.setSalary(request.getSalary());
            job.setDomain(request.getDomain());
            job.setProject(request.getProject());
            job.setJobDescription(request.getJobDescription());

            job.setKeySkills(
                            jsonMapper.writeValueAsString(request.getKeySkills()));

            job.setHashtags(
                            jsonMapper.writeValueAsString(request.getHashtags()));

            job.setHrName(request.getHrName());
            job.setHrFirstName(request.getHrFirstName());
            job.setHrLastName(request.getHrLastName());
            job.setHrDesignation(request.getHrDesignation());
            job.setHrLinkedinUrl(request.getHrLinkedinUrl());
            job.setHrEmail(request.getHrEmail());

            job.setAdditionalContacts(
                            jsonMapper.writeValueAsString(
                                            request.getAdditionalContacts()));

            job.setApplicationEmail(request.getApplicationEmail());
            job.setApplicationUrl(request.getApplicationUrl());
            job.setApplicationInstructions(
                            request.getApplicationInstructions());
            job.setApplicationDeadline(request.getApplicationDeadline());
        } catch (RuntimeException e) {
            throw new RuntimeException("Unable to save job post.", e);
        }
    }

    private JobPost save(JobPost job) {
        try {
            return jobPostRepository.saveAndFlush(job);
        } catch (OptimisticLockingFailureException stale) {
            throw staleJob(stale);
        } catch (DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException violation
                    && "23505".equals(violation.getSQLState())
                    && POST_URL_CONSTRAINT.equals(violation.getConstraintName())) {
                throw new ApiFailure(409, "duplicate_job", DUPLICATE_POST_MESSAGE, e);
            }
            throw e;
        } catch (RuntimeException e) {
            throw new RuntimeException("Unable to save job post.", e);
        }
    }

    private static ApiFailure staleJob(Throwable cause) {
        return new ApiFailure(412, "stale_job", "The job has changed. Retrieve its current version.", cause);
    }

    private static ApiFailure invalidTransition() {
        return new ApiFailure(409, "invalid_job_transition", "The current job status does not allow this change.");
    }

    private static void requirePublicationEligibility(JobPost job) {
        PublicJob publicJob = PublicJob.from(job);
        if (!hasPublicVisibility(job) || publicJob.jobTitle() == null || publicJob.companyName() == null) {
            throw new ApiFailure(422, "job_not_publishable", "Publication requires public visibility and safe job and company names.");
        }
        if (job.getApplicationDeadline() != null && (publicJob.applicationDeadline() == null
                || LocalDate.parse(publicJob.applicationDeadline()).isBefore(LocalDate.now(ZoneOffset.UTC)))) {
            throw new ApiFailure(422, "job_not_publishable", "Publication requires an unexpired ISO application deadline or no deadline.");
        }
    }

    public List<JobPost> getAllJobPosts() {
        return jobPostRepository.findAll();
    }

    public JobPost getJobPostById(UUID id) {
        return jobPostRepository.findById(id)
                .orElseThrow(() -> new ApiFailure(404, "job_not_found", "The requested job could not be found."));
    }

    public static boolean isPublic(JobPost job) {
        return job != null && "ACTIVE".equalsIgnoreCase(job.getStatus()) && hasPublicVisibility(job);
    }

    private static boolean hasPublicVisibility(JobPost job) {
        String visibility = job.getVisibility();
        return visibility == null || visibility.isBlank()
                || "PUBLIC".equalsIgnoreCase(visibility.strip()) || "ANYONE".equalsIgnoreCase(visibility.strip());
    }
}
