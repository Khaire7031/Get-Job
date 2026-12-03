package com.pdk.job.profile;

import java.util.List;

public record ProfileFields(
        String phone,
        String currentLocation,
        String highestQualification,
        String degree,
        String institution,
        Integer graduationYear,
        ExperienceLevel experienceLevel,
        Integer totalExperienceMonths,
        String currentCompany,
        String currentDesignation,
        List<String> skills,
        String experienceSummary,
        List<String> certifications,
        String linkedin,
        String github,
        String portfolio,
        String leetcode,
        String hackerrank,
        String geeksforgeeks) {
    public enum ExperienceLevel { FRESHER, EXPERIENCED }

    @Override
    public String toString() {
        return "ProfileFields[redacted]";
    }

    static ProfileFields empty() {
        return new ProfileFields(
            null, null, null, null, null, null, null, null, null, null, List.of(), null, List.of(), null, null, null, null, null, null);
    }
}
