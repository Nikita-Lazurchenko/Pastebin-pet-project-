# Pastebin (pet project)

Учебный Pastebin на Java 23 и Spring Boot 4: публичные, непубличные (со ссылкой-подтверждением) и приватные пасты, регистрация и вход через OAuth2/OIDC, восстановление пароля, хранение текста в MinIO/S3, просмотры и рейтинг.

## Сервисы

| Сервис | Порт | Ответственность |
|---|---|---|
| `web-bff` (корневой модуль) | `8080` | Thymeleaf-интерфейс, OAuth2/OIDC-вход, Redis-сессии, вызовы auth-service и paste-service |
| `auth-service` | `9000` | OAuth2/OIDC Authorization Server, пользователи, регистрация, сброс пароля; БД `pastebin_auth` |
| `paste-service` | `9100` | REST API паст, доступ private/unlisted, 2FA, тексты в MinIO, просмотры, кэш и рейтинг; БД `pastebin_paste` |
| `notification-service` | — | RabbitMQ-consumer, отправка email через SMTP |

Схема взаимодействия:

```text
Браузер → web-bff → auth-service (OAuth2/OIDC)
                 → paste-service (REST + X-Internal-Token) → MinIO
                                                           → PostgreSQL (pastebin_paste)
                                                           → Redis (просмотры, 2FA, кэш)
                                                           → RabbitMQ → notification-service → SMTP
```

## Требования

- JDK 23;
- PostgreSQL;
- Redis, RabbitMQ и MinIO (для разработки есть `src/docker-compose.dev.yml`);
- SMTP-ящик для писем 2FA и восстановления пароля.

## Быстрый запуск в Docker

Полный стек одной командой из корня проекта:

```powershell
docker compose up --build -d
```

Первая сборка компилирует все модули в multi-stage `Dockerfile` и скачивает зависимости, поэтому требует доступа к Maven Central и занимает несколько минут. После запуска:

- приложение — `http://localhost:8080`;
- auth-service — `http://localhost:9000`;
- Mailpit (все письма 2FA и сброса пароля) — `http://localhost:8025`.

Healthcheck-и приложений и инфраструктуры встроены в compose. Actuator health доступен на BFF (`http://localhost:8080/actuator/health`) и auth-service (`http://localhost:9000/actuator/health`); у paste-service и notification-service health и Prometheus-метрики доступны только внутри Docker-сети. У BFF и auth-service эндпоинты `/actuator/metrics` и `/actuator/prometheus` требуют аутентификации.

`paste-service`, PostgreSQL, Redis, RabbitMQ и MinIO доступны только внутри Docker-сети. Full-compose поднимает собственный PostgreSQL с чистыми базами `pastebin_auth` и `pastebin_paste` — при первом запуске зарегистрируйте пользователя в интерфейсе заново. Данные PostgreSQL, Redis, RabbitMQ, MinIO и RSA-keystore auth-service сохраняются в volume (`postgres_data`, `redis_data`, `rabbitmq_data`, `minio_data`, `auth_keys`). Остановить стек: `docker compose down`; удалить данные: `docker compose down -v`.

Перед локальным запуском приложений через Gradle остановите full-compose (`docker compose down`), чтобы не конфликтовать за порты `8080` и `9000`.

## Инфраструктура для локального запуска

```powershell
docker compose -f src/docker-compose.dev.yml up -d
```

Сервисы инфраструктуры:

- Redis — `localhost:6379`;
- RabbitMQ — `localhost:5672`, консоль `http://localhost:15672` (по умолчанию `guest` / `guest`);
- MinIO API — `http://localhost:9002`, консоль `http://localhost:9003` (по умолчанию `minioadmin` / `minioadmin`).

Порт `9000` занят `auth-service`, поэтому MinIO вынесен на порты `9002`/`9003`. Официальные образы `minio/minio` больше не публикуются в Docker Hub, поэтому в dev-compose закреплён `bitnamilegacy/minio:2025.7.23-debian-12-r5`; для production используйте собственный реестр или S3-хранилище. Бакет `pastebin` создаётся автоматически.

