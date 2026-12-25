CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(100) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL
);

CREATE TABLE works (
    id BIGSERIAL PRIMARY KEY,
    source_id VARCHAR(100) NOT NULL,
    external_id VARCHAR(255) NOT NULL,
    title VARCHAR(500) NOT NULL,
    cover_url VARCHAR(2000),
    CONSTRAINT works_source_external_unique UNIQUE (source_id, external_id)
);

CREATE TABLE chapters (
    id BIGSERIAL PRIMARY KEY,
    work_id BIGINT NOT NULL REFERENCES works(id) ON DELETE CASCADE,
    external_id VARCHAR(255),
    number DOUBLE PRECISION NOT NULL,
    title VARCHAR(500),
    file_ref VARCHAR(2000)
);

CREATE TABLE categories (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE
);

CREATE TABLE library_entries (
    id BIGSERIAL PRIMARY KEY,
    work_id BIGINT UNIQUE REFERENCES works(id) ON DELETE CASCADE,
    anilist_id BIGINT UNIQUE,
    category_id BIGINT REFERENCES categories(id) ON DELETE SET NULL,
    status VARCHAR(50) NOT NULL,
    chapters_read INTEGER NOT NULL DEFAULT 0,
    added_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE progress (
    id BIGSERIAL PRIMARY KEY,
    chapter_id BIGINT NOT NULL UNIQUE REFERENCES chapters(id) ON DELETE CASCADE,
    page_index INTEGER NOT NULL DEFAULT 0,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE TABLE settings (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    reading_direction VARCHAR(20) NOT NULL DEFAULT 'LTR',
    fit_mode VARCHAR(20) NOT NULL DEFAULT 'cover',
    theme VARCHAR(20) NOT NULL DEFAULT 'dark'
);
