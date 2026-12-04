package com.pdk.job.service.EmailService;

import java.io.*;
import java.nio.file.*;
import java.util.*;

import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;
import jakarta.mail.*;
import jakarta.mail.internet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailServiceTest {
    private static final String SENDER = "sender@example.com";
    private static final UUID ID = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private final JobPostService jobs = mock(JobPostService.class);
    private final EmailService.GmailClientFactory factory = mock(EmailService.GmailClientFactory.class);
    private final Gmail gmail = mock(Gmail.class);
    private final Gmail.Users users = mock(Gmail.Users.class);
    private final Gmail.Users.Messages messages = mock(Gmail.Users.Messages.class);
    private final Gmail.Users.Messages.Send send = mock(Gmail.Users.Messages.Send.class);
    private final EmailRequestDTO request = new EmailRequestDTO();
    private final JobPost job = new JobPost();
    private EmailService service;
    private MockMultipartFile resume;
    private byte[] pdf;

    @BeforeEach
    void setup() throws Exception {
        request.setJobId(ID);
        request.setCandidateName("Zoë Example");
        request.setCandidateEmail("candidate@example.com");
        request.setPhone("+91 90000 00000");
        request.setReplySharingConsent(true);
        request.setGithub("https://github.com/example");
        request.setSkills(List.of("Java", "Spring Boot"));
        request.setExperienceSummary("Built internal tools for a student project.");
        job.setJobTitle("Java Engineer");
        job.setCompanyName("Example Labs");
        job.setHrEmail("recruiter@example.com");
        job.setStatus("ACTIVE");
        var now = java.time.Instant.parse("2026-11-01T12:00:00Z");
        lenient().when(jobs.now()).thenReturn(now);
        job.setPublishedAt(now);
        job.setPublicVisibleAt(now.plus(java.time.Duration.ofHours(72)));
        job.setPublicJobDescription("Build Spring services.");
        job.setPublicApplicationInstructions("Submit a resume.");
        job.setApplicationEmail("applications@example.com");
        pdf = Files.readAllBytes(Path.of("api-tests/email/synthetic-resume.pdf"));
        resume = new MockMultipartFile("resume", "../../resume.pdf", "application/pdf", pdf);
        service = service("client", "secret", "token", SENDER);
    }

    private EmailService service(String client, String secret, String token, String sender) throws IOException {
        return new EmailService(jobs, new PlatformMailSettings(client, secret, token, sender, "Platform Mail",
                SENDER, "help@example.com"),
                new ResumeValidator(DataSize.ofMegabytes(5)), EmailTemplateTest.template(), factory);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void rejectsMissingOAuthSetting(int missingIndex) throws Exception {
        String[] settings = {"client", "secret", "token"};
        settings[missingIndex] = " ";
        service = service(settings[0], settings[1], settings[2], SENDER);
        when(jobs.getJobPostById(ID)).thenReturn(job);
        reject(503);
    }

    @Test
    void rejectsMissingJob() {
        when(jobs.getJobPostById(ID)).thenThrow(new ApiFailure(404, "job_not_found", "Job missing"));
        reject(404);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "invalid", "a@example.com,b@example.com", "a@example.com\r\nBcc: b@example.com"})
    void rejectsUnusableStoredRecruiterAddress(String address) {
        job.setHrEmail(address);
        when(jobs.getJobPostById(ID)).thenReturn(job);
        reject(422);
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", "a@example.com,b@example.com", "Name <a@example.com>",
            "a@example.com\r\nCc: b@example.com", "a@example.com\nReply-To: b@example.com", "a\0@example.com"})
    void rejectsInvalidCandidateMailbox(String address) {
        request.setCandidateEmail(address);
        reject(400);
        verifyNoInteractions(jobs);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = false)
    void rejectsMissingOrFalseConsent(Boolean consent) {
        request.setReplySharingConsent(consent);
        reject(400);
        verifyNoInteractions(jobs);
    }

    @Test
    void rejectsMissingJobIdAndInvalidPhone() {
        request.setJobId(null);
        reject(400);
        request.setJobId(ID);
        request.setPhone("-------");
        reject(400);
        request.setPhone("office");
        reject(400);
    }

    @Test
    void rejectsNullJobAndIncompleteStoredDetails() {
        when(jobs.getJobPostById(ID)).thenReturn(null);
        reject(404);
        job.setCompanyName(" ");
        when(jobs.getJobPostById(ID)).thenReturn(job);
        reject(422);
    }

    @Test
    void rejectsClosedAndPrivateJobsBeforeGmail() {
        when(jobs.getJobPostById(ID)).thenReturn(job);
        job.setStatus("CLOSED");
        reject(404);
        job.setStatus("ACTIVE");
        job.setVisibility("PRIVATE");
        reject(404);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"DRAFT", "EXPIRED", "ARCHIVED"})
    void rejectsOtherNonActiveStatusesBeforeGmail(String status) {
        when(jobs.getJobPostById(ID)).thenReturn(job);
        job.setStatus(status);
        reject(404);
    }

    @Test
    void rejectsAnActiveJobAfterItsUtcDeadline() {
        job.setApplicationDeadline("2026-10-31");
        when(jobs.getJobPostById(ID)).thenReturn(job);
        reject(404);
        verifyNoInteractions(factory);
    }

    @Test
    void generatesSafeAttachmentNamesForUnicodeAndLongNames() {
        assertThat(MimeMessageBuilder.filename("\u65b0\u3057\u3044")).isEqualTo("Candidate_Resume.pdf");
        assertThat(MimeMessageBuilder.filename("a".repeat(120))).isEqualTo("a".repeat(80) + "_Resume.pdf");
    }

    @Test
    void rejectsUnsafeCandidateName() {
        request.setCandidateName("Example\nName");
        reject(400);
    }

    @Test
    void rejectsUnsafeStoredTitle() {
        job.setJobTitle("Engineer\r\nBcc: other@example.com");
        when(jobs.getJobPostById(ID)).thenReturn(job);
        reject(422);
    }

    @Test
    void rejectsUnsafeProfileAndInvalidSender() throws Exception {
        request.setGithub("javascript:alert(1)");
        reject(400);
        request.setGithub(null);
        service = service("client", "secret", "token", "sender@example.com,other@example.com");
        when(jobs.getJobPostById(ID)).thenReturn(job);
        reject(503);
    }

    @Test
    void sendsStructuredMimeWithExactRecipientsAndAttachment() throws Exception {
        mockSend();
        MimeMessage message = sendAndParse();
        assertThat(mailboxes(message.getFrom())).containsExactly(SENDER);
        assertThat(((InternetAddress) message.getFrom()[0]).getPersonal()).isEqualTo("Platform Mail");
        assertThat(mailboxes(message.getRecipients(jakarta.mail.Message.RecipientType.TO))).containsExactly("recruiter@example.com");
        assertThat(mailboxes(message.getRecipients(jakarta.mail.Message.RecipientType.CC))).containsExactly("candidate@example.com");
        assertThat(mailboxes(message.getReplyTo())).containsExactly("candidate@example.com", SENDER);
        assertThat(message.getHeader("Bcc")).isNull();
        assertThat(message.getHeader("To")).hasSize(1);
        assertThat(message.getHeader("Cc")).hasSize(1);
        assertThat(message.getHeader("Reply-To")).hasSize(1);
        assertThat(message.getHeader("Resent-To")).isNull();
        assertThat(message.getSubject()).isEqualTo("Application for Java Engineer - Zoë Example");

        assertThat(message.isMimeType("multipart/mixed")).isTrue();
        MimeMultipart mixed = (MimeMultipart) message.getContent();
        assertThat(mixed.getCount()).isEqualTo(2);
        assertThat(mixed.getBodyPart(0).isMimeType("multipart/alternative")).isTrue();
        MimeMultipart alternative = (MimeMultipart) mixed.getBodyPart(0).getContent();
        assertThat(alternative.getCount()).isEqualTo(2);
        assertThat(alternative.getBodyPart(0).isMimeType("text/plain")).isTrue();
        assertThat((String) alternative.getBodyPart(0).getContent()).contains("Zoë Example", "https://github.com/example", "My skills include Java and Spring Boot.",
                "Built internal tools for a student project.");
        assertThat(alternative.getBodyPart(1).isMimeType("multipart/related")).isTrue();
        assertThat(new ContentType(alternative.getBodyPart(1).getContentType()).getParameter("type"))
                .isEqualTo("text/html");
        MimeMultipart related = (MimeMultipart) alternative.getBodyPart(1).getContent();
        assertThat(related.getBodyPart(0).isMimeType("text/html")).isTrue();
        String html = (String) related.getBodyPart(0).getContent();
        assertThat(html).contains("mailto:help@example.com");
        Set<String> ids = new HashSet<>();
        for (int i = 1; i < related.getCount(); i++) {
            MimeBodyPart part = (MimeBodyPart) related.getBodyPart(i);
            assertThat(part.getDisposition()).isEqualTo(Part.INLINE);
            String cid = part.getContentID().replace("<", "").replace(">", "");
            assertThat(ids.add(cid)).isTrue();
            assertThat(part.isMimeType(cid.matches("(logo|instagram|youtube|whatsapp)@.*") ? "image/jpeg" : "image/png")).isTrue();
            assertThat(html).contains("cid:" + cid);
        }
        assertThat(ids).containsExactlyInAnyOrder("logo@get-job-now", "github@get-job-now",
                "instagram@get-job-now", "youtube@get-job-now", "whatsapp@get-job-now", "email@get-job-now");
        var attachment = mixed.getBodyPart(1);
        assertThat(attachment.isMimeType("application/pdf")).isTrue();
        assertThat(attachment.getDisposition()).isEqualTo(Part.ATTACHMENT);
        assertThat(attachment.getFileName()).isEqualTo("Zoe_Example_Resume.pdf");
        assertThat(attachment.getInputStream().readAllBytes()).isEqualTo(pdf);
    }

    @Test
    void deduplicatesDeliveryAndReplyAddressesIndependently() throws Exception {
        job.setHrEmail(SENDER);
        request.setCandidateEmail(SENDER.toUpperCase(Locale.ROOT));
        mockSend();
        MimeMessage message = sendAndParse();
        assertThat(message.getHeader("Cc")).isNull();
        assertThat(mailboxes(message.getReplyTo())).containsExactly(request.getCandidateEmail());
    }

    @Test
    void mapsGmailFailureWithoutRetryOrUpstreamPayload() throws Exception {
        mockSend();
        when(send.execute()).thenThrow(new IOException("private upstream details"));
        assertThatThrownBy(() -> service.sendApplicationEmail(request, resume))
                .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.status()).isEqualTo(502))
                .hasMessageNotContaining("private upstream details");
        verify(send).execute();
    }

    private void reject(int status) {
        assertThatThrownBy(() -> service.sendApplicationEmail(request, resume))
                .isInstanceOfSatisfying(ApiFailure.class, e -> assertThat(e.status()).isEqualTo(status));
        verifyNoInteractions(factory);
    }

    private void mockSend() throws Exception {
        when(jobs.getJobPostById(ID)).thenReturn(job);
        when(factory.create("client", "secret", "token")).thenReturn(gmail);
        when(gmail.users()).thenReturn(users);
        when(users.messages()).thenReturn(messages);
        when(messages.send(eq("me"), any(Message.class))).thenReturn(send);
    }

    private MimeMessage sendAndParse() throws Exception {
        assertThat(service.sendApplicationEmail(request, resume)).isEqualTo("Application email sent successfully!");
        var captured = ArgumentCaptor.forClass(Message.class);
        verify(messages).send(eq("me"), captured.capture());
        verify(send).execute();
        return new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(captured.getValue().getRaw())));
    }

    private List<String> mailboxes(Address[] addresses) {
        return Arrays.stream(addresses).map(address -> ((InternetAddress) address).getAddress()).toList();
    }
}
