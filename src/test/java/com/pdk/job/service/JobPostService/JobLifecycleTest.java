package com.pdk.job.service.JobPostService;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.CreateJobRequest;
import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.dto.JobStatusRequest.Status;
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
    private final JobPostService service = new JobPostService(repository, JsonMapper.builder().build());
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
        assertThat(service.changeStatus(id, 7, target).getStatus()).isEqualTo(target.name());
        assertThat(job.getUpdatedAt()).isAfter(created);
        verify(repository).saveAndFlush(job);
    }

    @ParameterizedTest
    @CsvSource({"DRAFT,CLOSED", "ACTIVE,DRAFT", "CLOSED,EXPIRED", "ARCHIVED,ACTIVE", "legacy,ACTIVE"})
    void rejectsInvalidTransitions(String current, Status target) {
        job.setStatus(current);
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

    private static void expectFailure(String code, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ApiFailure.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }
}
