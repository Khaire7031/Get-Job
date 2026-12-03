package com.pdk.job.controller;

import java.time.LocalDateTime;
import java.time.Instant;
import com.pdk.job.dto.PublicJob;
import java.util.List;
import java.util.UUID;

import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = JobPostController.class, properties = {
        "spring.config.location=optional:classpath:/mvc-test/", "spring.profiles.active=mvc-test"
})
class JobPostControllerTest {
    private static final String PATH = "/api/job-posts";
    private static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final String DUPLICATE = "This LinkedIn post has already been added.";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JobPostService service;

    @Test
    void createsJobAndReturnsCompleteResponseContract() throws Exception {
        var draft = job();
        draft.setStatus("DRAFT");
        draft.setPublishedAt(null);
        draft.setPublicVisibleAt(null);
        draft.setPublicJobDescription(null);
        draft.setPublicApplicationInstructions(null);
        when(service.createJobPost(any(JobPostRequestDTO.class))).thenReturn(draft);

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"jobTitle":"Engineer","companyName":"Example Labs","postUrl":null,"keySkills":["Java"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "id":"00000000-0000-4000-8000-000000000001",
                          "sourcePlatform":null,"postUrl":null,"originalPostText":null,"postImageUrl":null,
                          "postedByName":null,"postedByLinkedin":null,"postedByDesignation":null,
                          "postedByImageUrl":null,"postedDateText":null,"visibility":null,
                          "companyName":null,"companyLinkedinUrl":null,"companyWebsite":null,
                          "jobTitle":"Engineer","location":null,"workMode":null,"employmentType":null,
                          "experience":null,"salary":null,"domain":null,"project":null,"jobDescription":null,
                          "keySkills":"[\\"Java\\"]","hashtags":"[]","hrName":null,"hrFirstName":null,
                          "hrLastName":null,"hrDesignation":null,"hrLinkedinUrl":null,"hrEmail":null,
                          "additionalContacts":"[]","applicationEmail":null,"applicationUrl":null,
                          "applicationInstructions":null,"applicationDeadline":null,"status":"DRAFT",
                          "publishedAt":null,"publicVisibleAt":null,"earlyAccess":false,"publiclyDiscoverable":false,
                          "createdAt":"2025-01-02T03:04:05","updatedAt":"2025-01-02T03:04:05"
                        }
                        """, JsonCompareMode.STRICT));
        verify(service).createJobPost(argThat(request -> "Engineer".equals(request.getJobTitle())
                && request.getPostUrl() == null && List.of("Java").equals(request.getKeySkills())));
    }

    @Test
    void listsJobsAsJsonArray() throws Exception {
        list(job());

        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(ID.toString()));
    }

    @Test
    void suppressesContactLikeLabels() throws Exception {
        var publicJob = job();
        publicJob.setVisibility("ANYONE");
        publicJob.setJobTitle("Reach recruiter@example.com");
        publicJob.setCompanyName("Morgan Example");
        publicJob.setHrName("Morgan Example");
        publicJob.setHrFirstName("Morgan");
        var second = job();
        second.setVisibility("PUBLIC");
        second.setHrName(" ");
        second.setHrFirstName("Other");
        second.setHrLastName("Person");
        second.setCompanyName("Example Labs");
        var hidden = job();
        hidden.setVisibility("PRIVATE");
        var legacy = job();
        legacy.setVisibility(" ");
        list(publicJob, second, legacy);
        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].jobTitle").isEmpty()).andExpect(jsonPath("$[0].companyName").isEmpty())
                .andExpect(jsonPath("$[1].companyName").value("Example Labs"));
    }

    @Test
    void retrievesJobByUuid() throws Exception {
        detail(job());

        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(ID.toString()));
        verify(service).publicDetail(ID);
    }

    @Test
    void returnsProblemDetailForUnknownUuid() throws Exception {
        String message = "The requested job could not be found.";
        when(service.publicDetail(ID)).thenThrow(new ApiFailure(404, "job_not_found", message));

        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("job_not_found"));
    }

    @Test
    void rejectsMalformedUuidBeforeCallingService() throws Exception {
        mvc.perform(get(PATH + "/{id}", "invalid")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMalformedJsonBeforeCallingService() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void returnsProblemDetailForDuplicateUrl() throws Exception {
        when(service.createJobPost(any(JobPostRequestDTO.class))).thenThrow(new ApiFailure(409, "duplicate_job", DUPLICATE));

        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobTitle\":\"Engineer\",\"companyName\":\"Example Labs\",\"postUrl\":\"https://example.com/jobs/one\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("duplicate_job"));
    }

    @Test
    void rejectsEmptyObjectBeforeService() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_fields"));
        verifyNoInteractions(service);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "\"hrEmail\":\"a@example.com\\r\\nCc: b@example.com\"",
            "\"hrEmail\":\"invalid\"",
            "\"postUrl\":\"javascript:alert(1)\"",
            "\"additionalContacts\":[{\"email\":\"invalid\"}]",
            "\"applicationEmail\":\"invalid\"",
            "\"additionalContacts\":[{\"linkedinUrl\":\"ftp://example.com/profile\"}]",
            "\"companyWebsite\":\"https://user@example.com\""
    })
    void rejectsInvalidOptionalContactDetails(String field) throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jobTitle\":\"Engineer\",\"companyName\":\"Example Labs\"," + field + "}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_job_contact"));
        verifyNoInteractions(service);
    }

        @Test
    void acceptsOptionalContactFieldsWhenValid() throws Exception {
        var draft = job();
        draft.setStatus("DRAFT");
        draft.setPublishedAt(null);
        draft.setPublicVisibleAt(null);
        draft.setPublicJobDescription(null);
        draft.setPublicApplicationInstructions(null);
        when(service.createJobPost(any(JobPostRequestDTO.class))).thenReturn(draft);
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"jobTitle":"Engineer","companyName":"Example Labs","hrEmail":"recruiter@example.com",
                 "applicationEmail":"applications@example.com","applicationUrl":"https://example.com/apply",
                 "additionalContacts":[{"email":"contact@example.com"},
                     {"linkedinUrl":"https://www.linkedin.com/in/example-contact/"}]}
                """)).andExpect(status().isCreated());
        verify(service).createJobPost(argThat(dto -> dto.getAdditionalContacts().size() == 2));
    }

    @Test
    void publicListAndDetailShareRichContactFilteredProjection() throws Exception {
        var job = job();
        job.setCompanyName("Example Labs");
        job.setCompanyLinkedinUrl("https://www.linkedin.com/company/example-labs/");
        job.setCompanyWebsite("https://www.linkedin.com/in/morgan-example/");
        job.setPostUrl("javascript:alert(1)");
        job.setApplicationUrl("mailto:recruiter@example.invalid");
        job.setApplicationDeadline("2099-05-01");
        job.setLocation("Remote");
        job.setWorkMode("Hybrid");
        job.setEmploymentType("Full time");
        job.setExperience("Entry level");
        job.setDomain("Engineering");
        job.setSalary("Call Morgan");
        job.setOriginalPostText("Private source");
        job.setJobDescription("Call +1 555 123 4567");
        job.setApplicationInstructions("Contact recruiter@example.invalid");
        job.setHrLinkedinUrl("https://www.linkedin.com/in/morgan-example/");
        job.setAdditionalContacts("[{\"name\":\"Morgan Example\",\"email\":\"recruiter@example.invalid\"}]");
        job.setKeySkills("[\"Java\",\"Morgan Example\",\"jordan@example.invalid\",\"555 123 4567\",\"C++\",\"t.me/example\"]");
        detail(job);
        list(job);

        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.companyLinkedinUrl").value(job.getCompanyLinkedinUrl()))
                .andExpect(jsonPath("$.location").value("Remote"))
                .andExpect(jsonPath("$.workMode").value("Hybrid"))
                .andExpect(jsonPath("$.employmentType").value("Full time"))
                .andExpect(jsonPath("$.applicationDeadline").value("2099-05-01"))
                .andExpect(jsonPath("$.updatedAt").value("2025-01-02T03:04:05"))
                .andExpect(jsonPath("$.keySkills.length()").value(2))
                .andExpect(jsonPath("$.keySkills[0]").value("Java"))
                .andExpect(jsonPath("$.keySkills[1]").value("C++"))
                .andExpect(jsonPath("$.salary").isEmpty())
                .andExpect(jsonPath("$.postUrl").isEmpty())
                .andExpect(jsonPath("$.jobDescription").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.applicationInstructions").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.applicationUrl").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.companyWebsite").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.additionalContacts").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.originalPostText").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.hrLinkedinUrl").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.hrEmail").doesNotHaveJsonPath());

        mvc.perform(get(PATH)).andExpect(jsonPath("$[0].id").value(ID.toString()))
                .andExpect(jsonPath("$[0].hrEmail").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].publicJobDescription").doesNotHaveJsonPath());
    }

    @Test
    void returnsNotFoundForUnavailableDetail() throws Exception {
        when(service.publicDetail(ID)).thenThrow(new ApiFailure(404, "job_not_found", "Job unavailable."));
        list();
        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("job_not_found"));
        mvc.perform(get(PATH)).andExpect(content().json("[]", JsonCompareMode.STRICT));
    }

    @Test
    void handlesConditionalAdminReplacementStatusAndArchive() throws Exception {
        when(service.now()).thenReturn(Instant.parse("2025-01-05T03:04:05Z"));
        String path = "/api/admin/job-posts/" + ID;
        var replaced = job();
        replaced.setVersion(3);
        var archived = job();
        archived.setStatus("ARCHIVED");
        archived.setVersion(4);
        when(service.getJobPostById(ID)).thenReturn(archived);
        when(service.publicDetail(ID)).thenThrow(new ApiFailure(404, "job_not_found", "Job unavailable."));
        when(service.replaceJob(eq(ID), eq(2L), any())).thenReturn(replaced);
        when(service.changeStatus(ID, 3, com.pdk.job.dto.JobStatusRequest.Status.ARCHIVED)).thenReturn(archived);
        when(service.changeStatus(ID, 4, com.pdk.job.dto.JobStatusRequest.Status.ARCHIVED)).thenReturn(archived);

        mvc.perform(put(path).header("If-Match", "\"2\"").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\":\"Synthetic Labs\",\"jobTitle\":\"Engineer\",\"jobDescription\":\"One\\nTwo\"}"))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"3\""))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(service).replaceJob(eq(ID), eq(2L), argThat(request -> "One\nTwo".equals(request.getJobDescription())));

        mvc.perform(patch(path + "/status").header("If-Match", "\"3\"").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"4\""))
                .andExpect(jsonPath("$.status").value("ARCHIVED"));
        mvc.perform(delete(path).header("If-Match", "\"4\"")).andExpect(status().isNoContent())
                .andExpect(header().string("ETag", "\"4\"")).andExpect(content().string(""));
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isNotFound());
    }

    @Test
    void mapsStaleDuplicateAndMissingMutationResponses() throws Exception {
        String path = "/api/admin/job-posts/" + ID;
        when(service.replaceJob(eq(ID), eq(2L), any()))
                .thenThrow(new ApiFailure(409, "duplicate_job", DUPLICATE));
        when(service.changeStatus(ID, 2, com.pdk.job.dto.JobStatusRequest.Status.ARCHIVED))
                .thenThrow(new ApiFailure(412, "stale_job", "Retrieve the latest version."));
        when(service.changeStatus(ID, 3, com.pdk.job.dto.JobStatusRequest.Status.ARCHIVED))
                .thenThrow(new ApiFailure(404, "job_not_found", "The requested job could not be found."));
        mvc.perform(put(path).header("If-Match", "\"2\"").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\":\"Synthetic Labs\",\"jobTitle\":\"Engineer\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("duplicate_job"));
        mvc.perform(delete(path).header("If-Match", "\"2\""))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("stale_job"));
        mvc.perform(delete(path).header("If-Match", "\"3\""))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("job_not_found"));
    }

    @Test
    void rejectsMissingMalformedAndOutOfRangePreconditions() throws Exception {
        String path = "/api/admin/job-posts/" + ID;
        mvc.perform(delete(path)).andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("job_version_required"));
        for (String bad : List.of("", "*", "W/\"2\"", "\"1\", \"2\"", "\"9999999999999999999\"")) {
            mvc.perform(delete(path).header("If-Match", bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("invalid_job_version"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void rejectsProtectedFieldsAndOversizedInput() throws Exception {
        String details = "{\"companyName\":\"Synthetic Labs\",\"jobTitle\":\"Engineer\",";
        for (String property : List.of("\"id\":null", "\"createdAt\":null", "\"updatedAt\":null", "\"version\":2")) {
            mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(details + property + "}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        }
        mvc.perform(put("/api/admin/job-posts/" + ID).contentType(MediaType.APPLICATION_JSON)
                        .header("If-Match", "\"2\"").content(details + "\"status\":\"ACTIVE\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        mvc.perform(patch("/api/admin/job-posts/" + ID + "/status").contentType(MediaType.APPLICATION_JSON)
                        .header("If-Match", "\"2\"").content("{\"status\":\"CLOSED\",\"version\":2}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content(details + "\"jobDescription\":\"" + "a".repeat(30001) + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_fields"));
        verifyNoInteractions(service);
    }

    @Test
    void acceptsOnlyClassifiedLinksAndHandlesMalformedLegacySkills() throws Exception {
        var job = job();
        job.setCompanyName("Example Labs");
        job.setCompanyLinkedinUrl("https://www.linkedin.com/in/example-labs/");
        job.setPostUrl("https://www.linkedin.com/jobs/view/1234567890/");
        job.setKeySkills("{legacy unavailable");
        job.setApplicationDeadline("Contact the recruiter");
        detail(job);

        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.postUrl").value(job.getPostUrl()))
                .andExpect(jsonPath("$.companyLinkedinUrl").isEmpty())
                .andExpect(jsonPath("$.applicationDeadline").isEmpty())
                .andExpect(jsonPath("$.keySkills.length()").value(0));

        job.setPostUrl("https://www.linkedin.com/jobs/view/1234567890/?contact=private");
        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.postUrl").isEmpty());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "https://linkedin.com.example.invalid/jobs/view/123/",
            "https://private@www.linkedin.com/jobs/view/123/",
            "https://www.linkedin.com/jobs/view/%31%32%33/",
            "https://www.linkedin.com/jobs/view/123/#private",
            "https://www.linkedin.com:8443/jobs/view/123/",
            "https://www.linkedin.com/in/example/"
    })
    void suppressesUnclassifiedPublicSourceLinks(String url) throws Exception {
        var job = job();
        job.setPostUrl(url);
        job.setKeySkills("[\"Java\",\"C a l l 555 123 4567\",\"email example at example dot invalid\"]");
        detail(job);
        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isOk())
                .andExpect(jsonPath("$.postUrl").isEmpty())
                .andExpect(jsonPath("$.keySkills.length()").value(1))
                .andExpect(jsonPath("$.keySkills[0]").value("Java"));
    }

    @Test
    void sendsTimeSensitiveHeadersForAnUnlistedJob() throws Exception {
        var early = job();
        when(service.publicDetail(ID)).thenReturn(PublicJob.detail(early, early.getPublishedAt()));
        list();
        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.earlyAccess").value(true))
                .andExpect(jsonPath("$.indexingEligible").value(false));
        mvc.perform(get(PATH)).andExpect(header().string("X-Total-Count", "0"))
                .andExpect(header().string("Cache-Control", "no-store"));
        detail(early);
        mvc.perform(get(PATH + "/{id}", ID)).andExpect(header().doesNotExist("X-Robots-Tag"))
                .andExpect(jsonPath("$.indexingEligible").value(true));
    }

    private void list(JobPost... jobs) {
        var publicJobs = java.util.Arrays.stream(jobs)
                .map(job -> PublicJob.summary(job, job.getPublicVisibleAt())).toList();
        when(service.discover(0, 50)).thenReturn(new JobPostService.Discovery(publicJobs, publicJobs.size()));
    }

    private void detail(JobPost job) {
        when(service.publicDetail(ID)).thenAnswer(call -> PublicJob.detail(job, job.getPublicVisibleAt()));
    }

    private JobPost job() {
        var job = new JobPost();
        job.setId(ID);
        job.setJobTitle("Engineer");
        job.setKeySkills("[\"Java\"]");
        job.setHashtags("[]");
        job.setAdditionalContacts("[]");
        job.setStatus("ACTIVE");
        job.setPublishedAt(Instant.parse("2025-01-02T03:04:05Z"));
        job.setPublicVisibleAt(Instant.parse("2025-01-05T03:04:05Z"));
        job.setPublicJobDescription("Build Spring services.");
        job.setPublicApplicationInstructions("Submit a resume.");
        job.setCreatedAt(LocalDateTime.of(2025, 1, 2, 3, 4, 5));
        job.setUpdatedAt(job.getCreatedAt());
        return job;
    }
}
