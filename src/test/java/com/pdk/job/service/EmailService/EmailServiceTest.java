package com.pdk.job.service.EmailService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailServiceTest {
    private static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private final JobPostService jobs = mock(JobPostService.class);
    private final EmailService.GmailClientFactory factory = mock(EmailService.GmailClientFactory.class);
    private final Gmail gmail = mock(Gmail.class);
    private final Gmail.Users users = mock(Gmail.Users.class);
    private final Gmail.Users.Messages messages = mock(Gmail.Users.Messages.class);
    private final Gmail.Users.Messages.Send send = mock(Gmail.Users.Messages.Send.class);
    private final EmailRequestDTO request = new EmailRequestDTO();
    private final JobPost job = new JobPost();
    private final EmailService service = new EmailService(jobs, "client", "secret", "token", factory);

    @BeforeEach
    void prepareRequestAndJob() {
        request.setJobId(ID);
        request.setCandidateName("Zoë Example");
        request.setCandidateEmail("candidate@example.com");
        request.setPhone("555-0100");
        request.setResumeLink("https://example.com/resume");
        request.setGithub("https://example.com/profile");
        job.setJobTitle("Java Engineer");
        job.setCompanyName("Example Labs");
        job.setHrEmail("recruiter@example.com");
        job.setApplicationEmail("applications@example.com");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void rejectsMissingOAuthSettingBeforeCreatingClient(int missingIndex) {
        String[] settings = {"client", "secret", "token"};
        settings[missingIndex] = " ";
        var unconfigured = new EmailService(jobs, settings[0], settings[1], settings[2], factory);
        when(jobs.getJobPostById(ID)).thenReturn(job);

        assertThatThrownBy(() -> unconfigured.sendApplicationEmail(request))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("environment variables are missing");
        verifyNoInteractions(factory, gmail);
    }

    @Test
    void stopsBeforeGmailWhenJobLookupFails() {
        var missing = new IllegalArgumentException("Job post not found");
        when(jobs.getJobPostById(ID)).thenThrow(missing);

        assertThatThrownBy(() -> service.sendApplicationEmail(request)).isSameAs(missing);
        verifyNoInteractions(factory, gmail);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void rejectsMissingHrAddressEvenWhenApplicationAddressExists(String address) {
        job.setHrEmail(address);
        when(jobs.getJobPostById(ID)).thenReturn(job);

        assertThatThrownBy(() -> service.sendApplicationEmail(request))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HR email is not available");
        verifyNoInteractions(factory, gmail);
    }

    @Test
    void sendsEncodedHtmlToHrAndCopiesCandidate() throws Exception {
        mockSend();
        when(send.execute()).thenReturn(new Message().setId("mock-message"));

        assertThat(service.sendApplicationEmail(request)).isEqualTo("Application email sent successfully!");

        var captured = ArgumentCaptor.forClass(Message.class);
        verify(jobs).getJobPostById(ID);
        verify(factory).create("client", "secret", "token");
        verify(messages).send(eq("me"), captured.capture());
        verify(send).execute();
        String mime = new String(Base64.getUrlDecoder().decode(captured.getValue().getRaw()),
                StandardCharsets.UTF_8);
        String[] parts = mime.split("\\r\\n\\r\\n", 2);
        assertThat(parts).hasSize(2);
        assertThat(parts[0].split("\\r\\n")).contains(
                "To: recruiter@example.com", "Cc: candidate@example.com",
                "Reply-To: candidate@example.com", "MIME-Version: 1.0",
                "Content-Type: text/html; charset=UTF-8", "Content-Transfer-Encoding: base64");
        String subject = parts[0].lines().filter(line -> line.startsWith("Subject: ")).findFirst().orElseThrow();
        assertThat(subject).startsWith("Subject: =?UTF-8?B?").endsWith("?=");
        assertThat(decode(subject.substring("Subject: =?UTF-8?B?".length(), subject.length() - 2)))
                .isEqualTo("Application for Java Engineer - Zoë Example");
        assertThat(decode(parts[1])).contains("Zoë Example", "Java Engineer", "Example Labs",
                "candidate@example.com", "555-0100", "https://example.com/resume", "https://example.com/profile")
                .doesNotContain(">LinkedIn</a>");
    }

    @Test
    void propagatesGmailSendFailure() throws Exception {
        mockSend();
        var failure = new IOException("Mock Gmail unavailable");
        when(send.execute()).thenThrow(failure);

        assertThatThrownBy(() -> service.sendApplicationEmail(request)).isSameAs(failure);
        verify(send).execute();
    }

    private void mockSend() throws Exception {
        when(jobs.getJobPostById(ID)).thenReturn(job);
        when(factory.create("client", "secret", "token")).thenReturn(gmail);
        when(gmail.users()).thenReturn(users);
        when(users.messages()).thenReturn(messages);
        when(messages.send(eq("me"), any(Message.class))).thenReturn(send);
    }

    private String decode(String value) {
        return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }
}
