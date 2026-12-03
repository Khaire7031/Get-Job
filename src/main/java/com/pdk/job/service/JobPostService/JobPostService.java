package com.pdk.job.service.JobPostService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Qualifier;
import jakarta.mail.internet.AddressException;
import com.pdk.job.service.EmailService.EmailInput;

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
    private static final Duration EXCLUSIVITY = Duration.ofHours(72);
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public JobPostService(JobPostRepository jobPostRepository, JsonMapper jsonMapper,
            @Qualifier("jobClock") Clock clock) {
        this.clock = clock;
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
        if (request instanceof CreateJobRequest creation && "ACTIVE".equals(creation.getStatus())) {
            throw new ApiFailure(422, "job_not_publishable", "Create a draft, review its public content, then publish it.");
        }
        job.setStatus("DRAFT");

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
        if ("ACTIVE".equalsIgnoreCase(job.getStatus()) && hasPublicVisibility(job)) {
            requirePublicFields(job, clock.instant());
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
        if (target.name().equalsIgnoreCase(stored) && (target != Status.ACTIVE || job.getPublishedAt() != null)) {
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
        boolean legacyPublication = current == Status.ACTIVE && target == Status.ACTIVE;
        if (target != Status.ARCHIVED && !legacyPublication
                && (current == null || !TRANSITIONS.get(current).contains(target))) {
            throw invalidTransition();
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (target == Status.ACTIVE) {
            requirePublicFields(job, now);
            if (!PublicJob.hasReviewedContent(job)
                    || (!hasEmailRecipient(job) && job.getPublicApplicationUrl() == null)) {
                throw new ApiFailure(422, "job_not_publishable",
                        "Publication requires approved public content and a usable application method.");
            }
            job.setVisibility(job.getVisibility() == null ? null : job.getVisibility().strip());
        }
        job.setStatus(target.name());
        JobPost saved = modify(job);
        if (target == Status.ACTIVE && saved.getPublishedAt() == null) {
            Instant visible = now.plus(EXCLUSIVITY);
            if (jobPostRepository.recordPublication(saved.getId(), now.atOffset(ZoneOffset.UTC),
                    visible.atOffset(ZoneOffset.UTC)) != 1) {
                throw staleJob(null);
            }
            saved.setPublishedAt(now);
            saved.setPublicVisibleAt(visible);
        }
        return saved;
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
            job.setVisibility(request.getVisibility() == null ? null : request.getVisibility().strip());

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

    private static void requirePublicFields(JobPost job, Instant now) {
        PublicJob publicJob = PublicJob.from(job);
        if (!hasPublicVisibility(job) || publicJob.jobTitle() == null || publicJob.companyName() == null) {
            throw new ApiFailure(422, "job_not_publishable", "Publication requires public visibility and safe job and company names.");
        }
        if (!deadlineOpen(job, now)) {
            throw new ApiFailure(422, "job_not_publishable", "Publication requires an unexpired ISO application deadline or no deadline.");
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<JobPost> getAllJobPosts() {
        var jobs = jobPostRepository.findAll();
        if (!jobs.isEmpty()) {
            attachPublications(jobs, jobPostRepository.findPublications(jobs.stream().map(JobPost::getId).toList()));
        }
        return jobs;
    }

    public record Discovery(List<PublicJob> jobs, long total) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Discovery discover(int page, int size) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var utc = now.atOffset(ZoneOffset.UTC);
        String today = utc.toLocalDate().toString();
        var publications = jobPostRepository.discover(utc, today, size, (long) page * size);
        if (publications.isEmpty()) {
            return new Discovery(List.of(), page == 0 ? 0 : jobPostRepository.countDiscoverable(utc, today));
        }
        var ids = publications.stream().map(JobPostRepository.Publication::getId).toList();
        var jobs = attachPublications(jobPostRepository.findAllById(ids), publications);
        return new Discovery(ids.stream().map(jobs::get).map(job -> PublicJob.summary(job, now)).toList(),
                jobPostRepository.countDiscoverable(utc, today));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public JobPost getJobPostById(UUID id) {
        JobPost job = jobPostRepository.findById(id).orElseThrow(JobPostService::notFound);
        attachPublications(List.of(job), jobPostRepository.findPublications(List.of(id)));
        return job;
    }

    private static Map<UUID, JobPost> attachPublications(Collection<JobPost> jobs,
            List<JobPostRepository.Publication> publications) {
        Map<UUID, JobPost> byId = new HashMap<>();
        jobs.forEach(job -> byId.put(job.getId(), job));
        for (var publication : publications) {
            JobPost job = byId.get(publication.getId());
            job.setPublishedAt(Instant.parse(publication.getPublishedAt()));
            job.setPublicVisibleAt(Instant.parse(publication.getPublicVisibleAt()));
        }
        return byId;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PublicJob publicDetail(UUID id) {
        JobPost job = getJobPostById(id);
        if (!isPublic(job)) {
            throw notFound();
        }
        return PublicJob.detail(job, clock.instant());
    }

    public Instant now() {
        return clock.instant();
    }

    private static ApiFailure notFound() {
        return new ApiFailure(404, "job_not_found", "The requested job could not be found.");
    }

    public static boolean isPublic(JobPost job) {
        return job != null && job.getPublishedAt() != null && job.getPublicVisibleAt() != null
                && ("ACTIVE".equals(job.getStatus()) || "CLOSED".equals(job.getStatus()) || "EXPIRED".equals(job.getStatus()))
                && hasPublicVisibility(job) && PublicJob.hasReviewedContent(job);
    }

    public static boolean isOpen(JobPost job, Instant now) {
        return isPublic(job) && "ACTIVE".equals(job.getStatus()) && deadlineOpen(job, now);
    }

    public static boolean isDiscoverable(JobPost job, Instant now) {
        return isOpen(job, now) && !now.isBefore(job.getPublicVisibleAt());
    }

    public static boolean hasEmailRecipient(JobPost job) {
        try {
            EmailInput.mailbox(job.getHrEmail());
            return true;
        } catch (AddressException invalid) {
            return false;
        }
    }

    private static boolean deadlineOpen(JobPost job, Instant now) {
        String raw = job.getApplicationDeadline();
        String deadline = PublicJob.deadline(raw);
        return raw == null || (deadline != null
                && !LocalDate.parse(deadline).isBefore(now.atOffset(ZoneOffset.UTC).toLocalDate()));
    }

    private static boolean hasPublicVisibility(JobPost job) {
        String visibility = job.getVisibility();
        return visibility == null || visibility.isBlank()
                || "PUBLIC".equalsIgnoreCase(visibility.strip()) || "ANYONE".equalsIgnoreCase(visibility.strip());
    }
}