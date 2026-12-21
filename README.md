# Аренда автомобилей

Лабораторная работа № 5, вариант 6. Сервис передаёт изменения календаря автомобиля через Project Reactor и Server-Sent Events.

## Запуск

Нужны JDK 21 и Docker с Compose. Maven Wrapper входит в проект. Задайте переменную окружения `DB_PASSWORD` для локальной базы. При следующих запусках с тем же томом используйте тот же пароль.

В PowerShell из корня проекта выполните

```powershell
$env:DB_PASSWORD = Read-Host "Пароль локальной базы"
docker compose up -d --wait
.\mvnw.cmd spring-boot:run
```

В Linux и macOS после установки `DB_PASSWORD` используйте `docker compose up -d --wait` и `./mvnw spring-boot:run`.

Приложение доступно на `http://localhost:8080`. PostgreSQL слушает `127.0.0.1:55432`, имя базы и пользователь по умолчанию — `car_rental`. Redis доступен на `127.0.0.1:56379`. Порты можно изменить через `DB_PORT` и `REDIS_PORT`. Команда `docker compose down` сохраняет тома PostgreSQL и Kafka. Кэш заполняется заново при следующих запросах.

Kafka запускается в режиме KRaft с одним брокером. Приложение подключается к `127.0.0.1:59092`, внутри контейнера команды используют `127.0.0.1:9092`. Порт на компьютере можно изменить через `KAFKA_PORT`. Для своего брокера задайте `KAFKA_BOOTSTRAP_SERVERS`. Имя топика меняется через `RENTAL_EVENTS_TOPIC`. При запуске приложение создаёт топик с тремя разделами и одной репликой.

Для уже установленного PostgreSQL задайте `DB_URL` (например, `jdbc:postgresql://localhost:5432/car_rental`), `DB_USER` и `DB_PASSWORD`. База должна существовать. Пользователю нужны права на создание таблиц и расширения `btree_gist`, если оно ещё не установлено. При запуске Flyway применяет [миграции](src/main/resources/db/migration), а Hibernate сверяет их с сущностями.

Для подключения к своему Redis задайте `REDIS_HOST`, `REDIS_PORT` и при необходимости `REDIS_PASSWORD`.

## Проверка

`.\mvnw.cmd clean verify` в Windows или `./mvnw clean verify` в Linux и macOS запускает тесты с отдельными контейнерами PostgreSQL, Redis и Kafka через Testcontainers. Для этого достаточно запущенного Docker.

Без Docker можно использовать отдельные тестовые базы. Для PostgreSQL задайте `TEST_DB_URL`, `TEST_DB_USER`, `TEST_DB_PASSWORD` и `TEST_DB_DRIVER=org.postgresql.Driver`. Для Redis укажите `TEST_REDIS_HOST`, `TEST_REDIS_PORT` (по умолчанию `6379`) и при необходимости `TEST_REDIS_PASSWORD`. Для тестового брокера задайте `TEST_KAFKA_BOOTSTRAP_SERVERS`. Тесты создают отдельный топик со случайным именем. Для каждого запуска нужны чистые тестовые базы.

Примеры в [cars.http](cars.http) и [rentals.http](rentals.http) выполняются по порядку в HTTP-клиенте IntelliJ IDEA. Если тестовый клиент или автомобиль уже существует, измените почту, номер удостоверения и номер машины в примере.

## Обновления через Project Reactor

При выборе дат клиенту удобно видеть изменения календаря сразу после оформления или отмены брони. Одно HTTP-соединение с Server-Sent Events (SSE) заменяет повторные запросы клиента.

| Запрос | Результат |
| --- | --- |
| `GET /api/cars/{id}/calendar` | Один список занятых периодов в JSON |
| `GET /api/cars/{id}/calendar/stream` | Поток событий `calendar` с полным списком периодов |

Для разового ответа используется `Mono`, для потока обновлений — `Flux`. Первым событием приходит текущее состояние. После переподключения клиент снова получает актуальные данные. Пропущенные промежуточные события не воспроизводятся.

Получатель Kafka сохраняет событие аренды и отправляет через Redis Pub/Sub сигнал об изменении календаря конкретной машины. Сигнал получают и другие экземпляры приложения. Данные для ответа читаются из PostgreSQL.

JPA и JDBC работают синхронно. В `LiveUpdates` вызов `Mono.fromCallable` откладывает чтение до подписки, а `subscribeOn(Schedulers.boundedElastic())` переносит его на рабочий поток. `concatMap` выполняет чтения по очереди. Если сигналов слишком много, `onBackpressureLatest` оставляет последний ожидающий сигнал. `distinctUntilChanged` пропускает только изменившиеся данные.

