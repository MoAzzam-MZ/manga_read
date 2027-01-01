-- Read history (phase 5). One row per chapter, bumped to the newest read time
-- when a chapter is completed so the list is "last read per chapter".
CREATE TABLE history (
    id BIGSERIAL PRIMARY KEY,
    work_id BIGINT NOT NULL REFERENCES works(id) ON DELETE CASCADE,
    chapter_id BIGINT NOT NULL REFERENCES chapters(id) ON DELETE CASCADE,
    read_at TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT history_chapter_unique UNIQUE (chapter_id)
);

CREATE INDEX history_read_at_idx ON history (read_at DESC);
