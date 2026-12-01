package com.pdk.job.controller;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.pdk.job.dto.JobImport;
import com.pdk.job.service.JobPostService.JobIngestionService;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/admin/job-posts/import")
public class JobImportController {
    static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
    private final JobIngestionService ingestion;
    private final JsonMapper mapper;

    public JobImportController(JobIngestionService ingestion, JsonMapper mapper) {
        this.ingestion = ingestion;
        this.mapper = mapper;
    }

    @PostMapping(path = "/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JobImport.Response> preview(HttpServletRequest request) throws IOException {
        return response(request, true);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JobImport.Response> execute(HttpServletRequest request) throws IOException {
        return response(request, false);
    }

    private ResponseEntity<JobImport.Response> response(HttpServletRequest request, boolean preview) throws IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            throw oversized();
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw oversized();
        }
        JobImport.Request batch;
        try {
            var tree = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(body);
            if (!tree.isObject() || !tree.has("jobs") || !tree.get("jobs").isArray() || tree.size() != 1) {
                throw malformed();
            }
            batch = mapper.treeToValue(tree, JobImport.Request.class);
        } catch (JacksonException invalid) {
            throw malformed();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ingestion.process(batch, preview));
    }

    private static ApiFailure malformed() {
        return new ApiFailure(400, "invalid_import_request", "Supply a JSON object with a jobs array.");
    }

    private static ApiFailure oversized() {
        return new ApiFailure(413, "import_too_large", "The import request exceeds 2 MiB.");
    }
}
