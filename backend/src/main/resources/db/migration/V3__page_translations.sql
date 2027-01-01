-- AI page translation cache: one row per (source, chapter, page). The boxes
-- column holds the Arabic overlay boxes (0-1000 coordinates) as JSON.
CREATE TABLE page_translations (
    id BIGSERIAL PRIMARY KEY,
    source_id VARCHAR(255) NOT NULL,
    chapter_id VARCHAR(500) NOT NULL,
    page_index INTEGER NOT NULL,
    boxes JSONB NOT NULL DEFAULT '[]',
    source_lang VARCHAR(10),
    skipped BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT page_translations_unique UNIQUE (source_id, chapter_id, page_index)
);