Каждые 15 секунд сервер отправляет служебный комментарий `keep-alive` и сверяет данные с базой на случай пропуска сигнала. Если Redis недоступен при подключении, остаётся периодическая проверка. Интервал задаётся в `stream.refresh-interval`.

### Проверка в PowerShell

Оставьте приложение запущенным. Во втором окне создайте машину и клиента, затем подготовьте даты аренды.

```powershell
$api = 'http://localhost:8080/api'
$n = Get-Random -Minimum 100000 -Maximum 999999
$car = @{brand='Kia'; model='Rio'; year=2021; registrationNumber="K$n"; carClass='Economy'; dailyRate=2500}
$client = @{name='Anna'; email="anna$n@example.com"; driverLicenseNumber="DL$n"}
$id = (Invoke-RestMethod "$api/cars" -Method Post -ContentType 'application/json' -Body ($car | ConvertTo-Json)).id
$cid = (Invoke-RestMethod "$api/customers" -Method Post -ContentType 'application/json' -Body ($client | ConvertTo-Json)).id
$today = (Get-Date).Date
$dates = @{startDate=$today.ToString('yyyy-MM-dd'); endDate=$today.AddDays(2).ToString('yyyy-MM-dd')}
$booking = @{carId=$id; customerId=$cid} + $dates
"curl.exe -N $api/cars/$id/calendar/stream"
```

Скопируйте выведенную команду `curl.exe` в отдельное окно и оставьте его открытым. Опция `-N` отключает буферизацию вывода. Первая запись для новой машины выглядит так.

```text
event:calendar
data:[]
```

В окне с переменными оформите бронь.

```powershell
$rid = (Invoke-RestMethod "$api/rentals" -Method Post -ContentType 'application/json' -Body ($booking | ConvertTo-Json)).id
$rid
```

В календаре появится период с номером аренды `$rid`. Затем в окне с переменными оформите возврат.

```powershell
Invoke-RestMethod "$api/rentals/$rid/return" -Method Patch
```

После обработки события Kafka календарь снова покажет `[]`. Чтобы остановить просмотр календаря, нажмите `Ctrl+C`. Для проверки отмены создайте новую бронь и выполните `PATCH /api/rentals/{id}/cancel`.

## Календарь занятости

`GET /api/cars/{id}/calendar` возвращает текущие и будущие брони машины по дате начала. День возврата свободен. Если броней нет, ответом будет `[]`. Удалённая или неизвестная машина даёт `404`.

Модуль автомобилей читает топик `rip6.rentals` в группе `rip6-car-calendar`. Ключ сообщения — идентификатор машины в виде строки. Поэтому события одной машины попадают в один раздел. В значении передаётся JSON без персональных данных клиента.

```json
{
  "eventId": "e6ad58ce-884c-4caa-aa17-58da1c939145",
  "type": "CarRented",
  "rentalId": 15,
  "carId": 7,
  "startDate": "2030-07-01",
  "endDate": "2030-07-05"
}
```

| Событие | Изменение в календаре |
| --- | --- |
| `CarRented` | Появляется занятый период |
| `CarReturned` | После возврата период исчезает |
| `RentalCancelled` | Отменённая бронь освобождает даты |

Получатель сохраняет события в `car_rental_events`. Ограничения на `event_id` и пару `(rental_id, event_type)` защищают от дублей. Если возврат или отмена пришли раньше бронирования, календарь всё равно считает эту аренду закрытой. Некорректный JSON или несовпадение ключа с `carId` пропускаются с записью в журнал.

Обновление календаря происходит асинхронно. Для немедленной проверки дат используйте `GET /api/cars/{id}/status`. При оформлении аренды сервис проверяет занятость в транзакции PostgreSQL, поэтому задержка Kafka не даёт забронировать одну машину дважды.

### Отправка событий

Модуль аренды записывает изменения в `rentals` и событие в `rental_outbox` в одной транзакции PostgreSQL. При откате событие тоже исчезает. REST-запрос завершается после записи в базу, без ожидания ответа от Kafka.

Раз в секунду отправитель выбирает до 25 сообщений. Блокировка `FOR UPDATE SKIP LOCKED` позволяет нескольким экземплярам приложения разбирать очередь. Для одной аренды сначала отправляется `CarRented`, затем отмена или возврат.

После подтверждения брокера отправитель удаляет запись из очереди. Если Kafka недоступна, событие остаётся в PostgreSQL до следующей попытки. При сбое после отправки возможна повторная доставка с тем же `eventId`. Получатель обработает её без дублирования брони.

При обновлении с предыдущей версии миграция `V4` помещает в очередь действующие и будущие брони, чтобы они появились в календаре.

## Кэширование в Redis

