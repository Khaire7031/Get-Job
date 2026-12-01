package com.pdk.job.controller;

import java.nio.charset.StandardCharsets;
import com.pdk.job.service.EmailService.EmailService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = EmailController.class, properties = {
        "spring.config.location=optional:classpath:/mvc-test/", "spring.profiles.active=mvc-test"
})
class EmailControllerTest {
    private static final String PATH = "/email/send";
    private static final String ID = "00000000-0000-4000-8000-000000000001";
    private static final String APPLICATION = """
            {"jobId":"%s","candidateName":"Example Candidate","candidateEmail":"candidate@example.com",
             "phone":"+919000000000","replySharingConsent":true}
            """.formatted(ID);
    @Autowired private MockMvc mvc;
    @MockitoBean private EmailService service;

    static java.security.Principal candidatePrincipal() {
        var user = new com.pdk.job.auth.dto.AuthenticatedUser(java.util.UUID.fromString(ID),
                "Verified Candidate", "candidate@example.com", "CANDIDATE", true);
        return org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                .authenticated(user, null, java.util.List.of());
    }

    private static org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder candidateMultipart() {
        var request = multipart(PATH);
        request.principal(candidatePrincipal());
        return request;
    }

    @Test
    void acceptsMultipartAndPreservesSuccessResponse() throws Exception {
        when(service.sendApplicationEmail(any(), any())).thenReturn("Application email sent successfully!");
        mvc.perform(candidateMultipart().part(application(APPLICATION), resume()))
                .andExpect(status().isOk()).andExpect(content().string("Application email sent successfully!"));
        verify(service).sendApplicationEmail(argThat(dto -> Boolean.TRUE.equals(dto.getReplySharingConsent())
                        && "Verified Candidate".equals(dto.getCandidateName())
                        && "candidate@example.com".equals(dto.getCandidateEmail())),
                argThat(upload -> upload.getContentType().equals("application/pdf")));
    }

