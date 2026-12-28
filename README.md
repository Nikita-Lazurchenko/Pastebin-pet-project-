# Pastebin (pet project)

Учебный Pastebin на Java 23 и Spring Boot: публичные, непубличные (со ссылкой-подтверждением) и приватные пасты, регистрация и вход, восстановление пароля по одноразовой ссылке, хранение текста в MinIO/S3, просмотры через Redis и PostgreSQL.

## Требования

- JDK 23;
- PostgreSQL;
- Redis, RabbitMQ и MinIO (для разработки есть `src/docker-compose.dev.yml`, MinIO API — `http://localhost:9002`, консоль — `http://localhost:9003`);
- SMTP-ящик для писем 2FA и восстановления пароля.

Схема БД создаётся автоматически из `src/main/resources/sql/script.sql` при старте приложения. Скрипт идемпотентен и не удаляет существующие таблицы.

## Хранилище паст

По умолчанию текст паст хранится в MinIO (S3-совместимое хранилище). Для локальной разработки поднимите инфраструктуру:

```powershell
docker compose -f src/docker-compose.dev.yml up -d
```

Бакет `pastebin` создаётся автоматически. Локальные учётные данные по умолчанию — `minioadmin` / `minioadmin`; для production задайте собственные значения. Порт `9000` занят `auth-service`, поэтому MinIO API доступен на `9002`, а консоль — на `9003`.

Чтобы временно вернуться к хранению на локальном диске:

```powershell
$env:STORAGE_TYPE = "local"
$env:STORAGE_LOCAL_PATH = "E:\Pastebin_storage\"
```

Существующие файлы из локального хранилища автоматически в MinIO не переносятся.

## Настройка перед запуском

Секреты в репозиторий не добавляются. Конфигурация читает переменные окружения:

| Переменная | Назначение | Значение по умолчанию |
|---|---|---|
| `DB_URL` | JDBC URL PostgreSQL | `jdbc:postgresql://localhost:5432/postgres` |
| `DB_USERNAME` | Пользователь БД | `postgres` |
| `DB_PASSWORD` | Пароль БД | пусто |
| `REDIS_HOST`, `REDIS_PORT` | Подключение к Redis | `localhost`, `6379` |
| `STORAGE_TYPE` | Хранилище паст: `minio` или `local` | `minio` |
| `STORAGE_LOCAL_PATH` | Каталог для `.txt`-файлов в режиме `local` | `./storage` |
| `MINIO_ENDPOINT` | S3 API MinIO | `http://localhost:9002` |
| `MINIO_ROOT_USER`, `MINIO_ACCESS_KEY` | Логин MinIO; второй вариант — алиас для приложения | `minioadmin` |
| `MINIO_ROOT_PASSWORD`, `MINIO_SECRET_KEY` | Пароль MinIO; второй вариант — алиас для приложения | `minioadmin` |
| `MINIO_BUCKET` | Бакет для текстов паст | `pastebin` |
| `APP_BASE_URL` | Внешний адрес приложения для ссылок в письмах | `http://localhost:8080` |
| `MAIL_HOST`, `MAIL_PORT` | SMTP-сервер | `smtp.gmail.com`, `465` |
| `MAIL_USERNAME` | Логин SMTP | пусто |
| `MAIL_PASSWORD` | Пароль приложения SMTP | пусто |

Пример для PowerShell:

```powershell
$env:DB_PASSWORD = "<пароль PostgreSQL>"
$env:MAIL_USERNAME = "you@example.com"
$env:MAIL_PASSWORD = "<пароль приложения SMTP>"
.\gradlew.bat bootRun
```

В IntelliJ IDEA эти же переменные можно задать в **Run → Edit Configurations → Environment variables**. Локальные файлы `.env` и `application-local.*` добавлены в `.gitignore`.
