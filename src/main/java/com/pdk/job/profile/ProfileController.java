package com.pdk.job.profile;

import java.io.IOException;
import java.util.Collections;
import java.util.UUID;
import java.util.regex.Pattern;

import com.pdk.job.auth.config.JwtEnabled;
import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.controller.ApiFailure;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@RestController
@JwtEnabled
@Profile("development & !production & !staging")
@RequestMapping(ProfileController.PATH)
public class ProfileController {
    public static final String PATH = "/api/candidates/me/profile";
    static final int MAX_BODY_BYTES = 128 * 1024;
    private static final String EMPTY = "\"profile-empty\"";
    private static final Pattern VERSION = Pattern.compile("\"profile-([0-9a-f-]{36})-(0|[1-9][0-9]{0,18})\"");
    private final ProfileStore profiles;
    private final JsonMapper mapper;

    public ProfileController(ProfileStore profiles, JsonMapper mapper) {
        this.profiles = profiles;
        this.mapper = mapper;
    }

    @GetMapping
    public ResponseEntity<ProfileResponse> get(@AuthenticationPrincipal AuthenticatedUser user) {
        requireVerifiedCandidate(user);
        return response(user, profiles.find(user.id()).orElse(null));
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProfileResponse> put(@AuthenticationPrincipal AuthenticatedUser user,
            HttpServletRequest request) throws IOException {
        requireVerifiedCandidate(user);
        Precondition current = precondition(request);
        ProfileFields fields = requestFields(request);
        var saved = current.id() == null ? profiles.create(user.id(), fields)
                : profiles.replace(user.id(), current.id(), current.version(), fields);
        return response(user, saved.orElseThrow(() -> new ApiFailure(412, "profile_version_stale",
                "Reload the profile before saving changes.")));
    }

    private static void requireVerifiedCandidate(AuthenticatedUser user) {
        if (user == null || !"CANDIDATE".equals(user.role()) || !user.emailVerified()) {
            throw new ApiFailure(403, "forbidden", "Verified candidate access is required.");
        }
    }

    private ProfileFields requestFields(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            throw oversized();
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw oversized();
        }
        try {
            return ProfileRequest.parse(mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(body));
        } catch (JacksonException invalid) {
            throw new ApiFailure(400, "invalid_request", "Supply a valid JSON object without duplicate fields.");
        }
    }

    private static ApiFailure oversized() {
        return new ApiFailure(413, "profile_too_large", "The profile request exceeds 128 KiB.");
    }

    private record Precondition(UUID id, long version) {}

    private static Precondition precondition(HttpServletRequest request) {
        var values = Collections.list(request.getHeaders(HttpHeaders.IF_MATCH));
        if (values.isEmpty()) {
            throw new ApiFailure(428, "profile_version_required", "Supply the current profile ETag using If-Match.");
        }
        if (values.size() == 1) {
            String tag = values.get(0).strip();
            if (EMPTY.equals(tag)) {
                return new Precondition(null, 0);
            }
            var match = VERSION.matcher(tag);
            if (match.matches()) {
                try {
                    UUID id = UUID.fromString(match.group(1));
                    if (id.toString().equals(match.group(1))) {
                        return new Precondition(id, Long.parseLong(match.group(2)));
                    }
                } catch (IllegalArgumentException invalid) {
                    // The same generic response covers every invalid validator.
                }
            }
        }
        throw new ApiFailure(400, "invalid_profile_version", "Supply one strong profile ETag using If-Match.");
    }

    private static ResponseEntity<ProfileResponse> response(AuthenticatedUser user, ProfileStore.Saved saved) {
        String tag = saved == null ? EMPTY : "\"profile-%s-%d\"".formatted(saved.id(), saved.version());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(tag).body(ProfileResponse.of(user, saved));
    }

    @ExceptionHandler(ProfileRequest.InvalidFields.class)
    ProblemDetail invalidFields(ProfileRequest.InvalidFields invalid) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, invalid.getMessage());
        problem.setProperty("code", "invalid_fields");
        problem.setProperty("errors", invalid.errors);
        return problem;
    }
}
