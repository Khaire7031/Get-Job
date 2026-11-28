package com.pdk.job.service.EmailService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import com.pdk.job.dto.EmailRequestDTO;

final class CandidateIntroduction {
    private CandidateIntroduction() {}

    static String compose(EmailRequestDTO request) {
        List<String> sentences = new ArrayList<>();
        String education = clean(request.getEducation());
        String institution = clean(request.getInstitution());
        if (!education.isEmpty()) {
            sentences.add(sentence("My educational background includes " + education
                    + (institution.isEmpty() ? "" : " from " + institution)));
        } else if (!institution.isEmpty()) {
            sentences.add(sentence("My educational institution is " + institution));
        }
        List<String> skills = distinct(request.getSkills());
        if (!skills.isEmpty()) {
            sentences.add(sentence((skills.size() == 1 ? "One of my skills is " : "My skills include ") + join(skills)));
        }
        String experience = clean(request.getExperienceSummary());
        if (!experience.isEmpty()) {
            sentences.add(sentence(experience));
        }
        List<String> certifications = distinct(request.getCertifications());
        if (!certifications.isEmpty()) {
            sentences.add(sentence((certifications.size() == 1 ? "My certification is " : "My certifications include ")
                    + join(certifications)));
        }
        return String.join(" ", sentences);
    }

    private static List<String> distinct(List<String> values) {
        var unique = new LinkedHashMap<String, String>();
        if (values != null) {
            for (String value : values) {
                String text = clean(value);
                if (!text.isEmpty()) {
                    unique.putIfAbsent(text.toLowerCase(Locale.ROOT), text);
                }
            }
        }
        return List.copyOf(unique.values());
    }

    private static String join(List<String> values) {
        int last = values.size() - 1;
        return switch (last) {
            case 0 -> values.get(0);
            case 1 -> values.get(0) + " and " + values.get(1);
            default -> String.join(", ", values.subList(0, last)) + ", and " + values.get(last);
        };
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static String sentence(String text) {
        return ".!?。！？".indexOf(text.charAt(text.length() - 1)) >= 0 ? text : text + ".";
    }
}
