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

## Инфраструктура

```powershell
docker compose -f src/docker-compose.dev.yml up -d
```

Сервисы инфраструктуры:

- Redis — `localhost:6379`;
- RabbitMQ — `localhost:5672`, консоль `http://localhost:15672` (по умолчанию `guest` / `guest`);
- MinIO API — `http://localhost:9002`, консоль `http://localhost:9003` (по умолчанию `minioadmin` / `minioadmin`).

Порт `9000` занят `auth-service`, поэтому MinIO вынесен на порты `9002`/`9003`. Официальные образы `minio/minio` больше не публикуются в Docker Hub, поэтому в dev-compose закреплён `bitnamilegacy/minio:2025.7.23-debian-12-r5`; для production используйте собственный реестр или S3-хранилище. Бакет `pastebin` создаётся автоматически.

## Базы данных

Сервисы используют отдельные базы и роли. На чистом PostgreSQL один раз создайте их от суперпользователя:

```sql
CREATE ROLE auth_service LOGIN PASSWORD 'change-me';
CREATE DATABASE pastebin_auth OWNER auth_service;

CREATE ROLE paste_service LOGIN PASSWORD 'change-me';
CREATE DATABASE pastebin_paste OWNER paste_service;
```

Схемы создаются автоматически при старте сервисов из `auth-schema.sql` и `paste-schema.sql`. Для локальной разработки пароли ролей можно сделать равными паролю PostgreSQL и передавать его через `DB_PASSWORD`; для production задайте отдельные `AUTH_DB_PASSWORD` и `PASTE_DB_PASSWORD`.

## Запуск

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
| `AUTH_DB_URL`, `AUTH_DB_USERNAME`, `AUTH_DB_PASSWORD` | БД auth-service | `pastebin_auth`, `auth_service` |
| `PASTE_DB_URL`, `PASTE_DB_USERNAME`, `PASTE_DB_PASSWORD` | БД paste-service | `pastebin_paste`, `paste_service` |
| `AUTH_ISSUER_URI` | Issuer OAuth2/OIDC | `http://localhost:9000` |
| `AUTH_CLIENT_ID`, `AUTH_CLIENT_SECRET` | OAuth2-клиент BFF | `pastebin-web`, `pastebin-web-secret` |
| `AUTH_SERVICE_URL` | Адрес auth-service для REST-вызовов BFF | `http://localhost:9000` |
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

Для тестов нужны запущенные PostgreSQL (база `pastebin_paste` и роль `paste_service`) и Redis; интеграционный тест MinIO поднимает контейнер через Testcontainers, поэтому нужен Docker. BFF-тесты используют MockMvc и замоканные REST-клиенты, тесты `paste-service` проверяют API, 2FA и MinIO.

## Ограничения локальной конфигурации

- `auth-service` хранит OAuth2-клиентов, авторизации и согласия в памяти, а RSA-ключи генерирует при старте; после перезапуска выданные токены становятся недействительными. Для production нужно JDBC/Redis-хранилище и постоянный keystore.
- `PASTE_SERVICE_TOKEN` и пароли по умолчанию предназначены только для локальной разработки.
- Dockerfiles приложений и единый compose для всех сервисов пока не добавлены.
