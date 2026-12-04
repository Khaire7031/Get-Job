package com.pdk.job.auth.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Properties;

import com.google.api.services.gmail.model.Message;
import com.pdk.job.auth.config.RegistrationEnabled;
import com.pdk.job.service.EmailService.AuthorizedGmailClient;
import com.pdk.job.service.EmailService.PlatformMailSettings;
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
    private final PlatformMailSettings settings;

    public VerificationEmailSender(AuthorizedGmailClient gmail, PlatformMailSettings settings,
            @Value("${gjn.auth.otp-delivery-enabled:false}") boolean deliveryEnabled) {
        this.gmail = gmail;
        this.settings = settings;
        if (deliveryEnabled) {
            settings.requireDeliveryConfiguration();
        }
    }

    void send(String name, String address, VerificationChallengeService.Issued issued) throws Exception {
        send(name, address, issued, false);
    }

    void sendPasswordReset(String name, String address, VerificationChallengeService.Issued issued) throws Exception {
        send(name, address, issued, true);
    }

    private void send(String name, String address, VerificationChallengeService.Issued issued, boolean reset)
            throws Exception {
        settings.requireDeliveryConfiguration();
        MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()));
        mail.setFrom(settings.from());
        mail.setReplyTo(new InternetAddress[]{settings.replyTo()});
        String support = settings.support().getAddress();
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

                For help, contact %s.

                Best regards,
                Get Job Now
                """.formatted(name, issued.code(), validity, support) : """
                Hi %s,

                Welcome to Get Job Now! Use the verification code below to complete your registration.

                %s

                This code is valid for %s.
                Verification reference: %s

                For your security, do not share this code with anyone.

                If you did not request this verification, you can safely ignore this email.

                For help, contact %s.

                Best regards,
                Team Get Job Now
                """.formatted(name, issued.code(), validity, issued.id(), support), UTF8);
        var template = new ClassPathResource(reset ? "templates/password-reset-email.html" : "templates/verification-email.html");
        MimeBodyPart html = new MimeBodyPart();
        html.setText(template.getContentAsString(StandardCharsets.UTF_8).formatted(
                LOGO_CID, HtmlUtils.htmlEscape(name), HtmlUtils.htmlEscape(issued.code()), HtmlUtils.htmlEscape(validity),
                issued.id(), HtmlUtils.htmlEscape(support)), UTF8, "html");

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
        gmail.create(settings.clientId(), settings.clientSecret(), settings.refreshToken())
                .users().messages().send("me", message).execute();
    }

    private static String quantity(long count, String unit) {
        return count + " " + unit + (count == 1 ? "" : "s");
    }
}
