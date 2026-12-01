package com.pdk.job.controller;

import java.time.LocalDateTime;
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
        when(service.createJobPost(any(JobPostRequestDTO.class))).thenReturn(job());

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
                          "applicationInstructions":null,"applicationDeadline":null,"status":"ACTIVE",
                          "createdAt":"2025-01-02T03:04:05","updatedAt":"2025-01-02T03:04:05"
                        }
                        """, JsonCompareMode.STRICT));
        verify(service).createJobPost(argThat(request -> "Engineer".equals(request.getJobTitle())
                && request.getPostUrl() == null && List.of("Java").equals(request.getKeySkills())));
    }

    @Test
    void listsJobsAsJsonArray() throws Exception {
        when(service.getAllJobPosts()).thenReturn(List.of(job()));

        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(ID.toString()));
    }

    @Test
    void suppressesContactLikeLabelsAndNonPublicVisibility() throws Exception {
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
        when(service.getAllJobPosts()).thenReturn(List.of(publicJob, second, hidden, legacy));
        mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].jobTitle").isEmpty()).andExpect(jsonPath("$[0].companyName").isEmpty())
                .andExpect(jsonPath("$[1].companyName").value("Example Labs"));
    }

    @Test
    void retrievesJobByUuid() throws Exception {
        when(service.getJobPostById(ID)).thenReturn(job());

        mvc.perform(get(PATH + "/{id}", ID)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(ID.toString()));
        verify(service).getJobPostById(ID);
    }

    @Test
    void returnsProblemDetailForUnknownUuid() throws Exception {
        String message = "The requested job could not be found.";
        when(service.getJobPostById(ID)).thenThrow(new ApiFailure(404, "job_not_found", message));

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
        when(service.createJobPost(any(JobPostRequestDTO.class))).thenReturn(job());
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"jobTitle":"Engineer","companyName":"Example Labs","hrEmail":"recruiter@example.com",
                 "applicationEmail":"applications@example.com","applicationUrl":"https://example.com/apply",
                 "additionalContacts":[{"email":"contact@example.com"},
                     {"linkedinUrl":"https://www.linkedin.com/in/example-contact/"}]}
                """)).andExpect(status().isCreated());
        verify(service).createJobPost(argThat(dto -> dto.getAdditionalContacts().size() == 2));
    }

    private JobPost job() {
        var job = new JobPost();
        job.setId(ID);
        job.setJobTitle("Engineer");
        job.setKeySkills("[\"Java\"]");
        job.setHashtags("[]");
        job.setAdditionalContacts("[]");
        job.setStatus("ACTIVE");
        job.setCreatedAt(LocalDateTime.of(2025, 1, 2, 3, 4, 5));
        job.setUpdatedAt(job.getCreatedAt());
        return job;
    }
}
