package com.pdk.job.service.JobPostService;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.JobImport.Outcome;
import com.pdk.job.dto.JobImport.Request;
import com.pdk.job.entity.JobPost;
import com.pdk.job.repository.JobPostRepository;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JobIngestionServiceTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final JobPostRepository repository = mock(JobPostRepository.class);
    private final JobPostService jobs = mock(JobPostService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);

    @Test
    void previewValidatesBeforeSelectingFirstDuplicateAndNeverWrites() {
        String source = "https://example.com/jobs/a";
        String existing = "https://example.com/jobs/existing";
        when(repository.findExistingPostUrls(Set.of(source, existing))).thenReturn(List.of(existing));
        var response = process(true, "{\"postUrl\":\"" + source + "\"}", row(source),
                row(source), row(existing), row(null), row(null));
        assertEquals(List.of(Outcome.INVALID, Outcome.READY, Outcome.DUPLICATE_IN_BATCH,
                Outcome.DUPLICATE_EXISTING, Outcome.READY, Outcome.READY), outcomes(response));
        assertEquals(1, response.results().get(0).rowNumber());
        assertEquals("companyName", response.results().get(0).errors().get(0).field());
        assertEquals(6, response.summary().total());
        assertEquals(3, response.summary().ready());
        assertEquals(2, response.summary().duplicate());
        verifyNoInteractions(jobs, transactions);
    }

    @Test
    void rejectsInvalidRowsWithBoundedErrorsAndNoReads() {
        var response = process(false, "null", "[]", with("\"status\":\"ACTIVE\""),
                with("\"id\":\"protected\""), with("\"publicJobDescription\":\"protected\""),
                with("\"hrEmail\":\"not-a-mailbox\""), with("\"postUrl\":\"javascript:bad\""),
                with("\"location\":\"" + "x".repeat(241) + "\""),
                with("\"keySkills\":[" + String.join(",", java.util.Collections.nCopies(101, "\"Java\"")) + "]"),
                with("\"applicationDeadline\":\"2026-02-30\""));
        assertEquals(10, response.summary().invalid());
        assertTrue(response.results().stream().allMatch(row -> row.errors().size() <= 12));
        assertEquals("invalid_date", response.results().get(9).errors().get(0).code());
        verifyNoInteractions(repository, jobs, transactions);
    }

    @Test
    void boundsBatchSizeAndAcceptsConfiguredMaximum() {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var service = new JobIngestionService(repository, jobs, validation.getValidator(), mapper, transactions, 100);
            assertThrows(ApiFailure.class, () -> service.process(null, true));
            assertThrows(ApiFailure.class, () -> service.process(new Request(null), true));
            assertThrows(ApiFailure.class, () -> service.process(new Request(List.of()), true));
            List<JsonNode> rows = IntStream.range(0, 101).mapToObj(i -> mapper.readTree(row(null))).toList();
            assertThrows(ApiFailure.class, () -> service.process(new Request(rows), false));
            assertEquals(100, service.process(new Request(rows.subList(0, 100)), true).summary().ready());
        }
        verifyNoInteractions(repository, jobs, transactions);
    }

    @Test
    void executesIndependentDraftTransactionsAndRollsBackFailedRows() {
        String source = "https://example.com/jobs/1";
        JobPost created = new JobPost();
        created.setId(UUID.randomUUID());
        created.setStatus("DRAFT");
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(jobs.createJobPost(any())).thenThrow(new DataIntegrityViolationException("private diagnostic"))
                .thenThrow(new ApiFailure(409, "duplicate_job", "duplicate"))
                .thenReturn(created);
        var response = process(false, "{}", row(null), row(source), row(source), row(null));
        assertEquals(List.of(Outcome.INVALID, Outcome.FAILED, Outcome.CONFLICT, Outcome.DUPLICATE_IN_BATCH,
                Outcome.CREATED), outcomes(response));
        assertEquals(created.getId(), response.results().get(4).jobId());
        assertEquals("DRAFT", response.results().get(4).status());
        assertEquals(1, response.summary().created());
        assertEquals(1, response.summary().conflict());
        assertEquals(1, response.summary().failed());
        verify(jobs, times(3)).createJobPost(argThat(request -> request instanceof com.pdk.job.dto.CreateJobRequest draft
                && "DRAFT".equals(draft.getStatus())));
        verify(transactions, times(3)).getTransaction(argThat(definition ->
                definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        verify(transactions, times(2)).rollback(transaction);
        verify(transactions).commit(transaction);
    }

    @Test
    void executionRechecksExistingUrlAndContinuesToAllowNullUrls() {
        String source = "https://example.com/jobs/1";
        when(repository.findExistingPostUrls(Set.of(source))).thenReturn(List.of(), List.of(source));
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(jobs.createJobPost(any())).thenReturn(new JobPost());
        assertEquals(Outcome.READY, process(true, row(source)).results().get(0).outcome());
        assertEquals(Outcome.DUPLICATE_EXISTING, process(false, row(source)).results().get(0).outcome());
        assertEquals(Outcome.CREATED, process(false, row(null)).results().get(0).outcome());
        assertEquals(Outcome.CREATED, process(false, row(null)).results().get(0).outcome());
        verify(transactions, times(2)).commit(transaction);
    }

    @Test
    void rejectsScalarCoercionsAndAdditionalProtectedFields() {
        var response = process(true,
                "{\"companyName\":\"Example Labs\",\"jobTitle\":123}",
                with("\"keySkills\":[true]"), with("\"additionalContacts\":[{\"name\":12.5}]"),
                with("\"status\":null"), with("\"version\":0"), with("\"approvedBy\":\"fake\""));
        assertEquals(6, response.summary().invalid());
        assertEquals("unsupported_field_or_type", response.results().get(0).errors().get(0).code());
        assertEquals("draft_required", response.results().get(3).errors().get(0).code());
        verifyNoInteractions(repository, jobs, transactions);
    }

    @Test
    void commitFailureNeverReturnsACreatedOutcomeOrStartsLaterRows() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(jobs.createJobPost(any())).thenReturn(new JobPost());
        doThrow(new org.springframework.transaction.TransactionSystemException("commit result unavailable"))
                .when(transactions).commit(transaction);
        assertThrows(org.springframework.transaction.TransactionSystemException.class,
                () -> process(false, row(null), row(null)));
        verify(jobs).createJobPost(any());
        verify(transactions).commit(transaction);
    }

    @Test
    void systemicFailurePropagatesAndStopsFurtherRows() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(jobs.createJobPost(any())).thenReturn(new JobPost())
                .thenThrow(new DataAccessResourceFailureException("offline"));
        assertThrows(DataAccessResourceFailureException.class, () -> process(false, row(null), row(null), row(null)));
        verify(jobs, times(2)).createJobPost(any());
        verify(transactions).rollback(transaction);
        verify(transactions).commit(transaction);
    }

    private com.pdk.job.dto.JobImport.Response process(boolean preview, String... rows) {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var service = new JobIngestionService(repository, jobs, validation.getValidator(), mapper, transactions, 100);
            return service.process(new Request(java.util.Arrays.stream(rows).map(mapper::readTree).toList()), preview);
        }
    }

    private static List<Outcome> outcomes(com.pdk.job.dto.JobImport.Response response) {
        return response.results().stream().map(com.pdk.job.dto.JobImport.Row::outcome).toList();
    }

    private static String row(String url) {
        return url == null ? "{\"jobTitle\":\"Engineer\",\"companyName\":\"Example Labs\"}"
                : with("\"postUrl\":\"" + url + "\"");
    }

    private static String with(String field) {
        return "{\"jobTitle\":\"Engineer\",\"companyName\":\"Example Labs\"," + field + "}";
    }
}
