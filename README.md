# Pastebin (pet project)

Учебный Pastebin на Java 23 и Spring Boot: публичные, непубличные (со ссылкой-подтверждением) и приватные пасты, регистрация и вход, восстановление пароля по одноразовой ссылке, хранение текста на локальном диске, просмотры через Redis и PostgreSQL.

## Требования

- JDK 23;
- PostgreSQL;
- Redis (для разработки есть `src/docker-compose.dev.yml`);
- SMTP-ящик для писем 2FA и восстановления пароля.

Схема БД создаётся автоматически из `src/main/resources/sql/script.sql` при старте приложения. Скрипт идемпотентен и не удаляет существующие таблицы.

## Настройка перед запуском

Секреты в репозиторий не добавляются. Конфигурация читает переменные окружения:

| Переменная | Назначение | Значение по умолчанию |
|---|---|---|
| `DB_URL` | JDBC URL PostgreSQL | `jdbc:postgresql://localhost:5432/postgres` |
| `DB_USERNAME` | Пользователь БД | `postgres` |
| `DB_PASSWORD` | Пароль БД | пусто |
| `REDIS_HOST`, `REDIS_PORT` | Подключение к Redis | `localhost`, `6379` |
| `PASTE_STORAGE_PATH` | Каталог для `.txt`-файлов паст | `E:/Pastebin_storage/` |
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

## Важно после прежних коммитов

Раньше пароли PostgreSQL и почты попадали в отслеживаемый Git файл. Замена их на переменные окружения **не удаляет старые значения из истории Git**. Пароль БД и пароль приложения Gmail нужно сменить/отозвать, а при необходимости очистить историю (`git filter-repo` или BFG) и обновить удалённый репозиторий.

## Проверка

```powershell
.\gradlew.bat test
```

Unit-тесты сервисов и мапперов не требуют запущенных PostgreSQL и Redis. `ApplicationTests` загружает полный Spring-контекст и использует сервисы, указанные в переменных окружения. `WebFlowIntegrationTest` проходит HTTP-сценарии через MockMvc с локальными PostgreSQL и Redis (почта замокана), создаёт временные записи с уникальными именами и удаляет их после каждого теста. Для полного прогона задайте переменные окружения из раздела выше.
