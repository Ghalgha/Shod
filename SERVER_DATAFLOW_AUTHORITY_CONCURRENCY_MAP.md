# Карта потоков данных, полномочий и конкурентных сценариев серверной части Shod

**Состояние проверки:** статический аудит исходников ветки `migration/phase-1-foundation`, commit `5b3b92a75603b8a4cec472f136423514f62a2cc2`.  
**Изменения:** только этот документ. Исходный код, тесты и CI не запускались и не изменялись.  
**Ограничение:** выводы основаны на чтении кода и тестов; это не динамическое доказательство поведения на работающем сервере.

## 1. Исправление предыдущей карты

Предыдущая карта описывала структуру до актуального разнесения файлов. В проверенной ревизии Rust-модули объявлены в `rust-server/src/main.rs:23-49` и привязаны к файлам:

- `dataplane/dataplane.rs` — `DataplaneRuntime` и цикл обработки;
- `protocol/protocol.rs` — протокол, криптографические сессии, контрольные события и GETCONF;
- `transport/tokio_io.rs` — UDP/TUN I/O и очереди отправки;
- `tun/tun_device.rs` — таблица потоков/маршрутов;
- `config/model.rs` — модель БД и фоновая персистентность;
- `proxy/proxy_route.rs`, `proxy/tproxy.rs` — локальный прокси;
- `web_panel.rs` и `web_panel/*.rs` — HTTP-маршруты и обработчики панели.

