# ADR 004 — Злиття `rank-calculator-service` з `match-analytics-service`

**Статус:** Proposed  
**Дата:** 2026-12-09  
**Автор:** Студент курсу «Розробка та розгортання мікросервісів у Google Cloud»  
**Область:** межі мікросервісів (`match-analytics-service`, `rank-calculator-service`), Cloud Run (`min-instances=0`), продуктивність та DDD

---

## 1. Контекст (Context)

У поточній версії **Valorant Tactical Hub (`vth-cnu-2026`)** система складається з трьох мікросервісів:
1. **`roster-service`** (порт `8080`, БД `roster_db`) — управління драфтом складів, автентифікація (JWT) та генерація HAL `_links`.
2. **`match-analytics-service`** (порт `8081`, БД `analytics_db`) — оркестрація фіксації матчу (`POST /api/v1/matches/submit`), збереження результатів у `analytics_db` та надання історії матчів (`GET /api/v1/matches/history/{playerId}`).
3. **`rank-calculator-service`** (порт `8082`, **без БД**, stateless) — внутрішній сервіс із єдиним бізнес-ендпоінтом `POST /internal/v1/calculate-rating`, що реалізує формулу розрахунку зміни рейтингу (`DeltaRR` та `tierStatus`) у функціональному інтерфейсі `RatingPolicy::defaultCompetitivePolicy` (~40 рядків коду).

### Вузьке місце поточної архітектури
При кожному виклику `POST /api/v1/matches/submit` виконується ланцюжок синхронних міжсервісних HTTP-викликів:
`Frontend SPA -> match-analytics-service -> roster-service (GET) -> rank-calculator-service (POST) -> roster-service (POST /archive) -> analytics_db`.

В умовах розгортання в **Google Cloud Run** із `min-instances=0` (scale-to-zero для збереження $0 idle cost):
- `prewarmCloudServices()` на фронтенді прогріває лише `roster-service` та `match-analytics-service` (бо `rank-calculator-service` — внутрішній сервіс, URL якого фронтенд не знає).
- Як наслідок, при першому `POST /api/v1/matches/submit` після простою `rank-calculator-service` зазнає **каскадного холодного старту (Cold Start)** третього JVM-контейнера (+3–6 с додаткової затримки навіть із `--cpu-boost`).
- Для компенсації нестабільності мережі та cold start у `match-analytics-service` довелося додати `RankCalculatorClient` із `@Retryable(attempts = "3", delay = "1s", multiplier = "2.0")` та збільшеним `read-timeout: 25s` у `application-cloud.yml`.
- Водночас сам `rank-calculator-service` є прикладом надмірного подрібнення (**nano-service**): він не має власного сховища даних і не інкапсулює складної незалежної інфраструктури.

---

## 2. Рішення (Decision)

**Об'єднати `rank-calculator-service` з `match-analytics-service`**, перенісши логіку розрахунку рейтингу (`RatingPolicy` та конфігуровані вагові коефіцієнти) безпосередньо в доменний/прикладний шар `match-analytics-service`, а окремий сервіс `rank-calculator-service` вивести з експлуатації (decommission).

### Нові межі сервісів
- **`roster-service`:** залишається незмінним (Tactical Draft, Auth, HATEOAS `_links`, БД `roster_db`).
- **`match-analytics-service`:** стає єдиним сервісом контексту **Match Analytics & Rating** — приймає результат матчу, перевіряє стан ростеру в `roster-service`, **in-process** обчислює `DeltaRR` і `tierStatus`, архівує ростер (з компенсацією `unarchive` у разі збою) та зберігає запис у `analytics_db`.
- **`rank-calculator-service`:** видаляється з runtime-топології Cloud Run, Artifact Registry (`cnu-repo`) та `Makefile`.

### Контракти взаємодії
- **Зовнішній REST API (`open-api/openapi.yaml`):** ендпоінти `POST /api/v1/matches/submit` та `GET /api/v1/matches/history/{playerId}` зберігають існуючі схеми запиту/відповіді (`MatchSubmissionRequest`, `MatchSubmissionResponse`, `MatchHistoryItemDto`) — **100% зворотна сумісність** із `Frontend SPA` та `roster-service` (`_links.submit_match`).
- **Внутрішній HTTP-контракт:** `POST /internal/v1/calculate-rating` та декларативний HTTP-клієнт `RankCalculatorClient` скасовуються. Замість мережевого виклику `MatchApplicationService` використовує локальний інтерфейс-порт `RatingPolicy` (у пакеті `domain`), реалізований через `@Singleton`-бін (`jakarta.inject`) із параметрами політики в `application.yml`.

### Зберігання даних
- `rank-calculator-service` не мав власної бази даних (stateless), тому злиття чи міграція схем БД не потрібні.
- Архітектурний патерн **Database-per-Service** повністю зберігається: `roster_db` (`roster-service`) та `analytics_db` (`match-analytics-service`).

---

## 3. Архітектурний аналіз за 4 критеріями

### Критерій 1: DDD Bounded Contexts та темп змін (Volatility)
- **Єдина мова (Ubiquitous Language):** формула `DeltaRR` оперує тими самими доменними поняттями, що й `Match` / `PlayerPerformance` (`isWin`, `roundMargin`, `kills`, `deaths`, `assists`, `combatScore`, `isAfk`, `deltaRR`, `tierStatus`). Окремої предметної термінології, відмінної від аналітики матчу, у калькуляторі немає.
- **Спільний темп змін (Coupling & Volatility):** будь-яка зміна вхідних метрик (наприклад, додавання нового параметру `isAfk` чи `firstBloods` або корекція меж `roundMargin`) вимагає синхронної зміни та деплою обох сервісів (`RankCalculationRequest` у двох модулях + `RatingPolicy`). Це класична ознака **розподіленого моноліту**, коли сервіси змінюються й релізяться разом (lock-step).
- **Висновок:** об'єднання усуває штучну межу всередині одного Bounded Context. Якщо в майбутньому розрахунок MMR перетвориться на складний незалежний домен (наприклад, сезонний ML-перерахунок чи регіональні таблиці лідерів), інтерфейс `RatingPolicy` дозволить безболісно знову виділити його в окремий сервіс.

