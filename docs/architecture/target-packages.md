# Целевые пакеты модульного монолита

> Исторический документ этапа модульного монолита. После выноса `auth-service`, `notification-service` и `paste-service` актуальная архитектура и запуск описаны в корневом `README.md`.

Статус: структура пакетов внедрена, для отправки писем и хранения текста паст выделены интерфейсы `EmailSender` и `PasteContentStore`. Логика приложения, база данных и шаблоны на этом шаге не менялись.

## Цель

До физического разделения на сервисы монолит разбит по бизнес-модулям. Каждый модуль соответствует будущему сервису или его части, а зависимости между модулями должны быть явными.

```text
pet.project
├── PastebinApplication.java
├── configuration
│   └── SecurityConfig.java
├── web
│   └── controller
│       ├── HomeController.java
│       ├── LoginController.java
│       └── RegistrationController.java
├── auth
│   ├── domain
│   │   ├── User.java
│   │   └── Role.java
│   ├── repository
│   │   └── UserRepository.java
│   ├── service
│   │   └── UserService.java
│   ├── dto
│   │   ├── UserCreateDto.java
│   │   └── ChangeUserPasswordDto.java
│   ├── mapper
│   │   └── UserCreateMapper.java
│   ├── ott
│   │   └── OttSuccessHandler.java
│   └── exception
│       ├── UserNotFoundException.java
│       ├── UserRefreshRatingFailedException.java
│       └── UserUpdatePasswordException.java
├── paste
│   ├── domain
│   │   ├── Paste.java
│   │   ├── Access.java
│   │   ├── Category.java
│   │   ├── Expiration.java
│   │   └── TwoFactorAuthentication.java
│   ├── repository
│   │   └── PasteRepository.java
│   ├── service
│   │   ├── PasteService.java
│   │   └── PasteTwoFactorAuthenticationService.java
│   ├── dto
│   │   ├── PasteCreateDto.java
│   │   ├── PasteViewDto.java
│   │   └── CachedPasteDto.java
│   ├── mapper
│   │   ├── PasteCreateMapper.java
│   │   └── PasteViewMapper.java
│   ├── exception
│   │   └── PasteNotFoundException.java
│   └── storage
│       ├── GeneratorHash.java
│       ├── LocalDriveService.java
│       └── PasteContentStore.java
├── analytics
│   ├── config
│   │   └── CacheConfig.java
│   └── service
│       └── CachedPasteService.java
├── notification
│   ├── EmailSender.java
│   └── EmailService.java
└── shared
    ├── domain
    │   └── DisplayEnum.java
    ├── persistence
    │   └── BaseEntity.java
    └── mapper
        └── Mapper.java
```

## Назначение модулей

| Модуль | Ответственность | Будущий сервис |
|---|---|---|
| `web` | Thymeleaf-страницы, формы, редиректы, отображение ошибок | `web-bff` |
| `auth` | Пользователи, роли, регистрация, пароли, OTT-восстановление | `auth-service` |
| `paste` | Пасты, доступ, 2FA, срок действия, файлы, кэш горячих паст | `paste-service` |
| `analytics` | Просмотры, рейтинг, популярные пасты | `analytics-service` (опционально) |
| `notification` | Отправка email | `notification-service` |
| `shared` | Технические примитивы без бизнес-логики | общие библиотеки контрактов |
| `configuration` | Общая конфигурация безопасности текущего монолита | разделяется между BFF и сервисами |

## Правила зависимостей

1. `web` — входной адаптер: вызывает сервисы других модулей, но другие модули не зависят от контроллеров.
2. `auth` и `paste` — доменные модули. В идеале они не должны знать друг о друге. На текущем переходном этапе `paste` всё ещё использует `auth.domain.User`.
3. `analytics` временно использует репозиторий и DTO паст. После выделения сервиса аналитика будет получать данные только из событий.
4. `notification` не должен зависеть от `auth`, `paste` или `web`. Модули `auth` и `paste` уже зависят от интерфейса `EmailSender`, а не от конкретного `EmailService`. На следующем этапе синхронные вызовы `EmailSender` будут заменены публикацией событий.
5. `shared` не содержит сущностей БД, репозиториев или бизнес-логики.
6. `configuration.SecurityConfig` пока является связующим звеном между веб-безопасностью, OTT и приложением. При выделении BFF и `auth-service` конфигурация разделяется.

## Переходные зависимости

На этапе планирования сознательно сохранены существующие связи, чтобы не менять поведение:

- `Paste` связан с `User` через JPA;
- `PasteRepository.findTopPopularPastes` читает таблицу пользователей и рейтинг;
- `PasteService` управляет просмотрами и аналитикой;
- `OttSuccessHandler` и `PasteTwoFactorAuthenticationService` синхронно вызывают `EmailSender`; реализацией интерфейса является `EmailService`;
- `PasteService` работает с интерфейсом `PasteContentStore`, а его текущей реализацией является `LocalDriveService`.

Каждая из этих связей устраняется на соответствующем шаге миграции.

## Проверка структуры

- В `src/main/java` и `src/test/java` не осталось импортов старых пакетов `database`, `dto`, `exception`, `mapper`, `service`, `storage_pastes`, `ott`, `controller`.
- Тесты расположены в пакетах, зеркальных основным классам.
- Имена таблиц, SQL, свойства `@Entity`, шаблоны и URL не изменялись.
- Сборка и тесты должны подтвердить отсутствие регрессий.
