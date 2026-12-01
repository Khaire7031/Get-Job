package com.pdk.job.auth.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Properties;

import com.google.api.services.gmail.model.Message;
import com.pdk.job.auth.config.RegistrationEnabled;
import com.pdk.job.service.EmailService.AuthorizedGmailClient;
import jakarta.activation.DataHandler;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.*;
import jakarta.mail.util.ByteArrayDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

@Component
@RegistrationEnabled
public class VerificationEmailSender {
    private static final String UTF8 = StandardCharsets.UTF_8.name();
    private static final String SUBJECT = "Verify your email address – Get Job Now";
    private static final String LOGO_CID = "verification-logo@get-job-now";
    private final AuthorizedGmailClient gmail;
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private final String sender;

    public VerificationEmailSender(AuthorizedGmailClient gmail,
            @Value("${google.oauth.client-id:}") String clientId,
            @Value("${google.oauth.client-secret:}") String clientSecret,
            @Value("${google.oauth.refresh-token:}") String refreshToken,
            @Value("${email.sender:}") String sender) {
        this.gmail = gmail;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        this.sender = sender;
    }

    void send(String name, String address, VerificationChallengeService.Issued issued) throws Exception {
        send(name, address, issued, false);
    }

    void sendPasswordReset(String name, String address, VerificationChallengeService.Issued issued) throws Exception {
        send(name, address, issued, true);
    }

    private void send(String name, String address, VerificationChallengeService.Issued issued, boolean reset)
            throws Exception {
        if (clientId.isBlank() || clientSecret.isBlank() || refreshToken.isBlank()) {
            throw new IllegalStateException("Verification email configuration is unavailable.");
        }
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()));
        mail.setFrom(new InternetAddress(new InternetAddress(sender, true).getAddress(), "Get Job Now", UTF8));
        mail.setRecipient(jakarta.mail.Message.RecipientType.TO, new InternetAddress(address, true));
        mail.setSubject(reset ? "Reset your password \u2013 Get Job Now" : SUBJECT, UTF8);

        long seconds = issued.validity().toSeconds();
        String validity = seconds % 60 == 0 ? quantity(seconds / 60, "minute") : quantity(seconds, "second");
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText(reset ? """
                Hello %s,

                We received a request to reset your Get Job Now password.

                Your password reset verification code is: %s

                This code is valid for %s.
                If you did not request a password reset, you can safely ignore this email.
                Never share this verification code with anyone.

                Best regards,
                Get Job Now
                """.formatted(name, issued.code(), validity) : """
                Hi %s,

                Welcome to Get Job Now! Use the verification code below to complete your registration.

                %s

                This code is valid for %s.
                Verification reference: %s

                For your security, do not share this code with anyone.

                If you did not request this verification, you can safely ignore this email.

                Best regards,
                Team Get Job Now
                """.formatted(name, issued.code(), validity, issued.id()), UTF8);
        var template = new ClassPathResource(reset ? "templates/password-reset-email.html" : "templates/verification-email.html");
        MimeBodyPart html = new MimeBodyPart();
        html.setText(template.getContentAsString(StandardCharsets.UTF_8).formatted(
                LOGO_CID, HtmlUtils.htmlEscape(name), HtmlUtils.htmlEscape(issued.code()), HtmlUtils.htmlEscape(validity), issued.id()), UTF8, "html");

        MimeBodyPart logo = new MimeBodyPart();
        var bytes = new ClassPathResource("photos/Get Job Now Logo.jpg").getContentAsByteArray();
        logo.setDataHandler(new DataHandler(new ByteArrayDataSource(bytes, "image/jpeg")));
        logo.setDisposition(Part.INLINE);
        logo.setContentID("<" + LOGO_CID + ">");
        var related = new MimeMultipart("related");
        related.addBodyPart(html);
        related.addBodyPart(logo);
        MimeBodyPart relatedPart = new MimeBodyPart();
        relatedPart.setContent(related);
        var alternative = new MimeMultipart("alternative");
        alternative.addBodyPart(plain);
        alternative.addBodyPart(relatedPart);
        mail.setContent(alternative);
        mail.saveChanges();

        var output = new ByteArrayOutputStream();
        mail.writeTo(output);
        var message = new Message().setRaw(Base64.getUrlEncoder().withoutPadding().encodeToString(output.toByteArray()));
        gmail.create(clientId, clientSecret, refreshToken).users().messages().send("me", message).execute();
    }

    private static String quantity(long count, String unit) {
        return count + " " + unit + (count == 1 ? "" : "s");
    }
}
