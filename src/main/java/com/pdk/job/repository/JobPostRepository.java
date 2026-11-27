package com.pdk.job.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import com.pdk.job.entity.JobPost;

public interface JobPostRepository extends JpaRepository<JobPost, UUID> {

    boolean existsByPostUrl(String postUrl);
}