Следовательно, прежнее утверждение о том, что весь I/O и dataplane находятся в одном файле, устарело. Но разделение пока не означает малые/узкоспециализированные модули: `protocol/protocol.rs` — около 6 280 строк, `main.rs` — около 1 775 строк, `tokio_io.rs` — около 1 691 строки. `App` по-прежнему объединяет БД, сессии, полномочия, метрики, прокси и runtime-состояние (`main.rs:289-330)). Это остаётся архитектурным риском, но само по себе не доказывает уязвимость.

## 2. Архитектура исполнения и владение состоянием

```mermaid
flowchart TD
    DB[(SQLite / config directory)] -->|load| BOOT[main.rs: async_main]
    BOOT --> APP[Arc<App>]
    APP --> WEB[Axum web panel]
    APP --> CTRL[Tokio control loop]
    APP --> DP[DataplaneHandle]
    DP --> THREAD[Dedicated shod-dataplane thread]
    THREAD --> ENGINE[ProtocolEngine]
    THREAD --> IO[TokioIo: UDP + TUN]
    ENGINE <--> ROUTES[RouteTable]
    ENGINE -->|ControlEvent| CTRL
    CTRL -->|ProtocolCommand| DP
    CTRL -->|DB locks| APP
    APP -->|snapshots / traffic| PERSIST[shod-db-writer thread]
    PERSIST --> DB
```

### 2.1 Dataplane — единственный владелец горячего состояния

`dataplane::spawn()` создаёт отдельный поток `shod-dataplane` с однопоточным Tokio runtime (`dataplane.rs:164-223`). Внутри `run_dataplane()` один цикл попеременно обслуживает UDP, TUN, команды и таймер (`dataplane.rs:276-481`).

В этом потоке живут и последовательно изменяются:

- `ProtocolEngine.sessions`, `by_peer`, `by_id`;
- криптографические ключи и replay state каждой `HotSession`;
- `RouteTable`;
- epoch-карта dataplane;
- stream inventory / repair state.

Это важная положительная граница: одновременного доступа нескольких потоков к внутренним структурам `ProtocolEngine` нет. Синхронизация между control plane и dataplane идёт через очередь команд, а не через прямую мутацию `ProtocolEngine`.

### 2.2 Очереди и обратный поток

- Control events передаются через bounded Tokio mpsc; события создаются в dataplane (`protocol.rs:2046-2054`, `2711-2738`).
- Control loop принимает события и запускает обработчики payload параллельно, ограничивая их семафором (`protocol.rs:4038-4107`).
- Команды возвращаются в dataplane через `DataplaneHandle::try_send`; ёмкость очереди по умолчанию 4096 (`dataplane.rs:52-61, 90-98, 172-175`).
- `try_send` не ждёт освобождения места: при переполнении возвращает ошибку `dataplane command queue is full` (`dataplane.rs:91-97`).

Таким образом, dataplane сериализован, но контрольные операции, которые его конфигурируют, могут выполняться конкурентно и конкурировать за bounded queue.

## 3. Потоки данных

### 3.1 Запуск и построение криптографических credentials

1. `async_main()` загружает Database и создаёт `Arc<App>` (`main.rs:1059-1176`).
2. `protocol::start()` вызывает `build_credentials()`, публикует снимок и запускает dataplane (`protocol.rs:1540-1577`).
3. `build_credentials()` читает `main_password` и все ключи `db.passwords`, получает/вычисляет производные ключи и создаёт `CredentialSet` (`protocol.rs:1722-1765`).
4. Dataplane проверяет входящий setup-пакет по доступным credentials; при успешной проверке создаёт HotSession с password и crypto key этого credential (`protocol.rs:2002-2043`, обработка setup начинается в `handle_unknown_legacy`).

**Граница доверия:** криптографическая аутентификация UDP-пакета доказывает владение ключом, соответствующим credential, которым был расшифрован пакет. Это исходная идентичность hot-сессии.

### 3.2 Создание клиентского доступа через панель

1. Все защищённые API-маршруты собраны в `protected` и получают `auth_middleware` (`web_panel.rs:402-533`).
2. `clients_create()` проверяет поля, получает write-lock БД, создаёт пароль, IP, запись `PasswordEntry`, генерирует ссылку и отправляет snapshot на сохранение (`clients.rs:231-350`).
3. После подтверждения сохранения вызывает `refresh_credentials_report()`, который перестраивает CredentialSet и посылает `ReplaceCredentials` в dataplane (`clients.rs:351-354`, `auth.rs:290-304`, `protocol.rs:1580-1584`).
4. Dataplane удаляет hot-сессии, credentials которых больше нет, затем заменяет набор credentials (`protocol.rs:3395-3406`).

Пароль доступа — bearer credential. Владение им позволяет пройти протокольную проверку соответствующего доступа; это не то же самое, что веб-пароль панели.

### 3.3 Вход в панель и полномочия HTTP

`auth::authorized()` принимает любой из следующих вариантов:
- действующий токен cookie из `App.web_sessions`;
- `X-API-Key`, равный `web_pass`, `startup_main_password` или текущему `db.main_password`;
- Bearer token с теми же значениями либо действующий web-session token.

См. `web_panel/auth.rs:57-119`. Логин по имени/паролю панели выдаёт случайный токен, хранимый в виде хеша, с ограничением срока жизни (`auth.rs:162-226)).

Важное следствие: web middleware не создаёт разные роли для чтения, изменения клиентов, настроек, прокси и перезагрузки. Один прошедший middleware субъект получает доступ ко всему набору защищённых API, включая изменение master password, import/export, reboot и управление прокси (`web_panel.rs:402-533`). Это единая административная граница, а не RBAC.

### 3.4 GETCONF: фактический путь данных и полномочий

```mermaid
sequenceDiagram
    participant C as Client
    participant E as ProtocolEngine
    participant Q as ControlEvent queue
    participant H as control_loop task
    participant DB as Database
    participant D as Dataplane command queue
    C->>E: encrypted GETCONF
    E->>E: decrypt with current HotSession key
    E->>E: parse incoming_password / generation / salt
    E->>Q: Payload(session_id, plaintext)
    Q->>H: spawn bounded async handler
    H->>DB: getconf_credential_access(incoming_password)
    H->>DB: read/write access IP, worker limit, routing
    H->>D: UpdateEpoch(session_id, incoming_password, ...)
    H->>D: SetAuthoritativeEpoch(incoming_password, ...)
    H->>D: ActivateTunnel(session_id, access IP, ...)
    D->>E: mutate HotSession and RouteTable
    H-->>C: TUNCONF / routing payload
```

Подробности:

1. `handle_existing()` расшифровывает пакет ключом существующей HotSession. Если пароль/epoch в GETCONF отличается от текущей hot-идентичности, код трактует это как `Replace`: удаляет слот и создаёт новую hot-сессию, сохраняя прежний password, key и out_key, но используя входящий generation/salt (`protocol.rs:2552-2624`).
2. `parse_getconf_identity()` извлекает пароль из payload (`protocol.rs:3934-3965`).
3. `handle_getconf()` выбирает непустой пароль из payload; только при пустом поле использует `session.password` (`protocol.rs:4651-4692`). До проверки существования/статуса этого credential обработчик уже записывает переданный `worker_id` в публичную Session (`4759-4761`); отклонённый запрос с другим password может оставить это изменение в живой сессии, поскольку ветка отказа удаляет Session только при совпадении её identity с запросом (`4837-4840`). Это отдельная мутация до авторизации, хотя она не даёт сама по себе полномочий на другой access.
4. `getconf_credential_access()` проверяет, что пароль является main credential либо активной, неистёкшей и не деактивированной записью доступа (`protocol.rs:4342-4363`).
5. На основании выбранного credential выбираются worker limit, IP и routing rule (`protocol.rs:4365-4419, 4781-4824, 4853-4965`).
6. Затем ставятся команды `UpdateEpoch`, `SetAuthoritativeEpoch` и `ActivateTunnel` (`protocol.rs:4983-5042`).

**Подтверждённое несоответствие:** между credential, которым был расшифрован пакет, и credential из GETCONF нет обязательного равенства. Наличие/активность второго пароля проверяется, но сравнения с исходным `session.password` нет.

**Уточнение риска:** это не доказывает получение доступа B только по паролю A. Для успешного выбора B обработчик требует действующий пароль B. Подтверждён именно разрыв идентичности между криптографической сессией и выбранной записью доступа. Он становится особенно опасным при компрометации/повторном использовании одного из секретов и создаёт внутренне противоречивое состояние даже при легитимном владении обоими секретами.

### 3.5 Туннель и маршрутизация пакетов

- `ActivateTunnel` регистрирует endpoint в `RouteTable`, записывает IP, registration id, worker id и desired count в HotSession и публичную Session (`protocol.rs:2830-2877`).
- Uplink: пакет от клиента принимается только если source IP совпадает с tunnel IP hot-сессии; затем он записывается в TUN (`protocol.rs:2742-2827`).
- Downlink: из TUN извлекается destination key, по нему выбирается активный endpoint/stream, пакет шифруется и отправляется соответствующей сессии (`protocol.rs:3180-3193`, `2904-2998`).
- RouteTable хранит группы endpoint'ов, registration id и slot; регистрация/удаление и выбор потока выполняются внутри dataplane (`tun/tun_device.rs:140-204, 346-455`).

### 3.6 Хранение и учёт трафика

Database хранит main credential, клиентские password entries, группы, routing rules, DNS, настройки VK и прокси (`config/model.rs:213-250`). Сохранение выполняет отдельный поток `shod-db-writer`; snapshot и traffic updates идут через очередь revisions (`model.rs:382-475, 477-571`).

Счётчики сессии сначала публикуются из hot-сессии в публичный `Session` (`protocol.rs:1183-1231`), затем `flush_traffic()` распределяет их по `session.password` (`protocol.rs:5231-5264`). Это существенно для GETCONF: `UpdateEpoch` меняет `HotSessionCold.password`, но публичный `Session.password` — обычная неизменяемая строка и остаётся исходной (`Session` — `protocol.rs:753-771`; `update_epoch` — `2879-2902`). Поэтому после описанного cross-credential перехода dataplane может маршрутизировать трафик по IP доступа B, а накопленные счётчики будут отнесены к исходному паролю A. Это подтверждённое следствие кода, не предположение о runtime.

## 4. Карта полномочий и изменяемых данных

