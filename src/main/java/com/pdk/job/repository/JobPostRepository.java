package com.pdk.job.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import com.pdk.job.entity.JobPost;

public interface JobPostRepository extends JpaRepository<JobPost, UUID> {

    @org.springframework.data.jpa.repository.Query("select j.postUrl from JobPost j where j.postUrl in :urls")
    java.util.List<String> findExistingPostUrls(@org.springframework.data.repository.query.Param("urls")
            java.util.Set<String> urls);

    boolean existsByPostUrl(String postUrl);
}