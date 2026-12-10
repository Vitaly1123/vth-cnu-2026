# UML Activity Diagram: `POST /api/v1/matches/submit`

## Призначення та архітектурний контекст

Ця діаграма описує наскрізний процес фіксації результатів матчу (`POST /api/v1/matches/submit`) у розподіленій системі **Valorant Tactical Hub**, включаючи:
- перевірку HATEOAS-посилання `_links.submit_match` на стороні `Frontend SPA (Client)`;
- валідацію Bearer JWT-токена (`401 Unauthorized` / `403 Forbidden`);
- перевірку статусу ростеру в `roster-service` (`LOCKED` / `ARCHIVED` → `409 Conflict` / `DRAFT` або `404` → `400 Bad Request`);
- синхронний розрахунок рейтингу (`DeltaRR`, `tierStatus`) у stateless-сервісі `rank-calculator-service`;
- оркестрацію патерну **Saga (Compensating Transaction)**: спочатку архівація ростеру (`POST /api/v1/rosters/{id}/archive`), далі транзакційний запис у `analytics_db`, а в разі збою БД — компенсаційний відкат (`POST /api/v1/rosters/{id}/unarchive`) і відповідь `500 Internal Server Error`;
- фінальне оновлення стану ростеру через Re-GET (`GET /api/v1/rosters/{id}`).

## Діаграма діяльності (PNG)

![UML Activity Diagram for POST /api/v1/matches/submit](./01-matches-submit.png)

## Вихідний код діаграми (PlantUML)

