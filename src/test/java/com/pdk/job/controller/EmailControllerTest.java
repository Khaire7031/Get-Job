package com.pdk.job.controller;

import java.io.IOException;
import java.util.UUID;

import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.service.EmailService.EmailService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = EmailController.class, properties = {
        "spring.config.location=optional:classpath:/mvc-test/", "spring.profiles.active=mvc-test"
})
class EmailControllerTest {
    private static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final String REQUEST = """
            {"jobId":"%s","candidateName":"Avery Example","candidateEmail":"candidate@example.com"}
            """.formatted(ID);
    private static final String FAILURE = "Failed to send application email.";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private EmailService service;

    @Test
    void sendsBoundRequestToServiceAndReturnsPlainTextSuccess() throws Exception {
        when(service.sendApplicationEmail(any(EmailRequestDTO.class)))
                .thenReturn("Application email sent successfully!");

        send(REQUEST).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string("Application email sent successfully!"));
        verify(service).sendApplicationEmail(argThat(request -> ID.equals(request.getJobId())
                && "Avery Example".equals(request.getCandidateName())
                && "candidate@example.com".equals(request.getCandidateEmail())));
    }

    @Test
    void rejectsMalformedJson() throws Exception {
        send("{").andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMalformedJobUuid() throws Exception {
        send("{\"jobId\":\"invalid\"}").andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void currentlyReturnsServerErrorForMissingJob() throws Exception {
        when(service.sendApplicationEmail(any(EmailRequestDTO.class)))
                .thenThrow(new IllegalArgumentException("Job post not found"));

        send(REQUEST).andExpect(status().isInternalServerError())
                .andExpect(content().string(FAILURE));
    }

    @Test
    void returnsGenericServerErrorWhenSendingFails() throws Exception {
        when(service.sendApplicationEmail(any(EmailRequestDTO.class)))
                .thenThrow(new IOException("Mock transport failure"));

        send(REQUEST).andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
                .andExpect(content().string(FAILURE));
    }

    @Test
    void currentlyPassesEmptyRequestToServiceWithoutFieldValidation() throws Exception {
        var empty = new EmailRequestDTO();
        when(service.sendApplicationEmail(empty)).thenThrow(new IllegalArgumentException("Missing job ID"));

        send("{}").andExpect(status().isInternalServerError())
                .andExpect(content().string(FAILURE));
        verify(service).sendApplicationEmail(empty);
    }

    private ResultActions send(String body) throws Exception {
        return mvc.perform(post("/email/send").contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