    @Test
    void rejectsDifferentCandidateEmailBeforeDelivery() throws Exception {
        mvc.perform(candidateMultipart().part(application(APPLICATION.replace("candidate@example.com", "other@example.com")), resume()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("candidate_email_mismatch"));
        verifyNoInteractions(service);
    }

    @Test
    void controllerRejectsMissingOrUntrustedCandidateContextEvenWithoutTheFilterChain() throws Exception {
        mvc.perform(multipart(PATH).part(application(APPLICATION), resume())).andExpect(status().isUnauthorized());
        var wrongPrincipal = org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                .authenticated("fixture", null, java.util.List.of());
        mvc.perform(multipart(PATH).part(application(APPLICATION), resume()).principal(wrongPrincipal))
                .andExpect(status().isUnauthorized());
        for (String role : java.util.List.of("CANDIDATE", "ADMIN")) {
            var user = new com.pdk.job.auth.dto.AuthenticatedUser(java.util.UUID.fromString(ID),
                    "Example Candidate", "candidate@example.com", role, false);
            var auth = org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                    .authenticated(user, null, java.util.List.of());
            mvc.perform(multipart(PATH).part(application(APPLICATION), resume()).principal(auth))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void acceptsOptionalProfessionalFields() throws Exception {
        when(service.sendApplicationEmail(any(), any())).thenReturn("Application email sent successfully!");
        mvc.perform(candidateMultipart().part(application(withProfessional("""
                "education":"Information Technology","institution":"Example Institute","experienceSummary":"I built an API.",
                "skills":["Java","Spring Boot"],"certifications":["Example Certificate"]
                """)), resume())).andExpect(status().isOk());
        verify(service).sendApplicationEmail(argThat(dto -> dto.getSkills().size() == 2
                && dto.getCertifications().contains("Example Certificate")
                && dto.getEducation().equals("Information Technology")
                && dto.getInstitution().equals("Example Institute")
                && dto.getExperienceSummary().equals("I built an API.")), any());
    }

    @ParameterizedTest
    @MethodSource("invalidProfessionalFields")
    void rejectsInvalidProfessionalFieldsBeforeSend(String field) throws Exception {
        mvc.perform(candidateMultipart().part(application(withProfessional(field)), resume()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(service);
    }

    static String[] invalidProfessionalFields() {
        return new String[]{
                "\"education\":\"" + "x".repeat(151) + "\"",
                "\"institution\":\"" + "x".repeat(151) + "\"",
                "\"experienceSummary\":\"" + "x".repeat(501) + "\"",
                "\"skills\":[" + "\"Java\",".repeat(12) + "\"React\"]",
                "\"certifications\":[" + "\"Certificate\",".repeat(5) + "\"Another\"]",
                "\"skills\":[\"" + "x".repeat(61) + "\"]",
                "\"certifications\":[\"" + "x".repeat(151) + "\"]",
                "\"skills\":[\" \"]", "\"certifications\":[null]", "\"skills\":[42]",
                "\"skills\":\"Java\"", "\"education\":\"Example\\r\\nName\"",
                "\"experienceSummary\":\"Built an API\\u202E\""
        };
    }

    private static String withProfessional(String fields) {
        String json = APPLICATION.strip();
        return json.substring(0, json.length() - 1) + "," + fields + "}";
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing_application", "missing_resume", "duplicate", "extra"})
    void requiresExactlyTheIntendedParts(String scenario) throws Exception {
        var request = candidateMultipart();
        if (!scenario.equals("missing_application")) request.part(application(APPLICATION));
        if (!scenario.equals("missing_resume")) request.part(resume());
        if (scenario.equals("duplicate")) request.part(resume());
        if (scenario.equals("extra")) request.part(new MockPart("extra", new byte[]{1}));
        mvc.perform(request).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @MethodSource("invalidApplications")
    void rejectsInvalidApplicationBeforeService(String json) throws Exception {
        mvc.perform(candidateMultipart().part(application(json), resume()))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(service);
    }

    static String[] invalidApplications() {
        return new String[]{"{", "{}", APPLICATION.replace(ID, "invalid"),
                APPLICATION.replace("Example Candidate", ""), APPLICATION.replace("candidate@example.com", ""),
                APPLICATION.replace("candidate@example.com", "invalid"),
                APPLICATION.replace(",\"replySharingConsent\":true", ""),
                APPLICATION.replace(":true", ":false"), APPLICATION.replace(":true", ":null"),
                APPLICATION.replace(":true", ":\"true\""), APPLICATION.replace(":true", ":1"),
                APPLICATION.replace(ID, "0-0-4000-8000-1"),
                APPLICATION.replace("\"" + ID + "\"", "123"),
                APPLICATION.replace("\"phone\":", "\"resumeLink\":\"https://example.com\",\"phone\":"),
                APPLICATION.replace("\"phone\":", "\"recruiterEmail\":\"other@example.com\",\"phone\":")};
    }

    @ParameterizedTest
    @CsvSource({"400,invalid_pdf", "404,job_not_found", "413,upload_too_large", "415,unsupported_resume",
            "422,invalid_recruiter_email", "502,email_upstream_failure", "503,email_unavailable"})
    void returnsConsistentServiceErrors(int statusCode, String code) throws Exception {
        when(service.sendApplicationEmail(any(), any())).thenThrow(new ApiFailure(statusCode, code, "Safe detail"));
        mvc.perform(candidateMultipart().part(application(APPLICATION), resume()))
                .andExpect(status().is(statusCode)).andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").value("Safe detail"));
    }

    @Test
    void sanitizesUnexpectedErrors() throws Exception {
        when(service.sendApplicationEmail(any(), any())).thenThrow(new IllegalStateException("private"));
        mvc.perform(candidateMultipart().part(application(APPLICATION), resume()))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("internal_error"));
    }

    @Test
    void rejectsLegacyJson() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(APPLICATION))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(service);
    }

    @Test
    void requiresApplicationJsonMediaTypeEvenForReadableVendorJson() throws Exception {
        MockPart part = application(APPLICATION);
        part.getHeaders().setContentType(MediaType.parseMediaType("application/vnd.example+json"));
        mvc.perform(candidateMultipart().part(part, resume()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(service);
    }

    @Test
    void usesProblemDetailsForUnsupportedMethods() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("request_failed"));
        verifyNoInteractions(service);
    }

    private MockPart application(String json) {
        var part = new MockPart("application", json.getBytes(StandardCharsets.UTF_8));
        part.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return part;
    }

    private MockPart resume() throws Exception {
        var bytes = java.nio.file.Files.readAllBytes(java.nio.file.Path.of("api-tests/email/synthetic-resume.pdf"));
        var part = new MockPart("resume", "synthetic-resume.pdf", bytes);
        part.getHeaders().setContentType(MediaType.APPLICATION_PDF);
        return part;
    }
}