### Критерій 2: Модель масштабованості Scale Cube (осі X, Y, Z)
- **Вісь X (Horizontal Cloning):** `match-analytics-service` залишається stateless на рівні інстансів, тому Cloud Run так само вільно масштабує його горизонтально (`min-instances=0`, `max-instances=3+`). Обчислення `DeltaRR` — це кілька арифметичних операцій (наносекунди CPU, ~0 байт додаткової пам'яті), що не створює навантаження на пул потоків або БД.
- **Вісь Y (Functional Decomposition):** ми свідомо знижуємо гранулярність по осі Y (з 3 сервісів до 2), усуваючи надмірну декомпозицію там, де витрати на міжпроцесну комунікацію перевищують виграш від ізоляції.
- **Вісь Z (Data Partitioning):** не зазнає впливу, оскільки `rank-calculator-service` не володів персистентними даними, а таблиці `matches` і `match_players` в `analytics_db` за потреби можна шардувати по `player_id` або часу незалежно від того, чи викликається `RatingPolicy` локально.

### Критерій 3: Мережеві витрати, відмовостійкість та холодний старт (`min-instances=0`)
- **Кількість синхронних HTTP-викликів:** на одному запиті `POST /api/v1/matches/submit` кількість синхронних мережевих переходів зменшується з **4** (`GET roster` → `POST calculate-rating` → `POST archive` + опціональний `unarchive`) до **3** (`GET roster` → `POST archive` + опціональний `unarchive`). Кожен щасливий запит економить 1 повний HTTP round-trip (TLS + серіалізація JSON + мережева затримка Cloud Run).
- **Холодний старт (Cold Start):** повністю зникає каскадне пробудження третього JVM-контейнера (`rank-calculator-service`). У зв'язці з `prewarmCloudServices()` на фронтенді обидва сервіси (`roster` і `analytics`) прогріваються паралельно ще до натискання кнопки `Submit Game Result`.
- **Відмовостійкість:** зникає цілий клас часткових збоїв (network timeout, `503 Service Unavailable`, вичерпання `@Retryable` при розрахунку рейтингу) — обчислення `DeltaRR` стає детермінованим викликом методу в межах однієї JVM.

### Критерій 4: Когнітивне навантаження та операційна складність
- **Кількість модулів і контейнерів:** 2 сервіси замість 3 (`roster-service`, `match-analytics-service`).
- **Бази даних:** без змін (2 БД: `roster_db`, `analytics_db`).
- **Конфігурації деплою та CI/CD:**
  - `Makefile`: у цілі `deploy-cloud` зникає крок `[1/4] Deploying rank-calculator-service` та передача `RANK_CALCULATOR_URL` / `RANK_SERVICE_URL`;
  - **Artifact Registry:** зберігається 2 Docker-образи замість 3 (економія ~100 МБ безкоштовної квоти з 0.5 ГБ Free Tier);
  - **Локальна розробка:** достатньо запускати 2 бекенд-сервіси замість 3 (`make run-roster` та `make run-analytics`).
- **Когнітивне навантаження на команду:** розробникам не потрібно підтримувати дубльовані DTO (`RankCalculationRequest`/`Response`), налагоджувати HTTP-таймаути та мокати мережевий клієнт у тестах — тестування зводиться до швидких unit-тестів доменного/прикладного шару.

---

## 4. Наслідки (Trade-offs)

### Переваги (+)
- **Менша латентність (Latency):** усунення 1 синхронного HTTP-виклику на кожному сабміті матчу та повне усунення холодного старту 3-го контейнера в Cloud Run.
- **Вища надійність:** розрахунок рейтингу не може впасти через мережевий збій або таймаут внутрішнього сервісу.
- **Простіший DevOps і нижчі витрати квот:** мінус один Cloud Run сервіс, мінус один образ у Artifact Registry, менше змінних середовища та простіший `Makefile`.
- **Чистіший рефакторинг моделі:** зміни в статистиці матчу та формулі рейтингу робляться в одному модулі атомарно без ламання внутрішніх HTTP-контрактів.

### Компроміси та мінуси (-)
- **Втрата незалежного деплою та масштабування калькулятора:** оновлення коефіцієнтів рейтингу тепер вимагає перебілду та передеплою всього `match-analytics-service` (хоча з урахуванням конфігурації через env vars / `application.yml` коефіцієнти можна змінювати без перекомпіляції коду).
- **Спільний пул ресурсів JVM:** якщо в майбутньому формула рейтингу перетвориться на важку CPU/ML-задачу (наприклад, розрахунок по всій команді або аналіз реплеїв), вона конкуруватиме за CPU/пам'ять з I/O-операціями запису та читання історії матчів у `match-analytics-service`.
- **Технологічна однорідність:** логіка рейтингу прив'язана до JVM/Micronaut і не може бути переписана на іншу мову (наприклад, Python для Data Science) без повторного виділення в окремий сервіс.

> **Стратегія зворотного виділення (Exit Strategy):** за рахунок дотримання Hexagonal Architecture (`RatingPolicy` як порт у `domain/`, інжектований через `jakarta.inject`) зворотне виокремлення калькулятора у мікросервіс у разі зростання складності потребуватиме лише заміни локальної `@Singleton`-реалізації на HTTP-адаптер без зміни бізнес-логіки `MatchApplicationService`.
