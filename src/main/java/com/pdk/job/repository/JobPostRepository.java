package com.pdk.job.repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.pdk.job.entity.JobPost;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobPostRepository extends JpaRepository<JobPost, UUID> {

    interface Publication {
        UUID getId();
        String getPublishedAt();
        String getPublicVisibleAt();
    }

    String PUBLICATION_COLUMNS = """
            SELECT id,
                   to_char(published_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') AS "publishedAt",
                   to_char(public_visible_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') AS "publicVisibleAt"
            FROM job_posts
            """;

    String DISCOVERABLE = """
            WHERE status = 'ACTIVE' AND published_at IS NOT NULL
              AND public_visible_at <= :now
              AND public_job_description IS NOT NULL AND public_application_instructions IS NOT NULL
              AND lower(btrim(coalesce(visibility, ''))) IN ('', 'public', 'anyone')
              AND (application_deadline IS NULL OR application_deadline >= :today)
            """;

    // Native projections keep the V12 columns outside the V10 Hibernate mapping.
    @Query(value = PUBLICATION_COLUMNS + " WHERE id IN (:ids) AND published_at IS NOT NULL", nativeQuery = true)
    List<Publication> findPublications(Collection<UUID> ids);

    @Modifying
    @Query(value = """
            UPDATE job_posts SET published_at = :published, public_visible_at = :visible
            WHERE id = :id AND published_at IS NULL
            """, nativeQuery = true)
    int recordPublication(UUID id, OffsetDateTime published, OffsetDateTime visible);

    @Query(value = PUBLICATION_COLUMNS + DISCOVERABLE + """
            ORDER BY public_visible_at DESC, id
            LIMIT :size OFFSET :offset
            """, nativeQuery = true)
    List<Publication> discover(OffsetDateTime now, String today, int size, long offset);

    @Query(value = "SELECT count(*) FROM job_posts " + DISCOVERABLE, nativeQuery = true)
    long countDiscoverable(OffsetDateTime now, String today);

    @Query("select j.postUrl from JobPost j where j.postUrl in :urls")
    List<String> findExistingPostUrls(java.util.Set<String> urls);

    boolean existsByPostUrl(String postUrl);
}
