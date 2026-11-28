package com.pdk.job.service.EmailService;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriUtils;

import com.pdk.job.dto.EmailRequestDTO;
import com.pdk.job.entity.JobPost;

@Component
public class EmailTemplate {
    private static final Pattern SLOT = Pattern.compile("\\{\\{([a-zA-Z]+)\\}\\}");
    private static final String PROFILES = "Please find my professional profiles below for your reference:";
    private static final String FACILITATED = "This application is facilitated by Get Job Now";
    private static final String SOURCE = " based on the ";
    private static final String HIRING = "We would be delighted to support your future recruitment needs.";
    private static final String CONTACT = "Get in touch";
    private final String template;
    private final List<Link> social;
    private final String logoUrl;

    record Link(String id, String label, String url) {}
    record InlineAsset(String id, String path, String type, byte[] bytes) {}
    record Rendered(String html, String plain, List<InlineAsset> assets) {}

    public EmailTemplate(@Value("${email.instagram}") String instagram, @Value("${email.youtube}") String youtube,
            @Value("${email.whatsapp}") String whatsapp, @Value("${email.logo-url}") String logoUrl) throws IOException {
        template = new ClassPathResource("templates/application-email.html").getContentAsString(StandardCharsets.UTF_8);
        this.logoUrl = EmailInput.url(logoUrl);
        social = List.of(new Link("instagram", "Instagram", EmailInput.url(instagram)),
                new Link("youtube", "YouTube", EmailInput.url(youtube)),
                new Link("whatsapp", "WhatsApp", EmailInput.url(whatsapp)));
    }

    static List<Link> profiles(EmailRequestDTO request) {
        return List.of(new Link("linkedin", "LinkedIn", request.getLinkedin()),
                new Link("github", "GitHub", request.getGithub()),
                new Link("leetcode", "LeetCode", request.getLeetcode()),
                new Link("hackerrank", "HackerRank", request.getHackerrank()),
                new Link("geeksforgeeks", "GeeksforGeeks", request.getGeeksforgeeks()));
    }

    public static String generateSubject(EmailRequestDTO request, String jobTitle) {
        return "Application for " + jobTitle + " - " + request.getCandidateName();
    }

