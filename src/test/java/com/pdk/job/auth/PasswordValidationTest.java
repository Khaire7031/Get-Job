package com.pdk.job.auth;

import com.pdk.job.auth.dto.RegistrationRequest;
import com.pdk.job.controller.ApiFailure;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

class PasswordValidationTest {
    @Test
    void preservesLongUnicodePasswordAndAcceptsExactLimit() {
        String password = "🌐".repeat(128);
        assertEquals(password, parse(password).password());
        assertFalse(parse(password).toString().contains(password));
    }

    @Test
    void rejectsShortOverlongControlAndWhitespaceOnlyPasswords() {
        for (String password : new String[]{"too-short", "🌐".repeat(129), "a".repeat(12) + "\n", " ".repeat(12)}) {
            assertEquals("invalid_password", assertThrows(ApiFailure.class, () -> parse(password)).code());
        }
    }

    @Test
    void rejectsMalformedAndOverlongMailboxComponents() {
        for (String email : new String[]{
                ".first@example.com", "last.@example.com", "two..dots@example.com",
                "a".repeat(65) + "@example.com", "x@" + "a".repeat(64) + ".com",
                "x@" + ("a".repeat(63) + ".").repeat(4) + "com", "\ncandidate@example.com"
        }) {
            var node = JsonMapper.builder().build().createObjectNode().put("fullName", "Candidate")
                    .put("email", email).put("password", "Long password");
            assertEquals("invalid_email", assertThrows(ApiFailure.class,
                    () -> RegistrationRequest.parse(node, 12)).code());
        }
    }

    @Test
    void rejectsOverlongAndControlContainingNames() {
        for (String name : new String[]{"a".repeat(121), "\nCandidate", "Example\u2028Candidate", "Example\u2029Candidate", "Example\ud800Candidate"}) {
            var node = JsonMapper.builder().build().createObjectNode().put("fullName", name)
                    .put("email", "candidate@example.com").put("password", "Long password");
            assertEquals("invalid_registration_input", assertThrows(ApiFailure.class,
                    () -> RegistrationRequest.parse(node, 12)).code());
        }
    }

    private RegistrationRequest parse(String password) {
        var node = JsonMapper.builder().build().createObjectNode()
                .put("fullName", "Candidate").put("email", "candidate@example.com").put("password", password);
        return RegistrationRequest.parse(node, 12);
    }
}
