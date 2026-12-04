package com.pdk.job.auth.service;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.Base64;
import java.util.Properties;
import java.util.UUID;

import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import com.pdk.job.service.EmailService.AuthorizedGmailClient;
import com.pdk.job.service.EmailService.PlatformMailSettings;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VerificationEmailSenderTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sendsOnlyTransactionalAlternativeAndInlineLogoThroughMockedGmail(boolean reset) throws Exception {
        var factory = mock(AuthorizedGmailClient.class);
        var gmail = mock(Gmail.class, RETURNS_DEEP_STUBS);
        var send = mock(Gmail.Users.Messages.Send.class);
        var capture = ArgumentCaptor.forClass(Message.class);
        when(factory.create("test-id", "test-secret", "test-refresh")).thenReturn(gmail);
        when(gmail.users().messages().send(eq("me"), capture.capture())).thenReturn(send);

        UUID reference = UUID.randomUUID();
        var service = new VerificationEmailSender(factory, new PlatformMailSettings("test-id", "test-secret",
                "test-refresh", "sender@example.com", "Platform Mail", "reply@example.com", "help@example.com"), true);
        var issued = new VerificationChallengeService.Issued(reference, "000042", Duration.ofMinutes(7));
        if (reset) {
            service.sendPasswordReset("Example <Candidate>", "candidate@example.com", issued);
        } else {
            service.send("Example <Candidate>", "candidate@example.com", issued);
        }

        verify(send).execute();
        var mail = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(capture.getValue().getRaw())));
        InternetAddress from = (InternetAddress) mail.getFrom()[0];
        assertEquals("sender@example.com", from.getAddress());
        assertEquals("Platform Mail", from.getPersonal());
        assertEquals(1, mail.getAllRecipients().length);
        assertEquals("candidate@example.com", ((InternetAddress) mail.getAllRecipients()[0]).getAddress());
        assertNull(mail.getRecipients(jakarta.mail.Message.RecipientType.CC));
        assertNull(mail.getRecipients(jakarta.mail.Message.RecipientType.BCC));
        assertEquals("reply@example.com", ((InternetAddress) mail.getReplyTo()[0]).getAddress());
        assertEquals(reset ? "Reset your password \u2013 Get Job Now" : "Verify your email address \u2013 Get Job Now", mail.getSubject());
        assertTrue(mail.isMimeType("multipart/alternative"));

        var alternative = (MimeMultipart) mail.getContent();
        assertEquals(2, alternative.getCount());
        assertTrue(alternative.getBodyPart(0).isMimeType("text/plain"));
        String text = (String) alternative.getBodyPart(0).getContent();
        assertTrue(text.contains("000042"));
        assertTrue(text.contains("7 minutes"));
        assertTrue(text.contains("help@example.com"));
        assertEquals(!reset, text.contains(reference.toString()));
        var related = (MimeMultipart) alternative.getBodyPart(1).getContent();
        assertEquals(2, related.getCount());
        assertTrue(related.getBodyPart(0).isMimeType("text/html"));
        String html = (String) related.getBodyPart(0).getContent();
        assertTrue(html.contains("Example &lt;Candidate&gt;"));
        assertTrue(html.contains("000042"));
        assertTrue(html.contains("7 minutes"));
        assertTrue(html.contains("help@example.com"));
        assertTrue(html.contains("cid:verification-logo@get-job-now"));
        assertTrue(related.getBodyPart(1).isMimeType("image/jpeg"));
        assertEquals("inline", related.getBodyPart(1).getDisposition());
    }

    @Test
    void missingConfigurationDoesNotCallGmail() {
        var factory = mock(AuthorizedGmailClient.class);
        var settings = new PlatformMailSettings("", "", "", "", "", "", "");
        assertThrows(IllegalStateException.class, () -> new VerificationEmailSender(factory, settings, true));
        var service = new VerificationEmailSender(factory, settings, false);
        assertThrows(IllegalStateException.class, () -> service.send("Candidate", "candidate@example.com",
                new VerificationChallengeService.Issued(UUID.randomUUID(), "000042", Duration.ofSeconds(45))));
        verifyNoInteractions(factory);
    }
}
