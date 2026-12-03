ALTER TABLE job_posts
    ADD COLUMN published_at timestamptz(6),
    ADD COLUMN public_visible_at timestamptz(6),
    ADD CONSTRAINT ck_job_publication CHECK (
        (published_at IS NULL AND public_visible_at IS NULL)
        OR (published_at IS NOT NULL AND public_visible_at IS NOT NULL
            AND status IS NOT NULL AND status IN ('ACTIVE', 'CLOSED', 'EXPIRED', 'ARCHIVED')
            AND isfinite(published_at) AND isfinite(public_visible_at)
            AND public_visible_at = published_at + interval '72 hours')
    );

CREATE INDEX ix_job_public_discovery ON job_posts (public_visible_at DESC, id)
    WHERE status = 'ACTIVE' AND published_at IS NOT NULL
      AND public_job_description IS NOT NULL AND public_application_instructions IS NOT NULL;