## Базы данных

Сервисы используют отдельные базы и роли. Full-compose создаёт их автоматически через `docker/postgres/init-databases.sh`. Для локального PostgreSQL (запуск приложений через Gradle) один раз создайте их от суперпользователя:

```sql
CREATE ROLE auth_service LOGIN PASSWORD 'change-me';
CREATE DATABASE pastebin_auth OWNER auth_service;

CREATE ROLE paste_service LOGIN PASSWORD 'change-me';
CREATE DATABASE pastebin_paste OWNER paste_service;
```

Схемы применяются Flyway из `db/migration` (`V1__create_auth_schema.sql` и `V1__create_paste_schema.sql`). Для уже существующих БД включён `baseline-on-migrate` с `baseline-version: 0`, поэтому идемпотентная V1-миграция безопасно применяется поверх текущих таблиц. OAuth2-клиенты, авторизации и согласия auth-service тоже хранятся в PostgreSQL. Для локальной разработки пароли ролей можно сделать равными паролю PostgreSQL и передавать его через `DB_PASSWORD`; для production задайте отдельные `AUTH_DB_PASSWORD` и `PASTE_DB_PASSWORD`.

## Локальный запуск приложений

В разных терминалах из корня проекта:

```powershell
# auth-service
$env:DB_PASSWORD = "<пароль PostgreSQL>"
.\gradlew.bat :auth-service:bootRun
```

```powershell
# paste-service
$env:DB_PASSWORD = "<пароль PostgreSQL>"
.\gradlew.bat :paste-service:bootRun
```

```powershell
# web-bff
$env:AUTH_CLIENT_SECRET = "pastebin-web-secret"
.\gradlew.bat bootRun
```

`notification-service` запускается отдельно и требует настроек SMTP:

```powershell
$env:MAIL_USERNAME = "you@example.com"
$env:MAIL_PASSWORD = "<пароль приложения SMTP>"
.\gradlew.bat :notification-service:bootRun
```

После запуска откройте `http://localhost:8080`. По умолчанию адрес paste-service — `http://localhost:9100`, auth-service — `http://localhost:9000`; внутренние вызовы BFF → paste-service защищены заголовком `X-Internal-Token`.

## Переменные окружения

Секреты в репозиторий не добавляются; локальные `.env` и `application-local.*` игнорируются Git. Полный пример — в `.env.example`.

