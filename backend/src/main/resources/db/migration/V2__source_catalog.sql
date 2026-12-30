-- Catalog for sources synced from extension indexes (phase 3). Sources that
-- disappear from an index are marked inactive, never hard-deleted.
CREATE TABLE sources (
    id VARCHAR(255) PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    lang VARCHAR(10),
    base_url VARCHAR(2000),
    index_origin VARCHAR(100),
    source_type VARCHAR(100),
    first_seen TIMESTAMP NOT NULL DEFAULT NOW(),
    last_seen TIMESTAMP NOT NULL DEFAULT NOW(),
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE sync_runs (
    id BIGSERIAL PRIMARY KEY,
    started_at TIMESTAMP NOT NULL DEFAULT NOW(),
    finished_at TIMESTAMP,
    sources_added INTEGER NOT NULL DEFAULT 0,
    sources_removed INTEGER NOT NULL DEFAULT 0,
    error TEXT
);
