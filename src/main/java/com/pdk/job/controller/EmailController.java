package com.pdk.job.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import jakarta.validation.Valid;
import java.util.HashSet;
import java.util.Set;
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
            @RequestPart("resume") MultipartFile resume, HttpServletRequest request) throws Exception {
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
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN)
                .body(emailService.sendApplicationEmail(application, resume));
    }
}
