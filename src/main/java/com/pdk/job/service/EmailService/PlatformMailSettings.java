package com.pdk.job.service.EmailService;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class PlatformMailSettings {
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private final String sender;
    private final String senderName;
    private final String replyTo;
    private final String support;

    public PlatformMailSettings(@Value("${google.oauth.client-id:}") String clientId,
            @Value("${google.oauth.client-secret:}") String clientSecret,
            @Value("${google.oauth.refresh-token:}") String refreshToken,
            @Value("${email.sender:}") String sender,
            @Value("${email.sender-name:Get Job Now}") String senderName,
            @Value("${email.reply-to:}") String replyTo,
            @Value("${email.support:}") String support) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        this.sender = sender;
        this.senderName = senderName;
        this.replyTo = replyTo;
        this.support = support;
    }

    public void requireDeliveryConfiguration() {
        require(clientId, "GOOGLE_CLIENT_ID");
        require(clientSecret, "GOOGLE_CLIENT_SECRET");
        require(refreshToken, "GOOGLE_REFRESH_TOKEN");
        mailbox(sender, "MAIL_SENDER_EMAIL");
        if (!EmailInput.text(senderName, 120)) {
            throw invalid("MAIL_SENDER_NAME");
        }
        replyTo();
        support();
    }

    public InternetAddress from() throws UnsupportedEncodingException {
        return new InternetAddress(sender, senderName, StandardCharsets.UTF_8.name());
    }

    public InternetAddress replyTo() {
        return mailbox(replyTo, "MAIL_REPLY_TO");
    }

    public InternetAddress support() {
        return mailbox(support, "SUPPORT_EMAIL");
    }

    public String clientId() {
        return clientId;
    }

    public String clientSecret() {
        return clientSecret;
    }

    public String refreshToken() {
        return refreshToken;
    }

    private static InternetAddress mailbox(String value, String key) {
        try {
            return EmailInput.mailbox(value);
        } catch (AddressException invalid) {
            throw invalid(key);
        }
    }

    private static void require(String value, String key) {
        if (!EmailInput.text(value, 4096)
                || value.strip().toLowerCase(Locale.ROOT).matches("replace[-_]with[-_].*")) {
            throw invalid(key);
        }
    }

    private static IllegalStateException invalid(String key) {
        return new IllegalStateException("Email delivery requires a valid " + key + ".");
    }
}
