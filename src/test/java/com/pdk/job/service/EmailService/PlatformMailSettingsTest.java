package com.pdk.job.service.EmailService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.*;

class PlatformMailSettingsTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(PlatformMailSettings.class);

    @Test
    void disabledDeliveryCanLoadWithoutAnyMailConfiguration() {
        context.run(result -> {
            assertThat(result).hasSingleBean(PlatformMailSettings.class);
            assertThatThrownBy(result.getBean(PlatformMailSettings.class)::requireDeliveryConfiguration)
                    .hasMessageContaining("GOOGLE_CLIENT_ID");
        });
    }

    @Test
    void googleSignInIdDoesNotProvideGmailAuthorization() {
        context.withPropertyValues("gjn.auth.google-sign-in-client-id=fake.apps.googleusercontent.com")
                .run(result -> assertThatThrownBy(result.getBean(PlatformMailSettings.class)::requireDeliveryConfiguration)
                        .hasMessageContaining("GOOGLE_CLIENT_ID"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"invalid", "a@example.com,b@example.com", "a@example.com\r\nBcc: b@example.com"})
    void validatesEachAddressWithSanitizedDiagnostics(String unsafe) {
        String valid = "valid@example.com";
        assertInvalid(new PlatformMailSettings("id", "secret", "token", unsafe, "Platform", valid, valid),
                "MAIL_SENDER_EMAIL");
        assertInvalid(new PlatformMailSettings("id", "secret", "token", valid, "Platform", unsafe, valid),
                "MAIL_REPLY_TO");
        assertInvalid(new PlatformMailSettings("id", "secret", "token", valid, "Platform", valid, unsafe),
                "SUPPORT_EMAIL");
    }

    @Test
    void rejectsInjectedDisplayNameAndCredentialPlaceholders() {
        String valid = "valid@example.com";
        assertInvalid(new PlatformMailSettings("id", "secret", "token", valid, "Platform\nBcc: x",
                valid, valid), "MAIL_SENDER_NAME");
        assertInvalid(new PlatformMailSettings("id", "replace-with-google-secret", "token", valid, "Platform",
                valid, valid), "GOOGLE_CLIENT_SECRET");
    }

    private static void assertInvalid(PlatformMailSettings settings, String variable) {
        assertThatThrownBy(settings::requireDeliveryConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Email delivery requires a valid " + variable + ".")
                .hasNoCause();
    }
}
