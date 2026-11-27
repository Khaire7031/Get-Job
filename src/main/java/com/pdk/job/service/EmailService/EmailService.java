
package com.pdk.job.service.EmailService;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import com.google.auth.http.HttpCredentialsAdapter;
import com.google.auth.oauth2.UserCredentials;

import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.entity.JobPost;
import com.pdk.job.service.JobPostService.JobPostService;

@Service
public class EmailService {

    private final JobPostService jobPostService;
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private final GmailClientFactory gmailClientFactory;

    @Autowired
    public EmailService(JobPostService jobPostService,
            @Value("${google.oauth.client-id}") String clientId,
            @Value("${google.oauth.client-secret}") String clientSecret,
            @Value("${google.oauth.refresh-token}") String refreshToken) {
        this(jobPostService, clientId, clientSecret, refreshToken, EmailService::createGmailClient);
    }

    EmailService(JobPostService jobPostService, String clientId, String clientSecret,
            String refreshToken, GmailClientFactory gmailClientFactory) {
        this.jobPostService = jobPostService;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        this.gmailClientFactory = gmailClientFactory;
    }

    @FunctionalInterface
    interface GmailClientFactory {
        Gmail create(String clientId, String clientSecret, String refreshToken) throws Exception;
    }

    private Gmail configuredGmailClient() throws Exception {
        if (clientId.isBlank() || clientSecret.isBlank() || refreshToken.isBlank()) {
            throw new IllegalStateException(
                    "Google OAuth environment variables are missing.");
        }
        return gmailClientFactory.create(clientId, clientSecret, refreshToken);
    }

    private static Gmail createGmailClient(String clientId, String clientSecret, String refreshToken)
            throws Exception {
        UserCredentials credentials = UserCredentials.newBuilder()
                .setClientId(clientId)
                .setClientSecret(clientSecret)
                .setRefreshToken(refreshToken)
                .build();

        credentials.refreshIfExpired();

        return new Gmail.Builder(
                GoogleNetHttpTransport.newTrustedTransport(),
                GsonFactory.getDefaultInstance(),
                new HttpCredentialsAdapter(credentials))
                .setApplicationName("Get Job Now")
                .build();
    }

    public String sendApplicationEmail(
            EmailRequestDTO request) throws Exception {

        JobPost jobPost = jobPostService.getJobPostById(request.getJobId());

        if(jobPost == null || jobPost.getHrEmail() == null || jobPost.getHrEmail().isEmpty()) {
            throw new IllegalArgumentException("HR email is not available for this job post.");
        }
        // Generate email using the template
        String subject = EmailTemplate.generateSubject(
                request, jobPost.getJobTitle());

        String body = EmailTemplate.generateBody(
                request, jobPost.getJobTitle(), jobPost.getCompanyName());

        // Create HTML email
        String emailContent =
                "To: " + jobPost.getHrEmail() + "\r\n" +
                "Cc: " + request.getCandidateEmail() + "\r\n" +
                "Reply-To: " + request.getCandidateEmail() + "\r\n" +
                "Subject: =?UTF-8?B?" +
                Base64.getEncoder().encodeToString(
                        subject.getBytes(StandardCharsets.UTF_8))
                + "?=\r\n" +
                "MIME-Version: 1.0\r\n" +
                "Content-Type: text/html; charset=UTF-8\r\n" +
                "Content-Transfer-Encoding: base64\r\n" +
                "\r\n" +
                Base64.getEncoder().encodeToString(
                        body.getBytes(StandardCharsets.UTF_8));

        // Encode complete email for Gmail API
        String encodedEmail = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        emailContent.getBytes(StandardCharsets.UTF_8));

        Message message = new Message();
        message.setRaw(encodedEmail);

        configuredGmailClient()
                .users()
                .messages()
                .send("me", message)
                .execute();

        return "Application email sent successfully!";
    }
}