Сервис использует Cache-Aside. При первом чтении он получает данные из PostgreSQL и записывает ответ в Redis. Повторный запрос до истечения срока хранения возвращает сохранённый результат. Чтение не продлевает срок жизни ключа (TTL).

| Запрос | Ключ | TTL |
| --- | --- | --- |
| `GET /api/cars/{id}` | `rip6:car:{id}` | 10 минут |
| `GET /api/cars` без фильтров | `rip6:cars` | 1 минута |
| `GET /api/rentals/{id}` | `rip6:rental:{id}` | 5 минут |
| `GET /api/customers/{id}/rentals` | `rip6:customer:{id}:rentals` | 2 минуты |

Ответ хранится целиком в виде строки JSON. Это позволяет за одно чтение получить карточку или список в нужном порядке. Время жизни задают параметры `cache.*-ttl` в [application.properties](src/main/resources/application.properties).

- Карточка меняется редко. Состав каталога меняется при добавлении или удалении любой машины, поэтому его TTL короче. Создание, редактирование и удаление машины сбрасывают ключи карточки и каталога.
- Фильтры, технический статус и доступность на выбранные даты проверяются в PostgreSQL. При бронировании сервис блокирует строку автомобиля и проверяет занятость ещё раз.
- Статус аренды меняется при отмене или возврате. История клиента пополняется при каждом бронировании, поэтому её TTL короче. После создания, отмены и возврата сервис удаляет ключи аренды и истории этого клиента. Для клиента без аренд кэшируется пустой список. Имя, почта и номер удостоверения в Redis не попадают.

Ключи удаляются после успешного завершения транзакции. При откате прежние данные остаются в кэше. На время чтения из базы сервис ставит метку на 5 секунд. Если за это время запись изменилась и метку удалили, запоздалый ответ не попадёт в кэш.

При недоступности Redis сервис работает с PostgreSQL. Если во время сбоя ключ не удалось удалить, в нём может остаться старое значение до истечения TTL.

### Как проверить кэш

Во втором окне PowerShell из корня проекта задайте тот же `DB_PASSWORD`. Создайте машину и дважды запросите её карточку.

```powershell
$api = 'http://localhost:8080/api'
$n = Get-Random -Minimum 100000 -Maximum 999999
$data = @{brand='Kia'; model='Rio'; year=2021; registrationNumber="K$n"; carClass='Economy'; dailyRate=2500}
$car = Invoke-RestMethod "$api/cars" -Method Post -ContentType 'application/json' -Body ($data | ConvertTo-Json)
$id = $car.id
Invoke-RestMethod "$api/cars/$id"
Invoke-RestMethod "$api/cars/$id"
docker compose exec -T redis redis-cli GET "rip6:car:$id"
docker compose exec -T redis redis-cli TTL "rip6:car:$id"
```

В Redis появятся данные автомобиля и оставшееся время жизни в секундах. Измените тариф и проверьте ключ до следующего GET.

```powershell
$data.dailyRate = 2700
Invoke-RestMethod "$api/cars/$id" -Method Put -ContentType 'application/json' -Body ($data | ConvertTo-Json)
docker compose exec -T redis redis-cli TTL "rip6:car:$id"
```

Ответ `-2` означает, что ключ удалён. Следующий GET вернёт тариф 2700 и снова заполнит кэш.

Для проверки истории в том же окне зарегистрируйте клиента, оформите бронь и отмените её.

```powershell
$client = @{name='Anna'; email="anna$n@example.com"; driverLicenseNumber="DL$n"}
$customer = Invoke-RestMethod "$api/customers" -Method Post -ContentType 'application/json' -Body ($client | ConvertTo-Json)
$cid = $customer.id
$start = (Get-Date).Date.AddDays(1)
$booking = @{customerId=$cid; carId=$id; startDate=$start.ToString('yyyy-MM-dd'); endDate=$start.AddDays(2).ToString('yyyy-MM-dd')}
$rental = Invoke-RestMethod "$api/rentals" -Method Post -ContentType 'application/json' -Body ($booking | ConvertTo-Json)
$rid = $rental.id
Invoke-RestMethod "$api/rentals/$rid"
Invoke-RestMethod "$api/customers/$cid/rentals"
docker compose exec -T redis redis-cli TTL "rip6:rental:$rid"
docker compose exec -T redis redis-cli TTL "rip6:customer:${cid}:rentals"
Invoke-RestMethod "$api/rentals/$rid/cancel" -Method Patch
docker compose exec -T redis redis-cli EXISTS "rip6:rental:$rid" "rip6:customer:${cid}:rentals"
```

До отмены у обоих ключей положительный TTL. Сразу после отмены `EXISTS` возвращает `0`. При повторном запросе в истории будет статус `CANCELLED`.

