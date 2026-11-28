package com.pdk.job.service.EmailService;

import java.io.IOException;
import java.nio.file.*;
import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.entity.JobPost;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriUtils;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateTest {
    static EmailTemplate template() throws IOException {
        return new EmailTemplate("https://www.instagram.com/get_job_now_/",
                "https://www.youtube.com/@get-job-now-with-me",
                "https://whatsapp.com/channel/0029Vb97Q1iJpe8bbvVE473i",
                "https://www.instagram.com/get_job_now_/");
    }

    @Test
    void escapesDynamicContentAndUsesOriginalLinkedInPost() throws Exception {
        var request = candidate();
        request.setCandidateName("Zoë <Example> & O'Neil");
        request.setCandidateEmail("example?team@example.com");
        var job = job();
        job.setJobTitle("Java <Lead>");
        job.setCompanyName("Example R&D");
        assertThat(EmailTemplate.generateSubject(request, job.getJobTitle()))
                .isEqualTo("Application for Java <Lead> - Zoë <Example> & O'Neil");
        var rendered = template().render(request, job, "support@example.com");
        assertThat(rendered.html()).contains("Dear Morgan,", "Java &lt;Lead&gt;", "Example R&amp;D",
                "Zoë &lt;Example&gt; &amp; O&#39;Neil", "mailto:example%3Fteam@example.com",
                "tel:+919000000000", "cid:linkedin@get-job-now", "cid:logo@get-job-now",
                "cid:leetcode@get-job-now", "cid:hackerrank@get-job-now", "cid:geeksforgeeks@get-job-now",
                job.getPostUrl(), "(Job Post)</a>.", "This application is facilitated by Get Job Now based on the ", "original job post</a>.",
                "We would be delighted to support your future recruitment needs.", "mailto:support@example.com");
        assertThat(rendered.html()).containsOnlyOnce("Best regards,")
                .doesNotContain("obtained from", "Java <Lead>", "GO GREEN", "Candidate Information", "border-top", "Job Applicant");
        assertThat(rendered.html()).containsOnlyOnce(">example?team@example.com</a>").containsOnlyOnce(">+91 90000 00000</a>");
        assertThat(rendered.html().indexOf("cid:logo@")).isGreaterThan(rendered.html().indexOf("We would be delighted"));
        assertThat(rendered.html()).contains("bgcolor=\"#EEEEEE\"", "background-color:#EEEEEE;color:#222222;padding:8px 12px;border-radius:5px",
                "Please find my professional profiles below", "Find. Apply. Get Hired.")
                .contains("<body style=\"margin:0\">", "padding:12px 14px", "width:100%;max-width:640px",
                        "margin:0 0 13px", "height=\"16\"", "height=\"12\"", "margin:4px 7px 0 0", "margin-right:5px")
                .doesNotContain(">LinkedIn</a>", "Your Next Job Starts Here", "background:#fff", "box-shadow");
        assertThat(rendered.plain()).contains("Dear Morgan,", "Zoë", "resume attached", request.getGithub(),
                job.getPostUrl(), "support@example.com");
    }

    @Test
    void omitsUnsafeAndMissingOptionalLinksAndUsesGenericGreeting() throws Exception {
        var request = candidate();
        request.setLinkedin(" ");
        request.setGithub("javascript:alert(1)");
        request.setLeetcode("https://name@example.com/path");
        request.setHackerrank(null);
        request.setGeeksforgeeks("ftp://example.com/profile");
        var job = job();
        job.setHrFirstName(null);
        job.setPostUrl("data:text/html,unsafe");
        var rendered = new EmailTemplate("invalid", "invalid", "invalid", "invalid")
                .render(request, job, "support@example.com");
        assertThat(rendered.html()).contains("Dear Hiring Team,", "Best regards,")
                .doesNotContain("professional profiles below", "javascript:", "ftp://", "(Job Post)", "https://name@");
        assertThat(rendered.plain()).doesNotContain("(Job Post)");
    }

    @Test
    void fallsBackToAccessibleLinksWhenInlineResourcesAreMissing() throws Exception {
        Thread thread = Thread.currentThread();
        ClassLoader original = thread.getContextClassLoader();
        ClassLoader withoutOptionalImages = new ClassLoader(original) {
            @Override
            public java.net.URL getResource(String name) {
                return name.endsWith("github.png") || name.endsWith("Get Job Now Logo.jpg")
                        ? null : super.getResource(name);
            }
        };
        try {
            thread.setContextClassLoader(withoutOptionalImages);
            var job = job();
            job.setPostUrl("https://example.com/jobs/example");
            var rendered = template().render(candidate(), job, "support@example.com");
            assertThat(rendered.html()).contains(">GitHub</a>", ">original job post</a>", "We would be delighted")
                    .doesNotContain("cid:github@", "cid:logo@", "obtained from");
            assertThat(rendered.plain()).contains("Job Post: " + job.getPostUrl());
        } finally {
            thread.setContextClassLoader(original);
        }
    }

    @Test
    void recognizesLinkedInShortLinksWithSourceMetadata() throws Exception {
        var job = job();
        job.setSourcePlatform("LINKEDIN");
        job.setPostUrl("https://lnkd.in/example");
        assertThat(template().render(candidate(), job, "support@example.com").html())
                .contains("href=\"https://lnkd.in/example\"", "(Job Post)");
    }

    @Test
    void generatesOfflinePreviewUsingProductionRenderer() throws Exception {
        var candidate = candidate();
        var job = job();
        candidate.setEducation("B.Tech in Information Technology");
        candidate.setInstitution("Example Institute");
        candidate.setSkills(java.util.List.of("Java", "Spring Boot", "REST APIs"));
        candidate.setExperienceSummary("I developed an inventory API as part of a team project.");
        candidate.setCertifications(java.util.List.of("IBM Full Stack Software Developer"));
        job.setLocation("Pune");
        writePreview(candidate, job, "application-email-preview.html");
        var minimal = new EmailRequestDTO();
        minimal.setCandidateName(candidate.getCandidateName());
        minimal.setCandidateEmail(candidate.getCandidateEmail());
        minimal.setPhone(candidate.getPhone());
        var rendered = template().render(minimal, job, "support@example.com");
        assertThat(rendered.html()).contains("position at Example Labs, Pune <a", "resume attached", "Best regards,")
                .doesNotContain("My skills", "professional profiles below", "cid:github@");
        writePreview(minimal, job, "application-email-minimal-preview.html");
    }

    @Test
    void stylesOpeningAndNoteLinksAndScalesOwnerArtwork() throws Exception {
        var job = job();
        job.setPostUrl("https://example.com/jobs/engineer?a=1&b=2");
        var rendered = template().render(candidate(), job, "support@example.com");
        String blue = "style=\"color:#1155CC;text-decoration:underline\"";
        assertThat(rendered.html()).contains("position at Example Labs <a href=\"https://example.com/jobs/engineer?a=1&amp;b=2\" "
                + blue + ">(Job Post)</a>.</p>", blue + ">original job post</a>",
                "href=\"mailto:support@example.com\" " + blue + ">Get in touch</a>.",
                "alt=\"Get Job Now\" width=\"36\" height=\"36\"",
                "alt=\"LeetCode\" width=\"27\" height=\"27\"", "alt=\"WhatsApp\" width=\"25\" height=\"25\"",
                "src=\"cid:youtube@get-job-now\" alt=\"YouTube\" width=\"25\" height=\"25\" style=\"vertical-align:middle;border:0;border-radius:50%\"",
                "<strong>Get Job Now</strong>",
                "src=\"cid:geeksforgeeks@get-job-now\" alt=\"GeeksforGeeks\" width=\"27\" height=\"27\" style=\"vertical-align:middle;border:0;border-radius:50%\"")
                .doesNotContain("GET JOB NOW", ">WhatsApp</a>", "was obtained from");
        assertThat(rendered.plain()).contains("position at Example Labs (Job Post).", job.getPostUrl(),
                "We would be delighted", "Get in touch: support@example.com");
        assertThat(rendered.html()).doesNotContain("Reply addresses include", "Replies are addressed");
        assertThat(rendered.plain()).doesNotContain("Reply addresses include", "Replies are addressed");
        job.setPostUrl(null);
        var noPost = template().render(candidate(), job, "support@example.com");
        assertThat(noPost.html()).contains("position at Example Labs.</p>",
                "This application is facilitated by Get Job Now. We would be delighted", "Get in touch")
                .doesNotContain("(Job Post)", "original job post");
        assertThat(noPost.plain()).contains("This application is facilitated by Get Job Now. We would be delighted")
                .doesNotContain("original job post");
    }

    private void writePreview(EmailRequestDTO candidate, JobPost job, String filename) throws Exception {
        var rendered = template().render(candidate, job, "letsgethired.contact@gmail.com");
        String html = rendered.html().replace("<head>", "<head><title>"
                + org.springframework.web.util.HtmlUtils.htmlEscape(EmailTemplate.generateSubject(candidate, job.getJobTitle()))
                + "</title>");
        for (var asset : rendered.assets()) {
            html = html.replace("cid:" + asset.id(), "../../src/main/resources/"
                    + UriUtils.encodePath(asset.path(), StandardCharsets.UTF_8));
        }
        assertThat(html).doesNotContain("cid:").contains("Get%20Job%20Now%20Logo.jpg");
        if (!Boolean.getBoolean("gjn.generatePreview")) {
            return;
        }
        Path output = Path.of("docs/previews", filename);
        Files.createDirectories(output.getParent());
        Files.writeString(output, html);
    }

    @Test
    void rendersProfessionalTextAsDataAndDoesNotRepeatLocation() throws Exception {
        var request = candidate();
        request.setExperienceSummary("I documented <script>alert(1)</script> for a test project.");
        var job = job();
        job.setLocation("Pune");
        job.setCompanyName("Example Labs, Pune");
        var rendered = template().render(request, job, "support@example.com");
        assertThat(rendered.html()).contains("position at Example Labs, Pune <a",
                "I documented &lt;script&gt;alert(1)&lt;/script&gt; for a test project.",
                "consider my profile for other relevant opportunities at Example Labs, Pune")
                .doesNotContain("<script>", "Pune, Pune");
        assertThat(rendered.plain()).contains(request.getExperienceSummary());
        job.setCompanyName("Example Labs");
        job.setJobTitle("Engineer (Pune)");
        assertThat(template().render(request, job, "support@example.com").html())
                .contains("Engineer (Pune) position at Example Labs <a");
    }

    private EmailRequestDTO candidate() {
        var request = new EmailRequestDTO();
        request.setCandidateName("Example Candidate");
        request.setCandidateEmail("candidate@example.com");
        request.setPhone("+91 90000 00000");
        request.setLinkedin("https://www.linkedin.com/in/example-candidate/");
        request.setGithub("https://github.com/example-candidate");
        request.setLeetcode("https://leetcode.com/u/example-candidate/");
        request.setHackerrank("https://www.hackerrank.com/profile/example-candidate");
        request.setGeeksforgeeks("https://www.geeksforgeeks.org/user/example-candidate/");
        return request;
    }

    private JobPost job() {
        var job = new JobPost();
        job.setJobTitle("Backend & Agent Engineer");
        job.setCompanyName("Example Labs");
        job.setHrFirstName("Morgan");
        job.setPostUrl("https://www.linkedin.com/posts/example-labs_fictional-job-listing");
        return job;
    }
}
