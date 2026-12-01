package com.pdk.job.controller;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;

import com.pdk.job.service.EmailService.EmailService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.servlet.autoconfigure.MultipartAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(classes = EmailUploadLimitTest.WebOnly.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.location=classpath:/application.properties", "spring.profiles.active=upload-test",
                "server.address=127.0.0.1"})
class EmailUploadLimitTest {
    private static final String BOUNDARY = "gjn-upload-test";
    private static final int MIB = 1024 * 1024;
    @LocalServerPort private int port;
    @MockitoBean private EmailService service;

    @Configuration(proxyBeanMethods = false)
    @Import({EmailController.class, ApiExceptionHandler.class})
    @ImportAutoConfiguration({TomcatServletWebServerAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, MultipartAutoConfiguration.class})
    static class WebOnly {
        @Bean
        org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter> fixturePrincipal() {
            return new org.springframework.boot.web.servlet.FilterRegistrationBean<>((request, response, chain) ->
                    chain.doFilter(new jakarta.servlet.http.HttpServletRequestWrapper(
                            (jakarta.servlet.http.HttpServletRequest) request) {
                        @Override
                        public java.security.Principal getUserPrincipal() {
                            return EmailControllerTest.candidatePrincipal();
                        }
                    }, response));
        }
    }

    @Test
    void rejectsFileOverFiveMebibytes() throws Exception {
        assertRejected(send(5 * MIB + 1, 0));
    }

    @Test
    void rejectsRequestOverSixMebibytesEvenWhenEachFileFits() throws Exception {
        assertRejected(send(4 * MIB, 2 * MIB));
    }

    @Test
    void routesAResumeAtTheFileSizeLimitToTheService() throws Exception {
        when(service.sendApplicationEmail(any(), any())).thenReturn("Application email sent successfully!");
        assertThat(send(5 * MIB, 0).statusCode()).isEqualTo(200);
        verify(service).sendApplicationEmail(any(), any());
    }

    private void assertRejected(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("upload_too_large");
        verifyNoInteractions(service);
    }

    private HttpResponse<String> send(int resumeLength, int extraLength) throws Exception {
        var body = new ByteArrayOutputStream();
        body.writeBytes(("""
                --%s
                Content-Disposition: form-data; name="application"
                Content-Type: application/json

                {"jobId":"00000000-0000-4000-8000-000000000001","candidateName":"Example Candidate",
                 "candidateEmail":"candidate@example.com","phone":"+919000000000","replySharingConsent":true}
                """).formatted(BOUNDARY).replace("\n", "\r\n").getBytes(StandardCharsets.US_ASCII));
        appendFile(body, "resume", resumeLength);
        if (extraLength > 0) appendFile(body, "extra", extraLength);
        body.writeBytes(("--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));

        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/email/send"))
                .timeout(java.time.Duration.ofSeconds(15))
                .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private void appendFile(ByteArrayOutputStream body, String name, int length) {
        String headers = "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name
                + "\"; filename=\"synthetic.pdf\"\r\nContent-Type: application/pdf\r\n\r\n";
        body.writeBytes(headers.getBytes(StandardCharsets.US_ASCII));
        body.writeBytes(new byte[length]);
        body.writeBytes("\r\n".getBytes(StandardCharsets.US_ASCII));
    }
}
