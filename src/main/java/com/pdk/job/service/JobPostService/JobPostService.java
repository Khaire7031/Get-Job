package com.pdk.job.service.JobPostService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.pdk.job.dto.JobPostRequestDTO;
import com.pdk.job.controller.ApiFailure;
import com.pdk.job.entity.JobPost;
import com.pdk.job.repository.JobPostRepository;

@Service
public class JobPostService {
        private static final String DUPLICATE_POST_MESSAGE = "This LinkedIn post has already been added.";
        private static final String POST_URL_CONSTRAINT = "uq_job_posts_post_url";

        private final JobPostRepository jobPostRepository;
        private final JsonMapper jsonMapper;

        public JobPostService(
                        JobPostRepository jobPostRepository,
                        JsonMapper jsonMapper) {

                this.jobPostRepository = jobPostRepository;
                this.jsonMapper = jsonMapper;
        }

        @Transactional
        public JobPost createJobPost(JobPostRequestDTO request) {

                if (request.getPostUrl() != null
                                && jobPostRepository.existsByPostUrl(request.getPostUrl())) {
                        throw new ApiFailure(409, "duplicate_job", DUPLICATE_POST_MESSAGE);
                }

                try {
                        JobPost job = new JobPost();

                        job.setSourcePlatform(request.getSourcePlatform());
                        job.setPostUrl(request.getPostUrl());
                        job.setOriginalPostText(request.getOriginalPostText());
                        job.setPostImageUrl(request.getPostImageUrl());

                        job.setPostedByName(request.getPostedByName());
                        job.setPostedByLinkedin(request.getPostedByLinkedin());
                        job.setPostedByDesignation(request.getPostedByDesignation());
                        job.setPostedByImageUrl(request.getPostedByImageUrl());
                        job.setPostedDateText(request.getPostedDateText());
                        job.setVisibility(request.getVisibility());

                        job.setCompanyName(request.getCompanyName());
                        job.setCompanyLinkedinUrl(request.getCompanyLinkedinUrl());
                        job.setCompanyWebsite(request.getCompanyWebsite());

                        job.setJobTitle(request.getJobTitle());
                        job.setLocation(request.getLocation());
                        job.setWorkMode(request.getWorkMode());
                        job.setEmploymentType(request.getEmploymentType());
                        job.setExperience(request.getExperience());
                        job.setSalary(request.getSalary());
                        job.setDomain(request.getDomain());
                        job.setProject(request.getProject());
                        job.setJobDescription(request.getJobDescription());

                        job.setKeySkills(
                                        jsonMapper.writeValueAsString(request.getKeySkills()));

                        job.setHashtags(
                                        jsonMapper.writeValueAsString(request.getHashtags()));

                        job.setHrName(request.getHrName());
                        job.setHrFirstName(request.getHrFirstName());
                        job.setHrLastName(request.getHrLastName());
                        job.setHrDesignation(request.getHrDesignation());
                        job.setHrLinkedinUrl(request.getHrLinkedinUrl());
                        job.setHrEmail(request.getHrEmail());

                        job.setAdditionalContacts(
                                        jsonMapper.writeValueAsString(
                                                        request.getAdditionalContacts()));

                        job.setApplicationEmail(request.getApplicationEmail());
                        job.setApplicationUrl(request.getApplicationUrl());
                        job.setApplicationInstructions(
                                        request.getApplicationInstructions());
                        job.setApplicationDeadline(request.getApplicationDeadline());

                        job.setStatus("ACTIVE");

                        LocalDateTime now = LocalDateTime.now();
                        job.setCreatedAt(now);
                        job.setUpdatedAt(now);

                        return jobPostRepository.saveAndFlush(job);

                } catch (DataIntegrityViolationException e) {
                        if (e.getCause() instanceof ConstraintViolationException violation
                                        && "23505".equals(violation.getSQLState())
                                        && POST_URL_CONSTRAINT.equals(violation.getConstraintName())) {
                                throw new ApiFailure(409, "duplicate_job", DUPLICATE_POST_MESSAGE, e);
                        }
                        throw e;
                } catch (Exception e) {
                        throw new RuntimeException(
                                        "Unable to save job post.", e);
                }
        }

        // Get all job posts
        public List<JobPost> getAllJobPosts() {
                return jobPostRepository.findAll();
        }

        // Get a job post by ID
        public JobPost getJobPostById(UUID id) {
                return jobPostRepository.findById(id)
                                .orElseThrow(() -> new ApiFailure(404, "job_not_found", "The requested job could not be found."));
        }

        public static boolean isPublic(JobPost job) {
                if (job == null || !"ACTIVE".equalsIgnoreCase(job.getStatus())) {
                        return false;
                }
                String visibility = job.getVisibility();
                return visibility == null || visibility.isBlank()
                                || "PUBLIC".equalsIgnoreCase(visibility.strip())
                                || "ANYONE".equalsIgnoreCase(visibility.strip());
        }
}