    Rendered render(EmailRequestDTO request, JobPost job, String support) throws IOException {
        var assets = new ArrayList<InlineAsset>();
        String firstName = job.getHrFirstName();
        String greeting = EmailInput.text(firstName, 80) && firstName.matches("[\\p{L}\\p{M} .\u2019'-]+")
                ? "Dear " + firstName.strip() + "," : "Dear Hiring Team,";
        String opening = opening(job);
        String introduction = CandidateIntroduction.compose(request);
        String resume = "Please find my resume attached for your consideration. I would also be grateful if you could "
                + "consider my profile for other relevant opportunities at " + job.getCompanyName() + " in the future.";
        String email = request.getCandidateEmail();
        String phone = request.getPhone();
        String phoneLink = EmailInput.phone(phone);
        String post = EmailInput.url(job.getPostUrl());

        List<Link> profiles = profiles(request).stream()
                .map(link -> new Link(link.id(), link.label(), EmailInput.url(link.url())))
                .filter(link -> link.url() != null).toList();
        List<Link> footer = new ArrayList<>(social);
        footer.add(new Link("email", "Email", mailto(support)));

        String logo = EmailImages.image(assets, "logo", "Get Job Now", 36, true);
        if (!logo.isEmpty() && logoUrl != null) {
            logo = anchor(logoUrl, logo);
        }
        Map<String, String> slots = Map.ofEntries(
                Map.entry("greeting", escape(greeting)),
                Map.entry("opening", escape(opening)
                        + (post == null ? "" : " " + blueLink(post, "(Job Post)")) + "."),
                Map.entry("introduction", introduction.isEmpty() ? "" : "<p style=\"margin:0 0 13px\">" + escape(introduction) + "</p>"),
                Map.entry("resume", escape(resume)),
                Map.entry("profiles", profiles.isEmpty() ? "" : "<p style=\"margin:0 0 13px\">" + PROFILES + "<br>"
                        + row(profiles, assets, 27, false) + "</p>"),
                Map.entry("name", escape(request.getCandidateName())),
                Map.entry("email", anchor(mailto(email), escape(email))),
                Map.entry("phone", phoneLink == null ? escape(phone) : anchor("tel:" + phoneLink, escape(phone))),
                Map.entry("source", FACILITATED + (post == null ? "" : SOURCE + blueLink(post, "original job post")) + ". "),
                Map.entry("hiring", HIRING),
                Map.entry("support", blueLink(mailto(support), CONTACT)),
                Map.entry("logo", logo),
                Map.entry("footer", row(footer, assets, 25, true)));

        String html = SLOT.matcher(template).replaceAll(match -> Matcher.quoteReplacement(slots.get(match.group(1))));
        String plain = greeting + "\n\n" + opening + (post == null ? "" : " (Job Post)") + ".\n"
                + (post == null ? "" : "Job Post: " + post + "\n") + "\n"
                + (introduction.isEmpty() ? "" : introduction + "\n\n") + resume + "\n\n"
                + (profiles.isEmpty() ? "" : PROFILES + "\n" + links(profiles) + "\n")
                + "Thank you for your time and consideration.\n\nBest regards,\n"
                + request.getCandidateName() + "\n" + phone + "\n" + email + "\n\n"
                + FACILITATED + (post == null ? "" : SOURCE + "original job post") + ". "
                + HIRING + " " + CONTACT + ": " + support
                + "\n\nGet Job Now · Find. Apply. Get Hired.\n" + links(footer);
        return new Rendered(html, plain, List.copyOf(assets));
    }

    private static String opening(JobPost job) {
        String location = job.getLocation();
        String base = "I am writing to apply for the " + job.getJobTitle() + " position at " + job.getCompanyName();
        if (EmailInput.text(location, 160)) {
            String clean = location.strip();
            Pattern locationWord = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(clean)
                    + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            if (!locationWord.matcher(job.getJobTitle()).find() && !locationWord.matcher(job.getCompanyName()).find()) {
                base += ", " + clean;
            }
        }
        return base;
    }

    private static String links(List<Link> links) {
        StringBuilder plain = new StringBuilder();
        for (Link link : links) {
            if (link.url() != null) {
                plain.append(link.label()).append(": ").append(link.url()).append('\n');
            }
        }
        return plain.toString();
    }

    private static String row(List<Link> links, List<InlineAsset> assets, int size, boolean circular)
            throws IOException {
        var items = new ArrayList<String>();
        for (Link link : links) {
            if (link.url() != null) {
                String icon = EmailImages.image(assets, link.id(), link.label(), size,
                        circular || link.id().equals("geeksforgeeks"));
                String spacing = circular ? "margin-right:5px" : "margin:4px 7px 0 0";
                items.add("<span style=\"display:inline-block;vertical-align:middle;" + spacing + "\">"
                        + anchor(link.url(), icon.isEmpty() ? escape(link.label()) : icon) + "</span>");
            }
        }
        return String.join(" ", items);
    }

    static String escape(String value) {
        return HtmlUtils.htmlEscape(value, StandardCharsets.UTF_8.name());
    }

    private static String mailto(String mailbox) {
        int at = mailbox.lastIndexOf('@');
        return "mailto:" + UriUtils.encode(mailbox.substring(0, at), StandardCharsets.UTF_8) + mailbox.substring(at);
    }

    private static String blueLink(String href, String content) {
        return "<a href=\"" + escape(href) + "\" style=\"color:#1155CC;text-decoration:underline\">"
                + content + "</a>";
    }

    private static String anchor(String href, String content) {
        return "<a href=\"" + escape(href) + "\" style=\"color:inherit\">" + content + "</a>";
    }
}