| Субъект / компонент | Что подтверждает его полномочия | Что может менять / делать |
|---|---|---|
| Web admin session | действующий cookie/API token | все защищённые HTTP API: клиенты, группы, правила маршрутизации, настройки, прокси, логи, import/export, reboot |
| Web API key | web password, startup main password или текущий main password | те же защищённые HTTP API; отдельной роли только для чтения нет |
| Client credential | успешная криптографическая проверка пакета по derived key | создать протокольную сессию под этим credential |
| GETCONF handler | действующий пароль, указанный в payload; проверка active/not expired/not deactivated | выбирать access IP, routing rule и worker limit; обновлять epoch и активировать tunnel |
| ProtocolEngine | внутренний владелец горячего состояния | crypto sessions, replay state, epochs, tunnel registration, stream selection, UDP/TUN forwarding |
| control loop | внутренний runtime task | читать/менять БД, проверять GETCONF/DISCONNECT, посылать ProtocolCommand |
| DB persistence worker | внутренняя очередь revisions | записывать snapshots и traffic counters на диск |
| TUN/RouteTable | dataplane state, установленный командами | маршрутизировать по IP/flow и выбирать worker endpoint |

**Принципиальная архитектурная проблема:** полномочия клиента не представлены отдельным типизированным объектом, который неизменно связывает `session_id`, crypto credential, access id, generation и разрешённые действия. Вместо этого password передаётся строкой через несколько слоёв, а публичная и hot-модели сессии могут расходиться.

## 5. Конкурентные сценарии

### C1. Параллельные GETCONF одного пароля — частично защищено

`lock_password_epoch()` создаёт/получает slot в `App.password_epochs`, блокирует его mutex и повторно проверяет, что slot всё ещё текущий (`protocol.rs:4436-4473`). GETCONF держит этот lock во время проверки/обновления epoch и записи БД (`4842-4981`). Это сериализует epoch transitions для одного password и защищает от простого смешения generation/salt в самой `PasswordEpochState`.

Ограничение: эта блокировка не покрывает все операции сессии и не сериализует операции для разных паролей.

### C2. Одна публичная Session одновременно обрабатывает GETCONF с разными паролями — подтверждённый race-риск

Control loop запускает разные `Payload` обработчики в отдельных Tokio tasks (`4038-4107`). Mutex ключуется по password, поэтому два запроса одной Session, но с разными действующими паролями A/B, получают разные locks.

