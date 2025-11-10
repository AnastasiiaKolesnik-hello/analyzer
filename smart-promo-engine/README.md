# Smart Promo Engine

Сервис генерирует «умные» уведомления о скидках на основе событий покупок пользователей. Решение работает синхронно в момент получения `POST /actions`.

## API

### `POST /actions`

```json
{
  "userId": "7a2e3b5e-0000-0000-0000-000000000001",
  "actionType": "PURCHASE",
  "timestamp": "2025-11-07T12:30:00Z",
  "payload": {
    "items": [
      {"productId": "TOMATO", "qty": 2, "price": 1.99},
      {"productId": "MOZZARELLA", "qty": 1, "price": 3.49}
    ]
  }
}
```

Ответ: `202 Accepted` с `{ "status": "ok" }`.

### `GET /notifications?userId=<uuid>&onlyVisible=true`

```json
[
  {
    "id": "f13e0507-…",
    "userId": "7a2e3b5e-…",
    "reason": "BUNDLE_MISS_B",
    "message": "К МOZZARELLA часто берут TOMATO — сегодня −10 %",
    "visibleAt": "2025-11-07T12:31:00Z",
    "meta": {"productA":"MOZZARELLA","productB":"TOMATO","discount":10}
  }
]
```

Для `onlyVisible=false` возвращаются все уведомления пользователя.

## Конфигурация

`src/main/resources/application.yml` содержит настройки подключения к PostgreSQL и параметры правил:

```yaml
app:
  rules:
    lift-threshold: 1.5
    ewma-alpha: 0.3
    z-threshold-drop: -1.5
    habit:
      min-purchases: 3
      window-start-hour: 18
      window-end-hour: 22
```

## Тесты

- `RuleEvaluatorTest` — unit-логика правил.
- `ApiFlowIT` — end-to-end сценарий с Testcontainers.

Запуск:

```bash
./gradlew test
```

## Docker Compose

Для локального PostgreSQL:

```bash
docker compose up -d
```

Будет поднят контейнер `smartpromo-postgres` (порт `55432 -> 5432`, база `smartpromo`, креды `postgres/postgres`). После запуска БД можно стартовать приложение командой:

```bash
./gradlew bootRun
```

Flyway автоматически применит миграции и создаст таблицы.