```plantuml
@startuml
title Valorant Tactical Hub — Activity Diagram: POST /api/v1/matches/submit

skinparam ActivityBackgroundColor #1E293B
skinparam ActivityBorderColor #FF4655
skinparam ActivityFontColor #F8FAFC
skinparam ActivityDiamondBackgroundColor #0F1923
skinparam ActivityDiamondBorderColor #38BDF8
skinparam ActivityDiamondFontColor #F8FAFC
skinparam ArrowColor #94A3B8
skinparam SwimlaneBorderColor #475569
skinparam SwimlaneTitleFontColor #FF4655
skinparam NoteBackgroundColor #0F172A
skinparam NoteBorderColor #64748B
skinparam NoteFontColor #E2E8F0

|Frontend SPA (Client)|
start
:Користувач заповнює форму матчу\nі натискає "Submit Game Result";
:Перевіряє _links.submit_match (HATEOAS)\nта числові поля форми;
:Надсилає **POST /api/v1/matches/submit**\n(Authorization: Bearer <JWT>) через apiFetch();

|match-analytics-service|
if ([Authorization header присутній\nта починається з "Bearer "?]) then ([ні — 401])
  :Повертає **401 Unauthorized**\n(Missing or invalid Bearer token);
  |Frontend SPA (Client)|
  :Відображає картку помилки;
  stop
else ([так])
  |match-analytics-service|
endif

|match-analytics-service|
:Валідація доменних Value Objects\n(RosterId, PlayerId, MatchScore, PlayerPerformance);
if ([Доменні дані валідні?]) then ([ні — 400])
  :Кидає MatchDomainException\n-> **400 Bad Request (ErrorDto)**;
  |Frontend SPA (Client)|
  :Відображає картку помилки;
  stop
else ([так])
  |match-analytics-service|
endif

|match-analytics-service|
:Викликає **GET /api/v1/rosters/{id}**\n(RosterServiceClient, @Retryable 3 спроби);

|roster-service|
:JwtAuthenticationFilter перевіряє\nвалідність JWT-токена;
if ([JWT-токен валідний і доступ дозволено?]) then ([ні — 401/403])
  :Відхиляє запит\n(**401 Unauthorized / 403 Forbidden**);
  |match-analytics-service|
  :Обробляє HttpClientResponseException\n-> **400 Bad Request (ROSTER_VERIFICATION_FAILED)**;
  |Frontend SPA (Client)|
  :Відображає картку помилки;
  stop
else ([так])
  |roster-service|
endif

|roster-service|
:RosterController.getRoster() читає ростер з roster_db;
:Повертає **200 OK (RosterResponseDto)**\nабо **404 Not Found**;

|match-analytics-service|
if ([Статус ростеру / наявність?]) then ([ARCHIVED])
  :Кидає MatchDomainException("MATCH_ALREADY_SUBMITTED")\n-> **409 Conflict (ErrorDto)**;
  |Frontend SPA (Client)|
  :Показує картку "Match Already Submitted";
  stop
elseif ([DRAFT або 404 Not Found])
  |match-analytics-service|
  :Кидає MatchDomainException("ROSTER_NOT_LOCKED" / "ROSTER_NOT_FOUND")\n-> **400 Bad Request (ErrorDto)**;
  |Frontend SPA (Client)|
  :Відображає картку помилки;
  stop
else ([LOCKED — продовження])
  |match-analytics-service|
endif

|match-analytics-service|
:Викликає **POST /internal/v1/calculate-rating**\n(RankCalculatorClient, @Retryable 3 спроби);

|rank-calculator-service|
:Валідація @Valid та deaths <= 24;
:Розраховує deltaRR і tierStatus\n(RatingPolicy::defaultCompetitivePolicy, stateless);
:Повертає **200 OK (RankCalculationResponse)**;

|match-analytics-service|
:Створює агрегат **Match.record(...)**;
:Викликає **POST /api/v1/rosters/{id}/archive**\n(архівація ДО запису в БД для захисту від дублікатів);

|roster-service|
:Roster.archive() переводить статус у ARCHIVED\nі зберігає в roster_db;
:Повертає **204 No Content**\n(або **409 Conflict**, якщо вже ARCHIVED);

|match-analytics-service|
if ([Результат архівації?]) then ([409 Conflict — race condition])
  :Повертає **409 Conflict (MATCH_ALREADY_SUBMITTED)**;
  |Frontend SPA (Client)|
  :Показує картку "Match Already Submitted";
  stop
elseif ([Інша помилка архівації])
  |match-analytics-service|
  :Повертає **400 Bad Request (ROSTER_ARCHIVE_FAILED)**;
  |Frontend SPA (Client)|
  :Відображає картку помилки;
  stop
else ([204 No Content])
  |match-analytics-service|
endif

|match-analytics-service|
:Викликає **matchRepository.save(match)**;

|analytics_db|
:Транзакція JDBI:\nINSERT INTO matches\nINSERT INTO match_players;

|match-analytics-service|
if ([Збереження в analytics_db успішне?]) then ([ні — збій БД])
  :Компенсаційний відкат (Saga):\nвикликає **POST /api/v1/rosters/{id}/unarchive**;
  |roster-service|
  :Roster.unarchive() повертає ростер\nзі статусу ARCHIVED у DRAFT (**204 No Content**);
  |match-analytics-service|
  :Кидає MatchDomainException("MATCH_PERSISTENCE_FAILED")\n-> **500 Internal Server Error (ErrorDto)**;
  |Frontend SPA (Client)|
  :Відображає червону картку помилки\n"Match Submission Failed";
  stop
else ([так])
  |match-analytics-service|
  :Повертає **200 OK (MatchSubmissionResponse:**\nmatchId, deltaRR, tierStatus);
endif

|Frontend SPA (Client)|
:Перевіряє isValidMatchResult(data)\nта рендерить зелену картку (+deltaRR, tierStatus);
:Виконує Re-GET **GET /api/v1/rosters/{id}** (loadRoster);

|roster-service|
:Повертає **200 OK** (status: ARCHIVED, _links.unarchive);

|Frontend SPA (Client)|
:Оновлює UI (ARCHIVED PHASE, кнопка UNARCHIVE ROSTER);
stop

@enduml
```