## REST API

| Метод | Путь | Результат |
| --- | --- | --- |
| POST | `/api/cars` | Создать автомобиль. Ответ 201 и ссылка на него в заголовке `Location` |
| GET | `/api/cars` | Получить список, при необходимости отфильтровать по марке, классу и датам |
| GET | `/api/cars/{id}` | Получить карточку |
| PUT | `/api/cars/{id}` | Полностью заменить данные карточки с сохранением статуса и занятых дат |
| GET | `/api/cars/{id}/calendar` | Получить занятые периоды по событиям Kafka |
| GET | `/api/cars/{id}/calendar/stream` | Следить за изменениями календаря по SSE |
| GET | `/api/cars/{id}/status` | Проверить статус и доступность на сегодня или на указанный период |
| PATCH | `/api/cars/{id}/status` | Отправить машину на обслуживание или вернуть в прокат |
| DELETE | `/api/cars/{id}` | Удалить автомобиль. Ответ 204 без тела |

Для создания и обновления нужны все поля. Стоимость указана в рублях за сутки.

```json
{
  "brand": "Kia",
  "model": "Rio",
  "year": 2021,
  "registrationNumber": "А123ВС77",
  "carClass": "Economy",
  "dailyRate": 2500.50
}
```

Поиск по `brand` и `carClass` игнорирует регистр. При фильтрации по датам укажите оба параметра в формате `ГГГГ-ММ-ДД`.

```http
GET /api/cars?brand=Kia&carClass=Economy&startDate=2030-07-01&endDate=2030-07-05
```

Период включает день выдачи и заканчивается перед днём возврата. В примере машина нужна на четыре дня. С 5 июля её можно выдать снова.

`status` показывает состояние автомобиля в парке (`AVAILABLE` или `MAINTENANCE`), `changedAt` — время смены этого состояния. Поле `available` учитывает ещё и занятые даты. Удаление и отправка на обслуживание запрещены при текущей или будущей брони.

Ошибки возвращаются в формате `application/problem+json`. Поле `detail` содержит причину, а `fields` при ошибках валидации указывает проблемные поля.

- `400` — неверные данные, идентификатор или даты.
- `404` — автомобиль не найден.
- `409` — повтор регистрационного номера или конфликт с бронью. При сравнении номеров игнорируются регистр, пробелы и дефисы.

## Клиенты и аренда

| Метод | Путь | Результат |
| --- | --- | --- |
| POST | `/api/customers` | Зарегистрировать клиента |
| GET | `/api/customers/{id}` | Получить карточку клиента |
| POST | `/api/rentals` | Оформить бронь |
| GET | `/api/rentals/{id}` | Посмотреть даты, стоимость и статус аренды |
| GET | `/api/customers/{id}/rentals` | Получить историю аренд клиента |
| PATCH | `/api/rentals/{id}/cancel` | Отменить бронь |
| PATCH | `/api/rentals/{id}/return` | Оформить возврат машины |

Для регистрации нужны `name`, `email` и `driverLicenseNumber`. Почта и номер удостоверения должны быть уникальными. В ответе номер удостоверения скрыт.

Чтобы оформить бронь, передайте идентификаторы созданных клиента и машины в `POST /api/rentals`.

```json
{
  "customerId": 1,
  "carId": 1,
  "startDate": "2030-07-01",
  "endDate": "2030-07-05"
}
```

При тарифе 2500,50 ₽ за сутки четыре дня стоят 10 002 ₽. Поле `totalCost` хранит стоимость на момент оформления. Изменение тарифа машины на неё не влияет.

Новая бронь имеет статус `BOOKED`. Отменить её можно до дня выдачи включительно, вернуть машину — начиная с дня выдачи. Оба действия освобождают даты. Запись остаётся в истории со статусом `CANCELLED` или `RETURNED`. Повторная отмена или возврат дают ответ 409.

## Данные и транзакции

- `cars` хранит карточки машин. В `car_statuses` на каждый автомобиль приходится одна запись с тем же идентификатором. Карточка и статус создаются в одной транзакции.
- При удалении машина архивируется. Она исчезает из каталога, её регистрационный номер можно использовать снова.
- При бронировании, изменении статуса и удалении сервис блокирует строку автомобиля до завершения транзакции. Одновременно изменять другие машины можно.
- В `rentals` хранятся ссылки на `customers` и `cars`, даты, статус и стоимость. Внешние ключи сохраняют связи с клиентом и машиной даже после её архивации.
- Доступность определяется по записям `BOOKED`. Ограничение PostgreSQL исключает пересечения для одной машины. Отмена или возврат меняют статус в транзакции, и даты освобождаются. При ошибке изменения откатываются.
