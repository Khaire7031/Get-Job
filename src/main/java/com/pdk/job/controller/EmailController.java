package com.pdk.job.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import jakarta.validation.Valid;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.security.Principal;
import com.pdk.job.auth.dto.AuthenticatedUser;
import org.springframework.security.core.Authentication;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.service.EmailService.EmailService;

@RestController
@RequestMapping("/email")
public class EmailController {
    private final EmailService emailService;

    public EmailController(EmailService emailService) {
        this.emailService = emailService;
    }

    @PostMapping(value = "/send", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<String> sendEmail(@Valid @RequestPart("application") EmailRequestDTO application,
            @RequestPart("resume") MultipartFile resume, HttpServletRequest request, Principal principal) throws Exception {
        Set<String> parts = new HashSet<>();
        for (Part part : request.getParts()) {
            if (!parts.add(part.getName())) {
                throw new ApiFailure(400, "invalid_parts", "Supply one application and one resume.");
            }
        }
        if (!parts.equals(Set.of("application", "resume"))) {
            throw new ApiFailure(400, "invalid_parts", "Supply one application and one resume.");
        }
        String contentType = request.getPart("application").getContentType();
        if (contentType == null || !MediaType.APPLICATION_JSON.equalsTypeAndSubtype(MediaType.parseMediaType(contentType))) {
            throw new ApiFailure(415, "unsupported_media_type", "The application part must use application/json.");
        }
        if (!(principal instanceof Authentication auth) || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof AuthenticatedUser candidate)) {
            throw new ApiFailure(401, "authentication_required", "Authentication is required.");
        }
        if (!"CANDIDATE".equals(candidate.role()) || !candidate.emailVerified()) {
            throw new ApiFailure(403, "forbidden", "Candidate access is required.");
        }
        if (!application.getCandidateEmail().strip().toLowerCase(Locale.ROOT)
                .equals(candidate.email().strip().toLowerCase(Locale.ROOT))) {
            throw new ApiFailure(400, "candidate_email_mismatch", "The application email must match the signed-in account.");
        }
        application.setCandidateName(candidate.fullName());
        application.setCandidateEmail(candidate.email());
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN)
                .body(emailService.sendApplicationEmail(application, resume));
    }
}
