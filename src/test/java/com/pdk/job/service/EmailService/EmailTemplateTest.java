package com.pdk.job.service.EmailService;

import com.pdk.job.dto.EmailRequestDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateTest {
    @Test
    void buildsSubjectAndEscapesCandidateAndJobDetailsInHtml() {
        var request = new EmailRequestDTO();
        request.setCandidateName("Zoë <Example> & O'Neil");
        request.setCandidateEmail("zoe&team@example.com");
        request.setPhone("555-0100");
        request.setResumeLink(" https://example.com/resume?q=\"draft\"&version='2' ");
        request.setLinkedin("https://example.com/linkedin");
        request.setGithub("http://example.com/github");
        request.setLeetcode("https://example.com/leetcode");
        request.setHackerrank("https://example.com/hackerrank");
        request.setGeeksforgeeks("https://example.com/geeksforgeeks");

        assertThat(EmailTemplate.generateSubject(request, "Java <Lead>"))
                .isEqualTo("Application for Java <Lead> - Zoë <Example> & O'Neil");
        assertThat(EmailTemplate.generateBody(request, "Java <Lead>", "Example \"R&D\""))
                .startsWith("<html><body><p>Dear Hiring Team,</p>")
                .contains("Java &lt;Lead&gt;", "Example &quot;R&amp;D&quot;",
                        "Zoë &lt;Example&gt; &amp; O&#39;Neil", "zoe&amp;team@example.com", "555-0100",
                        "href=\"https://example.com/resume?q=&quot;draft&quot;&amp;version=&#39;2&#39;\">Resume / CV</a>",
                        "href=\"https://example.com/linkedin\">LinkedIn</a>",
                        "href=\"http://example.com/github\">GitHub</a>",
                        "href=\"https://example.com/leetcode\">LeetCode</a>",
                        "href=\"https://example.com/hackerrank\">HackerRank</a>",
                        "href=\"https://example.com/geeksforgeeks\">GeeksforGeeks</a>")
                .doesNotContain("Java <Lead>", "zoe&team@example.com");
    }

    @Test
    void omitsMissingBlankAndNonHttpLinks() {
        var request = new EmailRequestDTO();
        request.setLinkedin(" ");
        request.setGithub("ftp://example.com/profile");

        assertThat(EmailTemplate.generateBody(request, "Engineer", "Example Labs"))
                .contains("Best regards", "Engineer", "Example Labs")
                .doesNotContain("<a href=", "ftp://", "null");
    }
}
