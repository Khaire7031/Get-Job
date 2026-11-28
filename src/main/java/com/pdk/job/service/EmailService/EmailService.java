package com.pdk.job.service.EmailService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.auth.http.HttpCredentialsAdapter;
import com.google.auth.oauth2.UserCredentials;
import com.pdk.job.controller.ApiFailure;
import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.service.JobPostService.JobPostService;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

@Service
public class EmailService {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(EmailService.class);
    private final JobPostService jobs;
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private final String sender;
    private final String support;
    private final ResumeValidator resumes;
    private final EmailTemplate template;
    private final MimeMessageBuilder mime = new MimeMessageBuilder();
    private final GmailClientFactory gmailClientFactory;

    @Autowired
    public EmailService(JobPostService jobs, @Value("${google.oauth.client-id}") String clientId,
            @Value("${google.oauth.client-secret}") String clientSecret,
            @Value("${google.oauth.refresh-token}") String refreshToken,
            @Value("${email.sender}") String sender, @Value("${email.support}") String support,
            ResumeValidator resumes, EmailTemplate template) {
        this(jobs, clientId, clientSecret, refreshToken, sender, support, resumes, template,
                EmailService::createGmailClient);
    }

    EmailService(JobPostService jobs, String clientId, String clientSecret, String refreshToken,
            String sender, String support, ResumeValidator resumes, EmailTemplate template,
            GmailClientFactory gmailClientFactory) {
        this.jobs = jobs;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        this.sender = sender;
        this.support = support;
        this.resumes = resumes;
        this.template = template;
        this.gmailClientFactory = gmailClientFactory;
    }

    @FunctionalInterface
    interface GmailClientFactory {
        Gmail create(String clientId, String clientSecret, String refreshToken) throws Exception;
    }

    public String sendApplicationEmail(EmailRequestDTO request, MultipartFile resume) throws Exception {
        if (!Boolean.TRUE.equals(request.getReplySharingConsent())) {
            throw new ApiFailure(400, "consent_required", "Explicit reply-sharing consent is required.");
        }
        if (request.getJobId() == null || !EmailInput.text(request.getCandidateName(), 120)
                || EmailInput.phone(request.getPhone()) == null) {
            throw new ApiFailure(400, "invalid_candidate", "Check the job ID, candidate name and phone.");
        }
        InternetAddress candidate = mailbox(request.getCandidateEmail(), 400, "invalid_candidate_email",
                "Supply one valid candidate email address.");
        for (var profile : EmailTemplate.profiles(request)) {
            if (profile.url() != null && EmailInput.url(profile.url()) == null) {
                throw new ApiFailure(400, "invalid_profile_url", "Supply a valid HTTP or HTTPS profile URL.");
            }
        }
        byte[] pdf = resumes.validate(resume);
        var job = jobs.getJobPostById(request.getJobId());
        if (job == null) {
            throw new ApiFailure(404, "job_not_found", "The requested job could not be found.");
        }
        String subject = EmailTemplate.generateSubject(request, job.getJobTitle());
        if (!EmailInput.text(job.getJobTitle(), 240) || !EmailInput.text(job.getCompanyName(), 240)
                || !EmailInput.text(subject, 400)) {
            throw new ApiFailure(422, "invalid_job_details", "The job lacks usable application details.");
        }
        InternetAddress recruiter = mailbox(job.getHrEmail(), 422, "invalid_recruiter_email",
                "The job lacks a usable recruiter email address.");
        if (clientId.isBlank() || clientSecret.isBlank() || refreshToken.isBlank()) {
            throw configurationUnavailable();
        }
        InternetAddress authorizedSender = mailbox(sender, 503, "email_unavailable", "Email service is unavailable.");
        InternetAddress platform = mailbox(support, 503, "email_unavailable", "Email service is unavailable.");

        var message = mime.build(authorizedSender, recruiter, candidate, platform, request.getCandidateName(), subject,
                template.render(request, job, platform.getAddress()), pdf);
        try {
            var send = gmailClientFactory.create(clientId, clientSecret, refreshToken)
                    .users().messages().send("me", message);
            send.execute();
        } catch (Exception upstream) {
            LOGGER.warn("Gmail delivery could not be confirmed: {}", upstream.getClass().getSimpleName());
            throw new ApiFailure(502, "email_upstream_failure", "The email provider could not confirm delivery.");
        }
        return "Application email sent successfully!";
    }

    private static InternetAddress mailbox(String value, int status, String code, String message) {
        try {
            return EmailInput.mailbox(value);
        } catch (AddressException e) {
            throw new ApiFailure(status, code, message);
        }
    }

    private static ApiFailure configurationUnavailable() {
        return new ApiFailure(503, "email_unavailable", "Email service is unavailable.");
    }

    private static Gmail createGmailClient(String clientId, String clientSecret, String refreshToken)
            throws Exception {
        UserCredentials credentials = UserCredentials.newBuilder()
                .setClientId(clientId).setClientSecret(clientSecret).setRefreshToken(refreshToken).build();
        credentials.refreshIfExpired();
        return new Gmail.Builder(GoogleNetHttpTransport.newTrustedTransport(), GsonFactory.getDefaultInstance(),
                request -> {
                    new HttpCredentialsAdapter(credentials).initialize(request);
                    request.setNumberOfRetries(0);
                })
                .setApplicationName("Get Job Now")
                .build();
    }
}
