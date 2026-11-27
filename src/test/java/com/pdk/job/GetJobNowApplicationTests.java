package com.pdk.job;

import java.sql.SQLException;

import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.repository.JobPostRepository;
import com.pdk.job.service.JobPostService.JobPostService;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GetJobNowApplicationTests {
    private final JobPostRepository repository = mock(JobPostRepository.class);
    private final JobPostService service = new JobPostService(repository, JsonMapper.builder().build());

    @Test
    void mapsPostUrlConstraintViolationToExistingConflictMessage() {
        DataIntegrityViolationException failure = duplicateViolation("uq_job_posts_post_url");
        when(repository.saveAndFlush(any(JobPost.class))).thenThrow(failure);

        IllegalArgumentException conflict = assertThrows(IllegalArgumentException.class,
                () -> service.createJobPost(new JobPostRequestDTO()));
        assertEquals("This LinkedIn post has already been added.", conflict.getMessage());
    }

    @Test
    void propagatesOtherUniqueConstraintViolations() {
        DataIntegrityViolationException failure = duplicateViolation("job_posts_pkey");
        when(repository.saveAndFlush(any(JobPost.class))).thenThrow(failure);

        assertSame(failure, assertThrows(DataIntegrityViolationException.class,
                () -> service.createJobPost(new JobPostRequestDTO())));
    }

    private DataIntegrityViolationException duplicateViolation(String constraint) {
        return new DataIntegrityViolationException("Insert failed",
                new ConstraintViolationException("Unique constraint",
                        new SQLException("Duplicate key", "23505"), constraint));
    }
}
