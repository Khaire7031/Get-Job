package com.pdk.job.service.JobPostService;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.CreateJobRequest;
import com.pdk.job.dto.JobImport.*;
import com.pdk.job.dto.PublicJob;
import com.pdk.job.repository.JobPostRepository;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;

@Service
public class JobIngestionService {
    private record ValidatedRow(int number, CreateJobRequest request, List<FieldError> errors) {}

    private final JobPostRepository repository;
    private final JobPostService jobs;
    private final Validator validator;
    private final JsonMapper mapper;
    private final TransactionTemplate rowTransaction;
    private final int limit;

    public JobIngestionService(JobPostRepository repository, JobPostService jobs, Validator validator,
            JsonMapper mapper, PlatformTransactionManager transactions,
            @Value("${gjn.jobs.import-limit:100}") int limit) {
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Job import limit must be between 1 and 100.");
        }
        this.repository = repository;
        this.jobs = jobs;
        this.validator = validator;
        this.mapper = mapper.rebuild().withCoercionConfig(String.class, config -> config
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail)).build();
        this.limit = limit;
        rowTransaction = new TransactionTemplate(transactions);
        rowTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Response process(Request batch, boolean preview) {
        if (batch == null || batch.jobs() == null || batch.jobs().isEmpty() || batch.jobs().size() > limit) {
            throw new ApiFailure(400, "invalid_batch_size", "Supply between 1 and " + limit + " jobs.");
        }
        List<ValidatedRow> rows = new ArrayList<>();
        Set<String> urls = new HashSet<>();
        for (int index = 0; index < batch.jobs().size(); index++) {
            ValidatedRow row = validate(index + 1, batch.jobs().get(index));
            rows.add(row);
            if (row.errors().isEmpty() && row.request().getPostUrl() != null) {
                urls.add(row.request().getPostUrl());
            }
        }

        Set<String> existing = urls.isEmpty() ? Set.of() : new HashSet<>(repository.findExistingPostUrls(urls));
        Set<String> seen = new HashSet<>();
        List<Row> results = rows.stream().map(row -> processRow(row, existing, seen, preview)).toList();
        var counts = new EnumMap<Outcome, Long>(Outcome.class);
        results.forEach(row -> counts.merge(row.outcome(), 1L, Long::sum));
        return new Response(new Summary(results.size(), counts.getOrDefault(Outcome.READY, 0L),
                counts.getOrDefault(Outcome.CREATED, 0L), counts.getOrDefault(Outcome.INVALID, 0L),
                counts.getOrDefault(Outcome.DUPLICATE_IN_BATCH, 0L) + counts.getOrDefault(Outcome.DUPLICATE_EXISTING, 0L),
                counts.getOrDefault(Outcome.CONFLICT, 0L), counts.getOrDefault(Outcome.FAILED, 0L)), results);
    }

    private ValidatedRow validate(int number, JsonNode node) {
        if (node == null || !node.isObject()) {
            return invalid(number, "row", "expected_object");
        }
        if (node.has("status") && (!node.get("status").isString() || !"DRAFT".equals(node.get("status").asString()))) {
            return invalid(number, "status", "draft_required");
        }
        CreateJobRequest request;
        try {
            request = mapper.treeToValue(node, CreateJobRequest.class);
        } catch (JacksonException invalid) {
            return invalid(number, "row", "unsupported_field_or_type");
        }
        List<FieldError> errors = validator.validate(request).stream()
                .map(error -> new FieldError(error.getPropertyPath().toString(),
                        switch (error.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName()) {
                            case "NotNull", "NotBlank" -> "required";
                            case "Size" -> "size";
                            default -> "format";
                        }))
                .distinct().sorted(Comparator.comparing(FieldError::field).thenComparing(FieldError::code))
                .limit(12).toList();
        if (!errors.isEmpty()) {
            return new ValidatedRow(number, null, errors);
        }
        String contact = request.invalidContactField();
        if (contact != null) {
            return invalid(number, contact, "invalid_contact");
        }
        if (request.getApplicationDeadline() != null && PublicJob.deadline(request.getApplicationDeadline()) == null) {
            return invalid(number, "applicationDeadline", "invalid_date");
        }
        request.setStatus("DRAFT");
        return new ValidatedRow(number, request, List.of());
    }

    private static ValidatedRow invalid(int number, String field, String code) {
        return new ValidatedRow(number, null, List.of(new FieldError(field, code)));
    }

    private Row processRow(ValidatedRow row, Set<String> existing, Set<String> seen, boolean preview) {
        int number = row.number();
        if (!row.errors().isEmpty()) {
            return new Row(number, Outcome.INVALID, row.errors(), null, null);
        }
        String url = row.request().getPostUrl();
        if (url != null && !seen.add(url)) {
            return new Row(number, Outcome.DUPLICATE_IN_BATCH);
        }
        if (url != null && existing.contains(url)) {
            return new Row(number, Outcome.DUPLICATE_EXISTING);
        }
        if (preview) {
            return new Row(number, Outcome.READY);
        }
        try {
            var job = rowTransaction.execute(transaction -> jobs.createJobPost(row.request()));
            return new Row(number, Outcome.CREATED, List.of(), job.getId(), job.getStatus());
        } catch (ApiFailure failure) {
            if ("duplicate_job".equals(failure.code())) {
                return new Row(number, Outcome.CONFLICT);
            }
            throw failure;
        } catch (DataIntegrityViolationException rejected) {
            return new Row(number, Outcome.FAILED, List.of(new FieldError("row", "persistence_constraint")), null, null);
        }
    }
}
