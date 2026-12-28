-- Схема auth-service. Скрипт идемпотентен (IF NOT EXISTS) и применяется при каждом старте
-- Flyway-миграцией V1__create_auth_schema.sql до создания JDBC-бинов OAuth2-сервера и до JPA validate.
--
-- OAuth2-таблицы размещены в схеме auth рядом с auth.users.
-- JDBC-реализации Spring Authorization Server 7.1.2 обращаются к таблицам без указания схемы
-- (SQL вида "SELECT ... FROM oauth2_authorization WHERE ..."), поэтому search_path=auth
-- задаётся для каждого соединения HikariCP через spring.datasource.hikari.schema=auth
-- (Connection.setSchema -> SET search_path). Hibernate/JPA при этом продолжает работать:
-- сущность User явно указывает schema="auth" (auth.users).
--
-- DDL ниже адаптирован из schema-скриптов внутри jar
-- spring-security-oauth2-authorization-server-7.1.2:
--   org/springframework/security/oauth2/server/authorization/oauth2-authorization-schema.sql
--   org/springframework/security/oauth2/server/authorization/oauth2-authorization-consent-schema.sql
--   org/springframework/security/oauth2/server/authorization/client/oauth2-registered-client-schema.sql
-- Адаптация для PostgreSQL (как рекомендовано в комментариях официальных скриптов):
--   * blob -> text;
--   * timestamp -> timestamptz (корректное хранение моментов времени);
--   * добавлены IF NOT EXISTS и явная схема auth.;
--   * добавлен индекс по oauth2_authorization.principal_name для отзыва токенов при сбросе пароля.
--
-- Существующая таблица auth.users и её данные (включая пользователя n1kita) не изменяются.

CREATE SCHEMA IF NOT EXISTS auth;

CREATE TABLE IF NOT EXISTS auth.users (
    id BIGSERIAL PRIMARY KEY,
    firstname VARCHAR(50) NOT NULL,
    lastname VARCHAR(50) NOT NULL,
    username VARCHAR(50) NOT NULL UNIQUE,
    email VARCHAR(255) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    role VARCHAR(50) NOT NULL
);

-- Registered clients OAuth2/OIDC (клиент pastebin-web синхронизируется при старте из auth.client.*).
CREATE TABLE IF NOT EXISTS auth.oauth2_registered_client (
    id varchar(100) NOT NULL,
    client_id varchar(100) NOT NULL,
    client_id_issued_at timestamptz DEFAULT CURRENT_TIMESTAMP NOT NULL,
    client_secret varchar(200) DEFAULT NULL,
    client_secret_expires_at timestamptz DEFAULT NULL,
    client_name varchar(200) NOT NULL,
    client_authentication_methods varchar(1000) NOT NULL,
    authorization_grant_types varchar(1000) NOT NULL,
    redirect_uris varchar(1000) DEFAULT NULL,
    post_logout_redirect_uris varchar(1000) DEFAULT NULL,
    scopes varchar(1000) NOT NULL,
    client_settings varchar(2000) NOT NULL,
    token_settings varchar(2000) NOT NULL,
    PRIMARY KEY (id)
);

-- OAuth2-авторизации: authorization code, access/id/refresh-токены, их метаданные и сроки.
CREATE TABLE IF NOT EXISTS auth.oauth2_authorization (
    id varchar(100) NOT NULL,
    registered_client_id varchar(100) NOT NULL,
    principal_name varchar(200) NOT NULL,
    authorization_grant_type varchar(100) NOT NULL,
    authorized_scopes varchar(1000) DEFAULT NULL,
    attributes text DEFAULT NULL,
    state varchar(500) DEFAULT NULL,
    authorization_code_value text DEFAULT NULL,
    authorization_code_issued_at timestamptz DEFAULT NULL,
    authorization_code_expires_at timestamptz DEFAULT NULL,
    authorization_code_metadata text DEFAULT NULL,
    access_token_value text DEFAULT NULL,
    access_token_issued_at timestamptz DEFAULT NULL,
    access_token_expires_at timestamptz DEFAULT NULL,
    access_token_metadata text DEFAULT NULL,
    access_token_type varchar(100) DEFAULT NULL,
    access_token_scopes varchar(1000) DEFAULT NULL,
    oidc_id_token_value text DEFAULT NULL,
    oidc_id_token_issued_at timestamptz DEFAULT NULL,
    oidc_id_token_expires_at timestamptz DEFAULT NULL,
    oidc_id_token_metadata text DEFAULT NULL,
    refresh_token_value text DEFAULT NULL,
    refresh_token_issued_at timestamptz DEFAULT NULL,
    refresh_token_expires_at timestamptz DEFAULT NULL,
    refresh_token_metadata text DEFAULT NULL,
    user_code_value text DEFAULT NULL,
    user_code_issued_at timestamptz DEFAULT NULL,
    user_code_expires_at timestamptz DEFAULT NULL,
    user_code_metadata text DEFAULT NULL,
    device_code_value text DEFAULT NULL,
    device_code_issued_at timestamptz DEFAULT NULL,
    device_code_expires_at timestamptz DEFAULT NULL,
    device_code_metadata text DEFAULT NULL,
    PRIMARY KEY (id)
);

-- Используется RevokingJdbcAuthorizationService.revokeAllForPrincipal() при сбросе пароля.
-- Имя индекса в PostgreSQL не квалифицируется схемой: индекс создаётся в схеме таблицы (auth);
-- при search_path=auth (HikariCP schema) IF NOT EXISTS находит его при повторных стартах.
CREATE INDEX IF NOT EXISTS oauth2_authorization_principal_name_idx
    ON auth.oauth2_authorization (principal_name);

-- Согласия пользователей (OAuth2AuthorizationConsentService). При requireAuthorizationConsent=false
-- не запрашиваются, но хранилище персистентное и готово к включению consent.
CREATE TABLE IF NOT EXISTS auth.oauth2_authorization_consent (
    registered_client_id varchar(100) NOT NULL,
    principal_name varchar(200) NOT NULL,
    authorities varchar(1000) NOT NULL,
    PRIMARY KEY (registered_client_id, principal_name)
);