| Переменная | Назначение | Значение по умолчанию |
|---|---|---|
| `DB_PASSWORD` | Локальный fallback для паролей БД auth/paste | пусто |
| `POSTGRES_PASSWORD` | Пароль superuser PostgreSQL в full-compose | `postgres` |
| `AUTH_DB_URL`, `AUTH_DB_USERNAME`, `AUTH_DB_PASSWORD` | БД auth-service | `pastebin_auth`, `auth_service` |
| `PASTE_DB_URL`, `PASTE_DB_USERNAME`, `PASTE_DB_PASSWORD` | БД paste-service | `pastebin_paste`, `paste_service` |
| `AUTH_SERVER_PORT`, `PASTE_SERVER_PORT`, `NOTIFICATION_SERVER_PORT` | HTTP-порты сервисов (BFF слушает `8080`) | `9000`, `9100`, `9200` |
| `AUTH_ISSUER_URI` | Issuer OAuth2/OIDC | `http://localhost:9000` |
| `AUTH_CLIENT_ID`, `AUTH_CLIENT_SECRET` | OAuth2-клиент BFF | `pastebin-web`, `pastebin-web-secret` |
| `AUTH_SERVICE_URL` | Внутренний адрес auth-service для backchannel-вызовов BFF (в Docker — `http://auth-service:9000`) | `http://localhost:9000` |
| `AUTH_JWK_KEYSTORE_PATH`, `AUTH_JWK_KEYSTORE_PASSWORD` | Постоянный PKCS12-keystore RSA-ключа auth-service | `./data/auth-jwk.p12`, `pastebin-auth-dev-keystore` (в full-compose путь `/data/auth-jwk.p12`) |
| `PASTE_SERVICE_URL` | Адрес paste-service для BFF | `http://localhost:9100` |
| `PASTE_SERVICE_TOKEN` | Общий внутренний токен BFF ↔ paste-service; обязательно смените в production | `pastebin-internal-token` |
| `PASTE_PUBLIC_URL` | Внешний адрес BFF для ссылок 2FA в письмах | `http://localhost:8080` |
| `REDIS_HOST`, `REDIS_PORT` | Redis для сессий, просмотров, 2FA и идемпотентности | `localhost`, `6379` |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | RabbitMQ | `localhost`, `5672`, `guest`, `guest` |
| `STORAGE_TYPE` | Хранилище текстов паст: `minio` или `local` | `minio` |
| `STORAGE_LOCAL_PATH` | Каталог для `.txt` в режиме `local` | `./storage` |
| `MINIO_ENDPOINT` | S3 API MinIO | `http://localhost:9002` |
| `MINIO_ROOT_USER`, `MINIO_ACCESS_KEY` | Логин MinIO; второй вариант — алиас для приложения | `minioadmin` |
| `MINIO_ROOT_PASSWORD`, `MINIO_SECRET_KEY` | Пароль MinIO; второй вариант — алиас для приложения | `minioadmin` |
| `MINIO_BUCKET` | Бакет для текстов паст | `pastebin` |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP для notification-service | `smtp.gmail.com`, `465`, пусто |
| `MAIL_SMTP_AUTH`, `MAIL_SMTP_SSL_ENABLE`, `MAIL_SMTP_STARTTLS_ENABLE` | Режим SMTP; в full-compose используются `false`/`false`/`false` для Mailpit | `true`, `true`, `false` |
| `LOG_LEVEL_ROOT` | Уровень логирования | `INFO` |

В IntelliJ IDEA переменные задаются в **Run → Edit Configurations → Environment variables**.

## Хранилище паст

По умолчанию текст паст хранится в MinIO. Для временного возврата к локальному диску:

```powershell
$env:STORAGE_TYPE = "local"
$env:STORAGE_LOCAL_PATH = "E:\Pastebin_storage\"
```

Существующие локальные файлы автоматически в MinIO не переносятся.

## Тесты

```powershell
$env:DB_PASSWORD = "<пароль PostgreSQL>"
.\gradlew.bat test
```

Для тестов нужны запущенные PostgreSQL (базы `pastebin_auth` и `pastebin_paste` с ролями `auth_service` и `paste_service`) и Redis; интеграционные тесты auth-service используют локальную БД, а тест MinIO поднимает контейнер через Testcontainers, поэтому нужен Docker. BFF-тесты используют MockMvc и замоканные REST-клиенты, тесты `paste-service` проверяют API, 2FA и MinIO.

## Ограничения локальной конфигурации

- `PASTE_SERVICE_TOKEN` и пароли по умолчанию предназначены только для локальной разработки; в production задайте собственные значения.
- BFF → paste-service использует общий внутренний токен и доверяет переданному `viewerId`; для публичного production-контура стоит добавить OAuth2 Resource Server/mTLS.
- MinIO в dev/full compose закреплён на legacy-образе Bitnami; для production используйте собственный реестр или S3.
- Flyway настроен с baseline для существующих БД; при добавлении новых миграций используйте следующие версии `V2__...`, `V3__...`. Actuator health/metrics/Prometheus добавлены, но выделенный production-мониторинг (дашборды, алерты, трассировка) пока не настроен.
- При сбросе пароля удаляются OAuth2-авторизации пользователя (refresh и последующие запросы к auth-service сразу недействительны); уже выданный access JWT у внешнего resource server, проверяющего только подпись, может действовать до истечения TTL (15 минут).
