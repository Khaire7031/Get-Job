package com.pdk.job.service.JobPostService;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.CreateJobRequest;
import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.dto.JobStatusRequest.Status;
import com.pdk.job.dto.PublicJob;
import com.pdk.job.dto.PublicJobContent;
import com.pdk.job.entity.JobPost;
import com.pdk.job.repository.JobPostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.OptimisticLockingFailureException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobLifecycleTest {
    private final JobPostRepository repository = mock(JobPostRepository.class);
    private static final java.time.Instant NOW = java.time.Instant.parse("2026-11-01T12:00:00Z");
    private final JobPostService service = new JobPostService(repository, JsonMapper.builder().build(),
            java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
    private final UUID id = UUID.randomUUID();
    private final LocalDateTime created = LocalDateTime.of(2025, 1, 2, 0, 0);
    private final JobPost job = new JobPost();

    @BeforeEach
    void prepareRecord() {
        job.setId(id);
        job.setVersion(7);
        job.setStatus("DRAFT");
        job.setCreatedAt(created);
        job.setUpdatedAt(created);
        job.setCompanyName("Synthetic Labs");
        job.setJobTitle("Engineer");
        when(repository.findById(id)).thenReturn(Optional.of(job));
        when(repository.saveAndFlush(any(JobPost.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void reviewPreservesDraftAndPrivateSourceAndReplacementClearsApproval() {
        job.setJobDescription("Private original notes");
        var content = new PublicJobContent("Build Spring services.", "Submit a resume through the portal.",
                "https://careers.example.com/jobs/engineer", "https://www.linkedin.com/company/synthetic-labs/");
        service.reviewPublicContent(id, 7, content);
        assertThat(job.getJobDescription()).isEqualTo("Private original notes");
        assertThat(job.getUpdatedAt()).isAfter(created);
        assertThat(JobPostService.isPublic(job)).isFalse();
        assertThat(PublicJob.from(job).publicJobDescription()).isNull();
        when(repository.recordPublication(eq(id), any(), any())).thenReturn(1);
        service.changeStatus(id, 7, Status.ACTIVE);
        assertThat(job.getPublishedAt()).isEqualTo(NOW);
        assertThat(job.getPublicVisibleAt()).isEqualTo(NOW.plus(java.time.Duration.ofHours(72)));
        service.changeStatus(id, 7, Status.ACTIVE);
        verify(repository, times(1)).recordPublication(eq(id), any(), any());
        for (var elapsed : java.util.List.of(java.time.Duration.ZERO, java.time.Duration.ofHours(24),
                java.time.Duration.ofHours(48), java.time.Duration.ofHours(72).minusNanos(1))) {
            var at = NOW.plus(elapsed);
            assertThat(PublicJob.detail(job, at).earlyAccess()).isTrue();
            assertThat(JobPostService.isDiscoverable(job, at)).isFalse();
        }
        assertThat(JobPostService.isDiscoverable(job, job.getPublicVisibleAt())).isTrue();
        assertThat(JobPostService.isDiscoverable(job, job.getPublicVisibleAt().plusNanos(1))).isTrue();
        assertThat(java.time.Duration.between(NOW.atZone(java.time.ZoneId.of("Asia/Kolkata")),
                job.getPublicVisibleAt().atZone(java.time.ZoneId.of("Asia/Kolkata")))).isEqualTo(java.time.Duration.ofHours(72));
        assertThat(PublicJob.detail(job).publicApplicationUrl()).isEqualTo(content.publicApplicationUrl());
        var replacement = new JobPostRequestDTO();
        replacement.setJobTitle("Engineer");
        replacement.setCompanyName("Synthetic Labs");
        service.replaceJob(id, 7, replacement);
        assertThat(job.getPublicJobDescription()).isNull();
        assertThat(job.getPublicApplicationInstructions()).isNull();
        assertThat(job.getPublicApplicationUrl()).isNull();
        assertThat(job.getPublicCompanyUrl()).isNull();
        assertThat(job.getPublishedAt()).isEqualTo(NOW);
        assertThat(JobPostService.isPublic(job)).isFalse();
    }

    @Test
    void rejectsStaleArchivedAndKnownPrivatePublicContent() {
        var content = new PublicJobContent("Build services.", "Submit a resume.", null, null);
        expectFailure("stale_job", () -> service.reviewPublicContent(id, 6, content));
        job.setHrName("Synthetic Recruiter");
        expectFailure("unsafe_public_content", () -> service.reviewPublicContent(id, 7,
                new PublicJobContent("Work with Synthetic Recruiter.", "Submit a resume.", null, null)));
        job.setStatus("ARCHIVED");
        expectFailure("invalid_job_transition", () -> service.reviewPublicContent(id, 7, content));
        verify(repository, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @CsvSource({"'Call 555 123 4567'", "'private@example.com'", "'<script>unsafe</script>'",
            "'View https://example.com'", "'Ask for the hiring manager\u202E'",
            "'Send to synthetic at example dot invalid'", "'Use synthetic (AT) example (DOT) invalid'",
            "'Send a reply to 555/123/4567'"})
    void rejectsContactDetailsControlsAndMarkupInReviewedText(String text) {
        expectFailure("unsafe_public_content", () -> service.reviewPublicContent(id, 7,
                new PublicJobContent("Build services.", text, null, null)));
    }

    @ParameterizedTest
    @CsvSource({"http://example.com/careers", "javascript:alert", "https://fake@careers.example.com/jobs",
            "https://www.linkedin.com/in/synthetic-user", "https://linkedin.com.example.com/jobs/view/123",
            "https://example.com/jobs?redirect=https://other.example.com", "https://wa.me/123456789",
            "https://127.0.0.1/jobs", "https://example.com/a/../redirect", "https://example.com/careers#example",
            "https://example.com/%70rofile/synthetic"})
    void rejectsUnsafeReviewedLinks(String url) {
        expectFailure("unsafe_public_content", () -> service.reviewPublicContent(id, 7,
                new PublicJobContent("Build services.", "Submit a resume.", url, null)));
    }

    @Test
    void createsExplicitDraftWithPrivateVisibilityAndUnsuitableDeadline() {
        var draft = new CreateJobRequest();
        draft.setCompanyName("Synthetic Labs");
        draft.setJobTitle("Engineer");
        draft.setStatus("DRAFT");
        draft.setVisibility("PRIVATE");
        draft.setApplicationDeadline("2020-01-01");
        JobPost saved = service.createJobPost(draft);
        assertThat(saved.getStatus()).isEqualTo("DRAFT");
        assertThat(JobPostService.isPublic(saved)).isFalse();
    }

    @Test
    void replacesFieldsWithStableIdentityAndOwnUrl() {
        String url = "https://example.invalid/jobs/example";
        job.setPostUrl(url);
        job.setHrEmail("private@example.invalid");
        var request = new JobPostRequestDTO();
        request.setJobTitle("Platform Engineer");
        request.setCompanyName("Synthetic Labs");
        request.setPostUrl(url);

        assertThat(service.replaceJob(id, 7, request)).isSameAs(job);
        assertThat(job.getId()).isEqualTo(id);
        assertThat(job.getCreatedAt()).isEqualTo(created);
        assertThat(job.getUpdatedAt()).isAfter(created);
        assertThat(job.getPostUrl()).isEqualTo(url);
        assertThat(job.getJobTitle()).isEqualTo("Platform Engineer");
        assertThat(job.getHrEmail()).isNull();
        assertThat(job.getStatus()).isEqualTo("DRAFT");
        verify(repository).saveAndFlush(job);
    }

    @Test
    void rejectsMissingAndStaleRecordsBeforeSaving() {
        expectFailure("job_not_found", () -> service.replaceJob(UUID.randomUUID(), 7, new JobPostRequestDTO()));
        expectFailure("stale_job", () -> service.replaceJob(id, 6, new JobPostRequestDTO()));
        expectFailure("stale_job", () -> service.changeStatus(id, 6, Status.ARCHIVED));
        verify(repository, never()).saveAndFlush(any());
        assertThat(job.getJobTitle()).isEqualTo("Engineer");
        assertThat(job.getStatus()).isEqualTo("DRAFT");
    }

    @Test
    void mapsConcurrentJpaUpdateConflict() {
        when(repository.saveAndFlush(job)).thenThrow(new OptimisticLockingFailureException("Synthetic race"));
        expectFailure("stale_job", () -> service.changeStatus(id, 7, Status.ARCHIVED));
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,ACTIVE", "DRAFT,ARCHIVED", "ACTIVE,CLOSED", "ACTIVE,EXPIRED", "ACTIVE,ARCHIVED",
            "CLOSED,ACTIVE", "CLOSED,ARCHIVED", "EXPIRED,ACTIVE", "EXPIRED,ARCHIVED", "legacy,ARCHIVED"})
    void acceptsLifecycleTransitions(String current, Status target) {
        job.setStatus(current);
        if (target == Status.ACTIVE) {
            reviewedEmailJob();
            when(repository.recordPublication(eq(id), any(), any())).thenReturn(1);
        }
        assertThat(service.changeStatus(id, 7, target).getStatus()).isEqualTo(target.name());
        assertThat(job.getUpdatedAt()).isAfter(created);
        verify(repository).saveAndFlush(job);
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,CLOSED", "ACTIVE,DRAFT", "CLOSED,EXPIRED", "ARCHIVED,ACTIVE", "legacy,ACTIVE"})
    void rejectsInvalidTransitions(String current, Status target) {
        job.setStatus(current);
        if (target == Status.ACTIVE) {
            reviewedEmailJob();
            when(repository.recordPublication(eq(id), any(), any())).thenReturn(1);
        }
        expectFailure("invalid_job_transition", () -> service.changeStatus(id, 7, target));
        assertThat(job.getStatus()).isEqualTo(current);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void repeatedArchiveIsUnchangedAndArchivedRecordsCannotBeReplaced() {
        job.setStatus("ARCHIVED");
        assertThat(service.changeStatus(id, 7, Status.ARCHIVED)).isSameAs(job);
        assertThat(job.getUpdatedAt()).isEqualTo(created);
        assertThat(JobPostService.isPublic(job)).isFalse();
        expectFailure("invalid_job_transition", () -> service.replaceJob(id, 7, new JobPostRequestDTO()));
        verify(repository, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @CsvSource({"PRIVATE,,Engineer", "ANYONE,2020-01-01,Engineer", "PUBLIC,2099-02-31,Engineer",
            "PUBLIC,,recruiter@example.invalid"})
    void rejectsIneligiblePublication(String visibility, String deadline, String title) {
        job.setVisibility(visibility);
        job.setApplicationDeadline(deadline);
        job.setJobTitle(title);
        expectFailure("job_not_publishable", () -> service.changeStatus(id, 7, Status.ACTIVE));
        assertThat(job.getStatus()).isEqualTo("DRAFT");
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void permitsReopeningWithFutureDeadline() {
        job.setStatus("EXPIRED");
        reviewedEmailJob();
        job.setPublishedAt(NOW.minus(java.time.Duration.ofDays(10)));
        job.setPublicVisibleAt(NOW.minus(java.time.Duration.ofDays(7)));
        job.setVisibility("ANYONE");
        job.setApplicationDeadline("2099-02-28");
        assertThat(JobPostService.isPublic(service.changeStatus(id, 7, Status.ACTIVE))).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"PUBLIC,2020-01-01,Engineer", "PUBLIC,,recruiter@example.invalid",
            "ANYONE,2020-01-01,Engineer", ",2020-01-01,Engineer"})
    void rejectsReplacementThatWouldLeaveActiveJobPublicAndIneligible(
            String visibility, String deadline, String title) {
        job.setStatus("ACTIVE");
        job.setVisibility("PRIVATE");
        var replacement = new JobPostRequestDTO();
        replacement.setCompanyName("Synthetic Labs");
        replacement.setJobTitle(title);
        replacement.setVisibility(visibility);
        replacement.setApplicationDeadline(deadline);
        expectFailure("job_not_publishable", () -> service.replaceJob(id, 7, replacement));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void activeJobCanBeHiddenAndNullLegacyStatusCanBeArchived() {
        job.setStatus("ACTIVE");
        var replacement = new JobPostRequestDTO();
        replacement.setCompanyName("Synthetic Labs");
        replacement.setJobTitle("Engineer");
        replacement.setVisibility("PRIVATE");
        assertThat(JobPostService.isPublic(service.replaceJob(id, 7, replacement))).isFalse();
        job.setStatus(null);
        assertThat(service.changeStatus(id, 7, Status.ARCHIVED).getStatus()).isEqualTo("ARCHIVED");
    }

    @Test
    void rejectsActiveCreationAndUnreviewedPublication() {
        var request = new CreateJobRequest();
        request.setStatus("ACTIVE");
        expectFailure("job_not_publishable", () -> service.createJobPost(request));
        expectFailure("job_not_publishable", () -> service.changeStatus(id, 7, Status.ACTIVE));
        verify(repository, never()).saveAndFlush(any());
    }

    private void reviewedEmailJob() {
        job.setPublicJobDescription("Build Spring services.");
        job.setPublicApplicationInstructions("Submit a resume.");
        job.setHrEmail("recruiter@example.invalid");
    }

    private static void expectFailure(String code, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ApiFailure.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }
}
