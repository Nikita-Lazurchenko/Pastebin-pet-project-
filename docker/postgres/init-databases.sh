#!/bin/sh
set -eu

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
    -v auth_service_password="$AUTH_DB_PASSWORD" \
    -v paste_service_password="$PASTE_DB_PASSWORD" <<'SQL'
CREATE ROLE auth_service LOGIN PASSWORD :'auth_service_password';
CREATE DATABASE pastebin_auth OWNER auth_service;

CREATE ROLE paste_service LOGIN PASSWORD :'paste_service_password';
CREATE DATABASE pastebin_paste OWNER paste_service;
SQL
