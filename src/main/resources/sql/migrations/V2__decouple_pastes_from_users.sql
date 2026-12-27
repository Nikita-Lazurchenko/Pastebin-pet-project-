-- Разовая миграция существующей БД для шага 3.1.
-- Выполнить один раз вручную перед запуском новой версии приложения.

BEGIN;

ALTER TABLE pastebin.pastes ADD COLUMN IF NOT EXISTS author_id BIGINT;
ALTER TABLE pastebin.pastes ADD COLUMN IF NOT EXISTS author_username VARCHAR(50);

UPDATE pastebin.pastes p
SET author_id = p.user_id,
    author_username = u.username
FROM pastebin.users u
WHERE u.id = p.user_id
  AND (p.author_id IS NULL OR p.author_username IS NULL);

ALTER TABLE pastebin.pastes ALTER COLUMN author_id SET NOT NULL;
ALTER TABLE pastebin.pastes ALTER COLUMN author_username SET NOT NULL;

ALTER TABLE pastebin.pastes DROP CONSTRAINT IF EXISTS pastes_user_id_fkey;
DROP INDEX IF EXISTS pastebin.idx_pastes_user_id;
ALTER TABLE pastebin.pastes DROP COLUMN IF EXISTS user_id;

ALTER TABLE pastebin.users DROP COLUMN IF EXISTS rating;

CREATE TABLE IF NOT EXISTS pastebin.author_ratings(
    user_id BIGINT PRIMARY KEY,
    rating DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_pastes_author_id ON pastebin.pastes(author_id);

COMMIT;
