package com.pdk.job.auth;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.pdk.job.auth.controller.AuthController;
import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.auth.service.RegistrationService;
import com.pdk.job.auth.service.AuthRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import com.pdk.job.controller.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AuthControllerTest {
    private static final String REQUEST = """
            {"fullName":" Example Candidate ","email":" Candidate.Test+apply@EXAMPLE.COM ","password":"Example-Password-2026"}
            """;
    private final RegistrationService registration = mock(RegistrationService.class);
    private final AuthRateLimiter limits = mock(AuthRateLimiter.class);
    private final com.pdk.job.auth.service.VerificationChallengeService challenges = mock(com.pdk.job.auth.service.VerificationChallengeService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AuthController(registration, limits, challenges, 12))
            .setControllerAdvice(new ApiExceptionHandler()).build();

    @BeforeEach
    void allowRequests() {
        when(challenges.newRegistrationSecret()).thenReturn("a".repeat(43));
        when(limits.allowIp(anyString())).thenReturn(true);
        when(limits.allowEmail(any(), anyString())).thenReturn(true);
    }

    @Test
    void acceptsRegistrationWithoutIdentitySecretsOrDeliveryClaims() throws Exception {
        String first = mvc.perform(post("/api/auth/register").contentType("application/json").content(REQUEST))
                .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("__Host-gjn-registration="), org.hamcrest.Matchers.containsString("Secure"), org.hamcrest.Matchers.containsString("HttpOnly"), org.hamcrest.Matchers.containsString("SameSite=Strict"))))
                .andExpect(jsonPath("$.message").value("Registration request received. If eligible, a verification email may follow."))
                .andExpect(jsonPath("$.passwordHash").doesNotExist()).andExpect(jsonPath("$.challengeDigest").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/auth/register").contentType("application/json").content(REQUEST))
                .andExpect(status().isAccepted()).andExpect(content().string(first));
        verify(registration, times(2)).register(new RegistrationRequest("Example Candidate",
                "Candidate.Test+apply@EXAMPLE.COM", "Example-Password-2026"), "a".repeat(43));
    }

    @Test
    void preservesBrowserProofAndGenericResponseWhenEmailQuotaSuppressesRegistration() throws Exception {
        when(limits.allowEmail(any(), anyString())).thenReturn(false);
        String existing = "b".repeat(43);
        mvc.perform(post("/api/auth/register").contentType("application/json").content(REQUEST)
                        .cookie(new jakarta.servlet.http.Cookie("__Host-gjn-registration", existing)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString(existing)));
        verifyNoInteractions(registration);
        verify(challenges, never()).newRegistrationSecret();
    }

    @ParameterizedTest
    @CsvSource(value = {
            "{}|invalid_registration_input",
            "{\"fullName\":\"Candidate\",\"email\":\"invalid\"}|invalid_email",
            "{\"fullName\":\"Candidate\",\"email\":\"test@example.com\"}|invalid_password",
            "{\"fullName\":\"Candidate\",\"email\":\"test@example.com\",\"password\":\"weak\"}|invalid_password",
            "{\"role\":\"ADMIN\"}|unsupported_registration_field",
            "{\"role\":\"HR\"}|unsupported_registration_field",
            "{\"user\":{\"role\":\"ADMIN\"}}|unsupported_registration_field",
            "{\"passwordHash\":\"x\"}|unsupported_registration_field",
            "[]|invalid_request",
            "{|invalid_request"
    }, delimiter = '|')
    void rejectsInvalidRegistration(String body, String code) throws Exception {
        mvc.perform(post("/api/auth/register").contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(registration);
    }

    @Test
    void mvcDebugLogsRedactRegistrationPasswordAndOtp() throws Exception {
        var logger = (Logger) LoggerFactory.getLogger(
                "org.springframework.web.servlet.mvc.method.annotation.RequestResponseBodyMethodProcessor");
        var previous = logger.getLevel();
        var capture = new ListAppender<ILoggingEvent>();
        capture.start();
        logger.addAppender(capture);
        logger.setLevel(Level.DEBUG);
        try {
            mvc.perform(post("/api/auth/register").contentType("application/json").content(REQUEST))
                    .andExpect(status().isAccepted());
            mvc.perform(post("/api/auth/verify-email").contentType("application/json")
                            .content("{\"email\":\"test@example.com\",\"otp\":\"037294\"}"))
                    .andExpect(status().isBadRequest());
            var messages = capture.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertEquals(2, messages.stream().filter(message -> message.contains("AuthRequestBody[redacted]")).count());
            assertFalse(messages.stream().anyMatch(message ->
                    message.contains("Example-Password-2026") || message.contains("037294")));
        } finally {
            logger.setLevel(previous);
            logger.detachAppender(capture);
            capture.stop();
        }
    }

    @Test
    void rejectsAnUnsafeConfiguredPasswordPolicy() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AuthController(registration, limits, challenges, 11));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AuthController(registration, limits, challenges, 129));
    }

    @Test
    void hidesStorageFailures() throws Exception {
        doThrow(new IllegalStateException("internal data")).when(registration).register(any(), anyString());
        mvc.perform(post("/api/auth/register").contentType("application/json").content(REQUEST))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("registration_unavailable"))
                .andExpect(jsonPath("$.detail").value("Registration is temporarily unavailable."));
    }
}
