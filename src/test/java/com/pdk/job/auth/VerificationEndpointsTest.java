package com.pdk.job.auth;

import jakarta.servlet.http.Cookie;

import com.pdk.job.auth.controller.AuthController;
import com.pdk.job.auth.service.AuthRateLimiter;
import com.pdk.job.auth.service.RegistrationService;
import com.pdk.job.controller.ApiExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static com.pdk.job.auth.service.AuthRateLimiter.Action.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class VerificationEndpointsTest {
    private final RegistrationService service = mock(RegistrationService.class);
    private final AuthRateLimiter limits = mock(AuthRateLimiter.class);
    private final String secret = "s".repeat(43);

    private final String email = "candidate@example.com";
    private final String verification = """
            {"email":"Candidate@Example.COM","otp":"000042"}
            """;
    private final org.springframework.test.web.servlet.MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new AuthController(service, limits, mock(com.pdk.job.auth.service.VerificationChallengeService.class), 12))
                    .setControllerAdvice(new ApiExceptionHandler()).build();

    @BeforeEach
    void admit() {
        when(limits.allowIp(anyString())).thenReturn(true);
        when(limits.allowEmail(any(), anyString())).thenReturn(true);
    }

    @Test
    void acceptsLeadingZerosAndNeverIssuesCredentials() throws Exception {
        when(service.verify(email, secret, "000042")).thenReturn(true, false);
        verifyEmail(verification).andExpect(status().isNoContent()).andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")))
                .andExpect(content().string(""));
        verifyEmail(verification).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_verification"));
        verify(service, times(2)).verify(email, secret, "000042");
    }

    @Test
    void validatesOtpAndRejectsObsoleteFields() throws Exception {
        verifyEmail("[]").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        verifyEmail("{\"role\":\"ADMIN\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_request"));
        verifyEmail(verification.replace("000042", "42")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_otp_format"));
        verifyEmail("{\"email\":\"candidate@example.com\",\"otp\":\"000042\",\"password\":\"unused\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        verifyEmail("{\"email\":\"candidate@example.com\",\"otp\":\"000042\",\"challengeId\":\"unused\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_request"));
        verifyNoInteractions(service);
    }

    @Test
    void leavesPerAddressLimitsAndResendEligibilityPrivate() throws Exception {
        String eligible = resendOtp().andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        when(limits.allowEmail(RESEND, email)).thenReturn(false);
        resendOtp().andExpect(status().isAccepted()).andExpect(content().string(eligible));
        verify(service).resend(email, secret);
        when(limits.allowEmail(VERIFY, email)).thenReturn(false);
        verifyEmail(verification).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_verification"));
        verifyNoMoreInteractions(service);
    }

    @Test
    void ipLimitReturnsRetryAfterWithoutRevealingAccountState() throws Exception {
        when(limits.allowIp(anyString())).thenReturn(false);
        resendOtp().andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "3600"))
                .andExpect(jsonPath("$.code").value("rate_limited"));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsVerificationWithoutBrowserCookie() throws Exception {
        mvc.perform(post("/api/auth/verify-email").contentType("application/json").content(verification))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid_verification"))
                .andExpect(header().doesNotExist("Set-Cookie"));
        verify(service).verify(email, null, "000042");
    }

    private org.springframework.test.web.servlet.ResultActions verifyEmail(String body) throws Exception {
        return mvc.perform(post("/api/auth/verify-email").contentType("application/json").cookie(new Cookie("__Host-gjn-registration", secret)).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions resendOtp() throws Exception {
        return mvc.perform(post("/api/auth/resend-otp").contentType("application/json")
                .cookie(new Cookie("__Host-gjn-registration", secret)).content("{\"email\":\"Candidate@Example.COM\"}"));
    }
}
