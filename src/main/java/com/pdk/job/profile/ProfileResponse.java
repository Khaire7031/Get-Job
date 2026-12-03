package com.pdk.job.profile;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.pdk.job.auth.dto.AuthenticatedUser;
import com.pdk.job.service.EmailService.EmailInput;

public record ProfileResponse(UUID profileId, UUID userId, String fullName, String email, ProfileFields profile,
        OffsetDateTime createdAt, OffsetDateTime updatedAt, Long version, int completionPercentage,
        List<String> missingRequiredFields, boolean profileReady, boolean resumeAvailable, boolean applicationReady) {

    @Override
    public String toString() {
        return "ProfileResponse[redacted]";
    }

    static ProfileResponse of(AuthenticatedUser user, ProfileStore.Saved saved) {
        ProfileFields fields = saved == null ? ProfileFields.empty() : saved.fields();
        boolean name = EmailInput.text(user.fullName(), 480);
        boolean email = user.emailVerified() && user.email() != null && !user.email().isBlank();
        boolean phone = fields.phone() != null;
        var groups = List.of(name, email, phone, fields.currentLocation() != null,
                fields.highestQualification() != null || fields.degree() != null,
                fields.institution() != null || fields.graduationYear() != null,
                fields.experienceLevel() != null || fields.totalExperienceMonths() != null,
                !fields.skills().isEmpty(), fields.experienceSummary() != null || !fields.certifications().isEmpty(),
                fields.linkedin() != null || fields.github() != null || fields.portfolio() != null
                        || fields.leetcode() != null || fields.hackerrank() != null || fields.geeksforgeeks() != null);
        int percentage = (int) groups.stream().filter(Boolean::booleanValue).count() * 10;
        List<String> missing = new ArrayList<>();
        if (!name) {
            missing.add("fullName");
        }
        if (!email) {
            missing.add("email");
        }
        if (!phone) {
            missing.add("phone");
        }
        boolean profileReady = missing.isEmpty();
        missing.add("resume");
        return new ProfileResponse(saved == null ? null : saved.id(), user.id(), user.fullName(), user.email(),
                fields, saved == null ? null : saved.createdAt(), saved == null ? null : saved.updatedAt(),
                saved == null ? null : saved.version(), percentage, List.copyOf(missing), profileReady, false, false);
    }
}
