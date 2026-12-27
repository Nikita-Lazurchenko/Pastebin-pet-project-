CREATE SCHEMA IF NOT EXISTS pastebin;

CREATE TABLE IF NOT EXISTS pastebin.users(
    id BIGSERIAL PRIMARY KEY,
    firstname VARCHAR(50) NOT NULL,
    lastname VARCHAR(50) NOT NULL,
    username VARCHAR(50) NOT NULL UNIQUE,
    email VARCHAR(255) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    role VARCHAR(50) NOT NULL
);

CREATE TABLE IF NOT EXISTS pastebin.pastes(
    id BIGSERIAL PRIMARY KEY,
    paste_hash VARCHAR(50) NOT NULL UNIQUE,
    google_file_id VARCHAR(128) UNIQUE,
    category VARCHAR(50) NOT NULL,
    tags TEXT[],
    expiration VARCHAR(50) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMP NOT NULL,
    access VARCHAR(50) NOT NULL,
    two_factor_authentication BOOLEAN NOT NULL,
    title VARCHAR(128) NOT NULL,
    views BIGINT DEFAULT 0,
    author_id BIGINT NOT NULL,
    author_username VARCHAR(50) NOT NULL
);

CREATE TABLE IF NOT EXISTS pastebin.author_ratings(
    user_id BIGINT PRIMARY KEY,
    rating DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_pastes_tags ON pastebin.pastes USING GIN (tags);
CREATE INDEX IF NOT EXISTS idx_pastes_author_id ON pastebin.pastes(author_id);
CREATE INDEX IF NOT EXISTS idx_pastes_created_at ON pastebin.pastes(created_at DESC);