При этом оба обработчика могут менять одни и те же поля публичной Session:
- `worker_id` меняется до завершения проверки доступа (`4759-4761`);
- `generation_id` и `session_salt` меняются раздельными операциями (`4421-4434`);
- команды `UpdateEpoch` могут последовательно присвоить одной HotSession разные password/epoch (`2879-2902)).

Результат зависит от порядка завершения задач и постановки команд. Возможны рассогласование public Session / HotSession, непредсказуемая финальная привязка маршрута и неверный учёт трафика. Необходим интеграционный тест с одной Session и двумя одновременно исполняемыми GETCONF; текущие тесты этого сценария не покрывают.

### C3. GETCONF против удаления/деактивации/истечения доступа — TOCTOU-риск

GETCONF проверяет запись в БД, затем освобождает DB lock и позже отправляет команды dataplane. Password janitor сначала удаляет истёкшую запись под DB write-lock, затем отдельно посылает `DropPassword` и обновляет CredentialSet (`protocol.rs:5364-5393`). Обработчики удаления/деактивации в панели используют аналогичный разнесённый процесс обновления БД и runtime credentials.

Между проверкой GETCONF и применением команд состояние доступа может измениться. `lock_password_epoch` не синхронизирован с password janitor или операциями панели. Обновление credentials обычно должно удалить hot-сессию, но атомарной транзакции «проверка доступа + epoch + tunnel activation» нет. Это подтверждённое окно гонки на уровне архитектуры; устойчивое получение доступа после удаления не заявляется без проверки всех порядков команд и ошибок очереди.

### C4. Переполнение очереди ProtocolCommand — подтверждённый механизм частичного применения

Очередь имеет фиксированную ёмкость 4096; `try_send` сразу возвращает ошибку при заполнении (`dataplane.rs:52-61, 90-98`). GETCONF сначала меняет публичные поля Session и epoch в БД/памяти, а затем независимо отправляет `UpdateEpoch`, `SetAuthoritativeEpoch`, `ActivateTunnel` (`protocol.rs:4983-5042`). Если очередь заполнится между этими отправками, часть команд может быть принята, а часть — отклонена. Обработчик вернёт ошибку, но уже изменённые состояния автоматически не откатываются.

Это не означает, что очередь регулярно переполняется; это подтверждённое поведение при backpressure. Нужен тест отказа каждой команды по отдельности и атомарный command/batch или компенсирующая транзакция.

### C5. Удаление сессии во время асинхронного control handler — race между жизненным циклом

Обработчик получает `Arc<Session>` из DashMap и после этого выполняет await'ы; параллельно dataplane event handler, janitor или админская операция могут удалить запись из `App.sessions` и отменить token. Уже полученный Arc остаётся валидным и код продолжает обработку. Перед постановкой критических команд нет общей проверки, что эта же Session всё ещё является текущей записью `App.sessions`.

Dataplane дополнительно проверяет наличие `session_id` в `by_id` перед применением команд, что защищает внутренний слот от обращения к уже удалённой сессии (`protocol.rs:2886-2887, 2838-2840`), но не гарантирует согласованность внешней БД/публичного Session. Риск — поздняя команда после закрытия/замены; конкретное вредоносное последствие требует воспроизведения.

### C6. Одновременные GETWORKERS и GETCONF — race desired_stream_count

`handle_getworkers()` обновляет desired count у публичных сессий с совпадающими password/generation и ставит `UpdateDesiredStreams` (`protocol.rs:4263-4339`). GETCONF независимо вычисляет и записывает desired count (`4781-4918`). В dataplane команды применяются последовательно, но их порядок определяется конкурентной постановкой в очередь. Это может дать кратковременное расхождение публичного и hot desired count или применить более старое значение после нового. Проверка полномочий GETWORKERS также выбирает password из payload/fallback на Session, поэтому должна использовать ту же модель identity binding, что и GETCONF.

### C7. Переполнение control-event queue — потеря событий

Dataplane отправляет `SessionCreated`, `Payload`, `IngressBeforeTunnel` через `try_send`; некоторые результаты намеренно игнорируются (`protocol.rs:2046-2054, 2711-2738`). При заполнении очереди событие может быть потеряно: например, публичный Session не будет зарегистрирован в `App.sessions` либо control payload не будет обработан. Это bounded backpressure с потерей события, а не бесконечная очередь. Требуется отдельный учёт отказов `try_send` и тест переполнения.

### C8. Shutdown dataplane

Shutdown посылает cancellation и пытается поместить команду Shutdown в очередь; при полной/закрытой очереди команда не помещается, но cancellation flag уже выставлен (`dataplane.rs:100-114`). Runtime ждёт завершения потока до одной секунды (`dataplane.rs:139-160`). Цикл dataplane выполняет ограниченный flush UDP и flush TUN при выходе (`dataplane.rs:474-481`). Это best-effort остановка, а не гарантия доставки всех накопленных пакетов.

## 6. Проверка существующих тестов и пробелы

Найденные тесты:
- `getconf_epoch_parser_is_strict` проверяет формат parser, не авторизацию относительно уже аутентифицированной Session (`protocol.rs:5629-5651`);
- `client_getconf_fixture_authenticates_with_matching_password_only` проверяет криптографическую расшифровку fixture правильным и неправильным ключом, но не cross-credential GETCONF (`5661-5684`);
- `concurrent_session_admission_accepts_each_new_session_key`, `ten_clients_concurrent_reconnections_keep_password_identities_isolated`, `same_password_reconnections_converge_to_a_complete_generation_pair` тестируют отдельный `PasswordEpochState` и mutex, но не полный control loop, общую Session и очередь команд (`5908-6028));
- тесты RouteTable проверяют точность registration id, замену транспорта, round-robin и pinning flow (`tun/tun_device.rs:498-756)).

**Не найдено теста, который одновременно выполняет:**
1. создание hot-сессии с credential A;
2. отправку GETCONF с credential B;
3. проверку того, что A и B различаются;
4. проверку неизменности ключей и всех полей идентичности;
5. проверку IP, routing, счётчиков, disconnect и удаления доступа после такого запроса.

Также не найдено интеграционного теста для C2–C7 с реальными `ProtocolCommand` и `ControlEvent`.

## 7. Итоговая матрица подтверждённости

| Пункт | Статус | Вывод |
|---|---|---|
| Разделение dataplane / control plane | Подтверждено | Hot state принадлежит одному потоку; control handlers параллельны |
| GETCONF credential binding | Подтверждено | Payload password не сравнивается с исходной crypto identity |
| Получение B без пароля B | Не подтверждено | Проверка БД требует действующий пароль B |
| Раздвоенная идентичность Session/HotSession | Подтверждено | Hot password меняется, public Session.password — нет; worker_id публичной Session меняется до проверки GETCONF credential |
| Ошибка учёта трафика после cross-credential transition | Подтверждено по коду | flush_traffic использует исходный public Session.password |
| Конкурентные GETCONF разных credentials одной Session | Подтверждённый race-риск | Разные epoch locks, общие mutable поля и общий session_id |
| GETCONF vs revoke/expiry | TOCTOU-риск | Проверка и runtime применение не атомарны |
| Частичное применение команд при переполнении | Подтверждено | Независимые try_send могут завершиться по-разному |
| Потеря ControlEvent при заполнении очереди | Подтверждённый механизм | try_send ошибки местами игнорируются |
| Прямое конкурентное изменение RouteTable разными потоками | Не обнаружено | RouteTable принадлежит одному dataplane thread |

## 8. Приоритет дальнейшей работы

1. **Единая неизменяемая идентичность аутентифицированной сессии.** На входе control handler получать типизированный объект, связанный с credential, которым расшифрован пакет. GETCONF/GETWORKERS/DISCONNECT не должны переопределять credential через произвольную строку payload.
2. **Развести crypto identity и access identity только явной операцией.** Если смена доступа действительно поддерживается, это должна быть отдельная повторная аутентификация новым credential с созданием нового криптографического контекста, а не переприсвоение password при сохранении старых ключей.
3. **Сделать identity одной атомарной единицей.** Password/access id, generation и salt не должны читаться/записываться как несвязанные поля.
4. **Атомаризировать runtime переход.** Обновление hot session, authoritative epoch и tunnel registration должно быть одной командой/транзакцией с единым результатом либо иметь rollback.
5. **Синхронизировать revoke/expiry с epoch lock.** Удаление или деактивация доступа должно блокировать новые переходы и завершать существующие до публикации обновлённого CredentialSet.
6. **Добавить интеграционные конкурентные тесты C2–C7.** Особенно: A→B GETCONF, два одновременных GETCONF на одной Session, revoke во время GETCONF, очередь команд на грани заполнения и удаление Session во время await.
7. **Исправить индекс аудита отдельно.** В текущей записи о GETCONF в `AUDIT_FINDINGS_PRIORITY.md` поле пути ошибочно указывает `rust-server/src/proxy/.gitkeep`, хотя реальные участки находятся в `rust-server/src/protocol/protocol.rs`. В этом изменении исходный файл аудита не редактировался.

## 9. Файлы, использованные для проверки

- `rust-server/src/main.rs` — модульная карта, `App`, запуск runtime и shutdown.
- `rust-server/src/dataplane/dataplane.rs` — поток dataplane, command queue, backpressure, shutdown.
- `rust-server/src/protocol/protocol.rs` — Session, CredentialSet, ProtocolEngine, control loop, GETCONF, disconnect, traffic flush и тесты.
- `rust-server/src/transport/tokio_io.rs` — UDP/TUN sockets, packet queues и PacketSink.
- `rust-server/src/tun/tun_device.rs` — RouteTable и выбор stream endpoint.
- `rust-server/src/config/model.rs` — Database и persistence worker.
- `rust-server/src/web_panel.rs`, `rust-server/src/web_panel/auth.rs`, `rust-server/src/web_panel/clients.rs` — API и управление полномочиями.
- `AUDIT_FINDINGS_PRIORITY.md` — прежняя запись о GETCONF и другие аудиторские пункты.

