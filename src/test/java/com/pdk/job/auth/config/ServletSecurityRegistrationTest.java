package com.pdk.job.auth.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import com.pdk.job.controller.BaseController;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = ServletSecurityRegistrationTest.WebOnly.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
                "spring.config.location=optional:classpath:/unused/",
                "spring.profiles.active=security-test", "server.address=127.0.0.1"})
class ServletSecurityRegistrationTest {
    @LocalServerPort private int port;

    @Test
    void embeddedServletAppliesSecurityWithoutMockMvcFilterSetup() throws Exception {
        var client = HttpClient.newHttpClient();
        var health = client.send(request("/health").GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, health.statusCode());
        var denied = client.send(request("/email/send").POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(401, denied.statusCode());
        assertTrue(denied.body().contains("authentication_required"));
        assertTrue(denied.headers().firstValue("Set-Cookie").isEmpty());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
    }

    @Configuration(proxyBeanMethods = false)
    @Import({ApiSecurityConfig.class, BaseController.class})
    @ImportAutoConfiguration({TomcatServletWebServerAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class})
    static class WebOnly {
    }
}
