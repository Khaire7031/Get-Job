package com.pdk.job.service.EmailService;

import java.util.List;
import com.pdk.job.dto.EmailRequestDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class CandidateIntroductionTest {
    private final EmailRequestDTO request = new EmailRequestDTO();

    @Test
    void composesOnlySuppliedFactsAndDeduplicatesLists() {
        request.setEducation(" B.Tech in Information Technology ");
        request.setInstitution("École Example");
        request.setSkills(List.of(" Java ", "React", "java", "TypeScript"));
        request.setExperienceSummary("I built an inventory API for a team project.");
        request.setCertifications(List.of(" Example Certification", "example certification", "第二認定"));
        assertThat(CandidateIntroduction.compose(request)).isEqualTo(
                "My educational background includes B.Tech in Information Technology from École Example. "
                + "My skills include Java, React, and TypeScript. I built an inventory API for a team project. "
                + "My certifications include Example Certification and 第二認定.");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            education | My educational background includes Information Technology.
            institution | My educational institution is Example Institute.
            educationAndInstitution | My educational background includes Information Technology from Example Institute.
            skill | One of my skills is Java.
            skills | My skills include Java and React.
            experience | I volunteered on a team project.
            certification | My certification is Example Certificate.
            """)
    void handlesPartialProfiles(String field, String expected) {
        switch (field) {
            case "education" -> request.setEducation("Information Technology");
            case "institution" -> request.setInstitution("Example Institute");
            case "educationAndInstitution" -> {
                request.setEducation("Information Technology");
                request.setInstitution("Example Institute");
            }
            case "skill" -> request.setSkills(List.of("Java"));
            case "skills" -> request.setSkills(List.of("Java", "React"));
            case "experience" -> request.setExperienceSummary("I volunteered on a team project");
            case "certification" -> request.setCertifications(List.of("Example Certificate"));
            default -> throw new AssertionError(field);
        }
        assertThat(CandidateIntroduction.compose(request)).isEqualTo(expected);
    }

    @Test
    void omitsMissingOrEmptyFields() {
        assertThat(CandidateIntroduction.compose(request)).isEmpty();
        request.setEducation("");
        request.setInstitution(" ");
        request.setExperienceSummary("");
        request.setSkills(List.of());
        request.setCertifications(List.of());
        assertThat(CandidateIntroduction.compose(request)).isEmpty();
    }
}
