package com.pdk.job.service.JobPostService;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.repository.JobPostRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class JobPostServiceTest {
    private static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final String URL = "https://example.com/jobs/one";
    private static final String DUPLICATE = "This LinkedIn post has already been added.";
    private final JobPostRepository repository = mock(JobPostRepository.class);
    private final JobPostService service = new JobPostService(repository, JsonMapper.builder().build(), java.time.Clock.systemUTC());

    @Test
    void mapsRequestAndReturnsRepositoryAssignedIdWithDraftStatusAndTimestamps() {
        var request = new JobPostRequestDTO();
        request.setSourcePlatform("Example Board");
        request.setPostUrl(URL);
        request.setPostedByName("Jordan Example");
        request.setCompanyName("Example Labs");
        request.setJobTitle("Engineer");
        request.setJobDescription("Build software");
        request.setHrEmail("recruiter@example.com");
        request.setApplicationEmail("applications@example.com");
        request.setKeySkills(List.of("Java", "SQL"));
        request.setHashtags(List.of("hiring"));
        var contact = new JobPostRequestDTO.AdditionalContact();
        contact.setEmail("alternate@example.com");
        request.setAdditionalContacts(List.of(contact));
        when(repository.saveAndFlush(any(JobPost.class))).thenAnswer(call -> {
            JobPost job = call.getArgument(0);
            assertThat(job.getId()).isNull();
            job.setId(ID);
            return job;
        });

        JobPost saved = service.createJobPost(request);

        assertThat(saved.getId()).isEqualTo(ID);
        assertThat(saved.getStatus()).isEqualTo("DRAFT");
        assertThat(saved.getCreatedAt()).isInstanceOf(LocalDateTime.class).isEqualTo(saved.getUpdatedAt());
        assertThat(saved.getSourcePlatform()).isEqualTo("Example Board");
        assertThat(saved.getPostUrl()).isEqualTo(URL);
        assertThat(saved.getPostedByName()).isEqualTo("Jordan Example");
        assertThat(saved.getCompanyName()).isEqualTo("Example Labs");
        assertThat(saved.getJobTitle()).isEqualTo("Engineer");
        assertThat(saved.getJobDescription()).isEqualTo("Build software");
        assertThat(saved.getHrEmail()).isEqualTo("recruiter@example.com");
        assertThat(saved.getApplicationEmail()).isEqualTo("applications@example.com");
        assertThat(saved.getKeySkills()).isEqualTo("[\"Java\",\"SQL\"]");
        assertThat(saved.getHashtags()).isEqualTo("[\"hiring\"]");
        var contacts = JsonMapper.builder().build().readTree(saved.getAdditionalContacts());
        assertThat(contacts.isArray()).isTrue();
        assertThat(contacts.size()).isEqualTo(1);
        assertThat(contacts.get(0).get("email").asString()).isEqualTo("alternate@example.com");
        var calls = inOrder(repository);
        calls.verify(repository).existsByPostUrl(URL);
        calls.verify(repository).saveAndFlush(saved);
    }

    @Test
    void savesNullableUrlAndOptionalFieldsWithoutDuplicateLookup() {
        when(repository.saveAndFlush(any(JobPost.class))).thenAnswer(call -> call.getArgument(0));

        JobPost saved = service.createJobPost(new JobPostRequestDTO());

        assertThat(saved.getPostUrl()).isNull();
        assertThat(saved.getPostImageUrl()).isNull();
        assertThat(saved.getApplicationEmail()).isNull();
        assertThat(saved.getKeySkills()).isEqualTo("null");
        assertThat(saved.getHashtags()).isEqualTo("null");
        assertThat(saved.getAdditionalContacts()).isEqualTo("null");
        verify(repository).saveAndFlush(saved);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void rejectsDuplicateUrlBeforeInserting() {
        var request = new JobPostRequestDTO();
        request.setPostUrl(URL);
        when(repository.existsByPostUrl(URL)).thenReturn(true);

        assertThatThrownBy(() -> service.createJobPost(request))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(DUPLICATE);
        verify(repository).existsByPostUrl(URL);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void mapsPostUrlConstraintViolationToExistingConflictMessage() {
        DataIntegrityViolationException failure = duplicateViolation("uq_job_posts_post_url");
        when(repository.saveAndFlush(any(JobPost.class))).thenThrow(failure);

        IllegalArgumentException conflict = assertThrows(IllegalArgumentException.class,
                () -> service.createJobPost(new JobPostRequestDTO()));
        assertEquals(DUPLICATE, conflict.getMessage());
        assertSame(failure, conflict.getCause());
    }

    @Test
    void propagatesOtherUniqueConstraintViolations() {
        DataIntegrityViolationException failure = duplicateViolation("job_posts_pkey");
        when(repository.saveAndFlush(any(JobPost.class))).thenThrow(failure);

        assertSame(failure, assertThrows(DataIntegrityViolationException.class,
                () -> service.createJobPost(new JobPostRequestDTO())));
    }

    @Test
    void wrapsUnexpectedRepositorySaveFailureAndRetainsCause() {
        var failure = new DataAccessResourceFailureException("Mock database unavailable");
        when(repository.saveAndFlush(any(JobPost.class))).thenThrow(failure);

        assertThatThrownBy(() -> service.createJobPost(new JobPostRequestDTO()))
                .isExactlyInstanceOf(RuntimeException.class).hasMessage("Unable to save job post.")
                .hasCause(failure);
        verify(repository).saveAndFlush(any(JobPost.class));
    }

    @Test
    void wrapsSerializationFailureBeforeSaving() {
        var request = new JobPostRequestDTO();
        request.setKeySkills(List.of("Java"));
        var mapper = mock(JsonMapper.class);
        var failure = new IllegalStateException("Mock JSON serialization failed");
        when(mapper.writeValueAsString(request.getKeySkills())).thenThrow(failure);
        var failingService = new JobPostService(repository, mapper, java.time.Clock.systemUTC());

        assertThatThrownBy(() -> failingService.createJobPost(request))
                .isExactlyInstanceOf(RuntimeException.class).hasMessage("Unable to save job post.")
                .hasCause(failure);
        verifyNoInteractions(repository);
    }

    @Test
    void returnsJobForMatchingUuid() {
        var job = new JobPost();
        job.setId(ID);
        when(repository.findById(ID)).thenReturn(Optional.of(job));

        assertThat(service.getJobPostById(ID)).isSameAs(job);
        verify(repository).findById(ID);
    }

    @Test
    void reportsMissingUuid() {
        when(repository.findById(ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getJobPostById(ID))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The requested job could not be found.");
        verify(repository).findById(ID);
    }

    @Test
    void returnsEmptyListWhenRepositoryHasNoJobs() {
        when(repository.findAll()).thenReturn(List.of());

        assertThat(service.getAllJobPosts()).isEmpty();
        verify(repository).findAll();
    }

    @Test
    void returnsAllJobsInRepositoryOrder() {
        var first = new JobPost();
        var second = new JobPost();
        first.setId(ID);
        second.setId(UUID.randomUUID());
        when(repository.findAll()).thenReturn(List.of(first, second));

        assertThat(service.getAllJobPosts()).containsExactly(first, second);
        verify(repository).findAll();
    }

    private DataIntegrityViolationException duplicateViolation(String constraint) {
        return new DataIntegrityViolationException("Insert failed",
                new ConstraintViolationException("Unique constraint",
                        new SQLException("Duplicate key", "23505"), constraint));
    }
}
