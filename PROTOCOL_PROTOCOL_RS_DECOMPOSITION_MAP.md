# Проверенная карта зависимостей и декомпозиции protocol.rs

> Статус: `ReplayState`, `PasswordEpochState`/`PasswordEpochSlot`, Diagnostics/metrics и чистая логика stream inventory/repair выделены. Stream inventory/repair прошёл CI №1043; подключение StreamDebugMetrics прошло CI №1044 на точном кодовом SHA `5c0989db99554c7a3f157aaba175e102c561cde7` (все 9 заданий успешны). Известный пробел producer для `SYSCALLS_BROADCAST` и ограничения stream orchestration сохранены в карте как отдельные функциональные вопросы, а не скрыты статусом структурного переноса. Этот документ не разрешает изменения исходного кода.
>
> Проверенная ветка: `migration/phase-1-foundation`.
> Проверенный `rust-server/src/protocol/protocol.rs` на code commit `5c0989db99554c7a3f157aaba175e102c561cde7`: blob SHA `2b06577e7cb02a81b8bf181b84e69a8facd19cbb`, 5 253 строки. Исторический snapshot PasswordEpoch приведён в §12.4.
> Проверенный `rust-server/src/protocol/replay.rs`: blob SHA `baccdcc7f2fb2c39558db24b77c1d6455d2ef9c4`, 284 строки. Реализация `ReplayState`, восемь связанных unit tests и helper `ReplayReference` находятся в этом модуле.
> Проверенный `rust-server/src/protocol/password_epoch.rs`: blob SHA `8dd5d051f626e5d011493ea7aa13f3f6fcf691a9`, 159 строк. Здесь находятся `PasswordEpochDecision`, `PasswordEpochSlot`, `PasswordEpochState` и четыре связанных unit tests.
> Проверенный `rust-server/src/main.rs`: blob SHA `68a5e48cbb3193e15f5054bca28dbed85b23e0a5`, 1 775 строк.
> Текущие файлы извлечённого Diagnostics/metrics на том же HEAD:
> - `rust-server/src/protocol/diagnostics/mod.rs`: `f597d205892cc4634052553637a1eb372dcb66a0`, 11 строк.
> - `rust-server/src/protocol/diagnostics/common.rs`: `cd74bb61b7d6ec7a860e7b128f0d525970cf7ae4`, 95 строк (включая перенесённый unit test reader-а).
> - `rust-server/src/protocol/diagnostics/dpi.rs`: `0081ec20a1329b47a4b69c859b0bc28fecdcec82`, 317 строк.
> - `rust-server/src/protocol/diagnostics/syscalls.rs`: `a43151b9412a808ba5414347321c42f99e23db34`, 151 строка.
> - `rust-server/src/protocol/metrics.rs`: `b78dbedeb0b96e0a39c5eb49161bb2b941b862ca`, 36 строк.
> - `rust-server/src/protocol/stream.rs`: `9097f63cdc682a162ba853979ac31845ce0ed852`, 260 строк; содержит `StreamIdentity`, `StreamInventory`, `StreamRepairRound`, stream payload encoder и шесть профильных unit tests.
> - Внешний потребитель метрик/DPI: `rust-server/src/web_panel/monitoring.rs`: `a6f8cf2070095f92cb8c863b67f31a9d7970ad4c`, 540 строк; добавлены stream-debug GET/toggle/reset handlers.
> - `rust-server/src/web_panel.rs`: `683c0c50697807180a83ec1ee1561a3bb16d4f1a`, 1 029 строк; stream-debug routes находятся в protected router.
> - `rust-server/src/web_panel/assets/panel.html`: `84de30b9534041838c00194fff246a4365df3a8a`, 5 357 строк; добавлен интерфейс и polling stream-debug.
> - `rust-server/Cargo.toml`: `a5e8a1de2bd2543776171af4041b9b54c84a5487`, 69 строк; default feature `stream-debug`.
> - `rust-server/src/main.rs` запускает оба listener и использует `DpiFrame`; SHA указан выше.
> Проверенные внешние зависимости ядра:
> - `rust-server/src/dataplane/dataplane.rs`: `4a058710c07a2f41ca1a6ee8a0fc415279a1efdb`, 500 строк.
> - `rust-server/src/tun/tun_device.rs`: `35989a79f1dfe2476a897f5045f1a63535269c69`, 919 строк.
> - `rust-server/src/transport/tokio_io.rs`: `02728b1ec6b6e902d8d3e0c68077facf4dd3a5ac`, 1 691 строка.
> - `shared/wire_protocol.rs`: `2ac9ed2474995531fe6b3ec6a3bd68e09a5916e8`, 438 строк.
> - `shared/dtls.rs`: `407915f519923b70473d48a936c663b98109f222`, 2 790 строк.
> - `rust-server/src/packet/packet.rs`: `808a6b6491d90bd75d9772bc233cba54dbdce934`, 339 строк.
>
> Все диапазоны ниже относятся к указанным SHA. После любого изменения исходного файла номера строк и выводы необходимо перепроверять.

## 1. Назначение и границы

`protocol.rs` — не один однородный модуль. Он совмещает:

1. Диагностические TCP-серверы, DPI и syscall frames.
2. Метрики и глобальные счётчики dataplane/crypto.
3. Типы публичных сессий, credentials и password epochs.
4. RTP/SRTP replay/output state и hot-session state.
5. Инвентаризацию и восстановление клиентских потоков.
6. Контракты команд control plane ↔ dataplane.
7. Создание и жизненный цикл dataplane runtime.
8. UDP, DTLS, legacy RTP, ingress и downlink.
9. Обработку GETCONF, GETWORKERS и DISCONNECT: GETCONF проверяет credentials и допускает сессию по актуальной password epoch; GETWORKERS использует результат проверки credentials только для определения worker limit и не отклоняет запрос при ошибке проверки; DISCONNECT проверяет привязку requester к паролю и актуальной эпохе, но отдельно не проверяет деактивацию и срок действия клиентского пароля.
10. Обслуживание сессий, паролей, traffic counters и памяти.
11. Встроенные тесты.

Ключевой риск декомпозиции: типы и функции одного тематического блока могут иметь владельцев в другой плоскости исполнения. Разделять файл только по диапазонам или названиям функций нельзя.

## 2. Проверенная архитектура выполнения

Последовательность запуска по `main.rs`:

```text
main.rs / App
  ├─ run_dpi_server() [Tokio task]
  ├─ run_syscalls_server(App) [Tokio task]
  ├─ protocol::start(App)
  │    ├─ build_credentials(App)
  │    ├─ publish credential/epoch snapshots
  │    ├─ dataplane::spawn(config, engine_factory)
  │    │    └─ отдельный поток shod-dataplane
  │    │         └─ Tokio current_thread runtime
  │    │              └─ ProtocolEngine
  │    │                   ├─ on_udp -> DTLS / existing session / unknown legacy
  │    │                   ├─ on_tun -> tunnel route -> downlink
  │    │                   ├─ on_command -> ProtocolCommand
  │    │                   └─ on_tick -> expiry / stream reconcile / compaction
  │    └─ control_loop(App, ControlEvent receiver) [Tokio task]
  │         ├─ session lifecycle -> App.sessions
  │         ├─ Payload -> GETCONF / GETWORKERS / DISCONNECT
  │         ├─ IngressBeforeTunnel -> ensure_control_tunnel -> InjectTun
  │         ├─ StreamRepair -> log
  │         └─ IoCounters -> log
  ├─ session_janitor(App)
  ├─ password_janitor(App)
  └─ password_epoch_sweeper(App)
```

**Dataplane** выполняет синхронные callbacks `DataplaneLogic` и владеет изменяемым состоянием `ProtocolEngine`. Он работает в отдельном потоке с Tokio runtime `current_thread`; callbacks `on_udp`, `on_tun`, `on_command` и `on_tick` вызываются синхронно внутри dataplane. Эти callbacks не выполняют async DB-операции.

**Control plane** — отдельная Tokio-задача `control_loop`. Она работает с `App`, DB и публичными `Session`; обработчики `Payload` выполняют управляющие операции и взаимодействуют с dataplane через команды. Проверки credentials различаются по типу запроса: `GETCONF` проверяет credentials и условия допуска по актуальной password epoch; `GETWORKERS` использует результат проверки для определения worker limit, но не отклоняет запрос при ошибке проверки; `DISCONNECT` проверяет привязку requester к паролю и актуальной эпохе, но отдельно не проверяет деактивацию и срок действия клиентского пароля.

Обработчики `Payload` и `IngressBeforeTunnel` запускаются через `tokio::spawn` с общим semaphore limit `CONTROL_TASK_CAPACITY = 128`. Ожидание свободного permit происходит непосредственно в цикле чтения `ControlEvent`. Поэтому при исчерпании всех 128 разрешений цикл перестаёт извлекать события из очереди, включая события жизненного цикла сессий (`SessionCreated` и `SessionClosed`); это создаёт head-of-line blocking для control plane.

Связь между плоскостями асинхронная:
- dataplane → control plane: bounded `mpsc::Sender<ControlEvent>`;
- control plane → dataplane: `DataplaneHandle::try_send(ProtocolCommand)`.

Команды могут не попасть в очередь, если dataplane остановлен или очередь заполнена. Это часть поведения, а не деталь реализации.
## 3. Состояние и владение

| Состояние | Фактический владелец | Синхронизация | Риск при переносе |
|---|---|---|---|
| Hot sessions | `ProtocolEngine.sessions: Slab<HotSession>` | Один dataplane execution context, mutable callbacks | Согласованность всех индексов и маршрутов |
| Endpoint index | `ProtocolEngine.by_peer` | Dataplane-owned | Устаревший slot/endpoint |
| Session ID index | `ProtocolEngine.by_id` | Dataplane-owned | Согласованность с insert/remove |
| Tunnel routes | `ProtocolEngine.routes` | Dataplane-owned | Замена endpoint по `registration_id` или `worker_id`; fallback при удалении; обновление slot после compaction; при невалидном новом IP `activate_tunnel()` снимает старый маршрут, но оставляет прежние `tunnel_ip`/`registration_id` в сессии |
| DTLS state | `dtls_handshakes`, `dtls_negotiated` | Dataplane-owned maps | Разные 10-секундные TTL: handshake timestamp обновляется входящими DTLS-пакетами (idle TTL), negotiated timestamp после создания не обновляется (TTL от вставки); каждая map ограничена 1 024 ключами с вытеснением записи с минимальным timestamp; negotiated fallback может занимать два ключа (`peer + local_ip` и `peer + None`) |
| Replay/output state | `HotSession.replay`, `HotSession.output` (`ReplayState`, `OutState`) | Состояние dataplane для каждой сессии | Входящее окно защиты от повторов: 16 384 позиции по 16-битному sequence с циклическим переходом `u16`. В однозначно различимой половине пространства sequence дубликаты и пакеты, отстающие на 16 384 позиции или более, отклоняются. Но старый пакет, отстоящий более чем на 32 768 позиций, арифметика `u16` может ошибочно трактовать как движение вперёд и принять после очистки соответствующих bitmap-битов; без ROC/расширенного индекса возраст такого пакета неразличим. После полного цикла в 65 536 значений тот же sequence также может быть принят снова (см. §9.3). Исходящее состояние: случайные начальные SSRC, sequence, timestamp и transport sequence; RTP timestamp вычисляется по прошедшему времени (PT 111: шаг 20 мс / 960 ticks; для других payload type — настроенная частота clock rate); sequence и transport counters увеличиваются при построении пакета до окончательной проверки длины выходного буфера |
| Stream repair/inventory | `ProtocolEngine.stream_inventory: HashMap<StreamIdentity, StreamInventory>`, `stream_repairs: HashMap<StreamIdentity, StreamRepairRound>`, временные `stream_actions` и scratch buffers | Dataplane-owned; пересборка и reconcile выполняются в `on_tick` | Ключ изоляции — точная тройка password + generation_id + session_salt. В inventory учитываются только зарегистрированные сессии с `desired_count` от 1 до 100 и допустимым `worker_id`; desired count берётся у сессии с наибольшим ID, carrier list ограничен 3 сессиями. Rebuild выполняется при dirty-флаге или resync через 60 s; reconcile — каждые 3 s. Repair начинается после grace 30 s, повторяется/эскалирует не чаще раза в 60 s; sequence меняется при изменении набора missing workers и при эскалации. После восстановления отправляется ALIVE дважды с интервалом 10 s. Активные orphan rounds удаляются после 60 s отсутствия identity; неактивные orphan rounds этим TTL не удаляются и могут оставаться в `stream_repairs` неограниченно (см. §9.12). `UpdateDesiredStreams` обновляет desired count, но не выставляет dirty-флаг, поэтому inventory может не увидеть новое значение до периодического 60-секундного resync; создание/удаление сессии, активация tunnel, обновление epoch и compaction выставляют dirty-флаг |
| Public sessions | `App.sessions: DashMap<u64, Arc<Session>>`; `Session` содержит immutable `id/address/password/created_at/is_srtp`, atomics `generation_id`, `worker_id`, `desired_stream_count`, `last_seen`, counters, `handshake_done`, `has_tunnel`, mutex-поля `session_salt` и `tunnel_ip`, `StreamDebugMetrics`, `CancellationToken` | Control plane владеет реестром; dataplane создаёт публичный `Arc<Session>` внутри `HotSessionCold` и публикует его событиями `SessionCreated`/`SessionClosed` через bounded `mpsc` (capacity 1 024); control loop вставляет/удаляет записи. Поля epoch/tunnel/counters могут обновляться напрямую из dataplane или control handlers | Это отдельная проекция `ProtocolEngine.sessions`, а не единый атомарный реестр. Отправка событий использует `try_send`, поэтому при заполненной очереди события создания/закрытия могут теряться. При `SessionCreated` существующая запись с тем же ID удаляется и её token отменяется; вставка выполняется только при лимите `MAX_ACTIVE_SESSIONS + 256`. При закрытии удаление условно по ID. Janitor раз в 5 s удаляет stale public sessions (setup idle 30 s, authenticated 2 min) и при переполнении сначала вытесняет setup-сессии без активного tunnel (`has_tunnel == false`); он также отправляет `DropSession`, но ошибки enqueue игнорируются. `last_seen` обновляется при публикации dataplane counters, не каждым входящим пакетом напрямую. `cancel_token` отменяется при удалении/очистке, но отмена и удаление public entry не гарантируют синхронное удаление hot session. `password` остаётся неизменным, тогда как `generation_id` и `session_salt` обновляются отдельно; traffic accounting читает public password |
| Password epochs | Control plane: `App.password_epochs: DashMap<String, Arc<PasswordEpochSlot>>` хранит `PasswordEpochState { generation_id, session_salt }`; dataplane: отдельная `ProtocolEngine.epochs: HashMap<String, EpochValue>` хранит только `last_seen_ms` | Control-plane slot: per-password Tokio Mutex и `AtomicU64 last_used_ms`; dataplane map принадлежит engine и обновляется `SetAuthoritativeEpoch` | Это два разных представления, а не одна общая таблица. `lock_password_epoch()` создаёт slot при необходимости, сериализует изменения одного пароля и после ожидания mutex проверяет, что slot всё ещё текущий. Control-plane sweeper работает каждые 5 min и удаляет slot после 1 h idle только при отсутствии public `Session` с этим паролем. Dataplane sweep также выполняется каждые 5 min; его запись сохраняется, пока есть hot session с паролем, иначе истекает через 1 h idle. `UpdateEpoch` меняет identity конкретной hot session, а `SetAuthoritativeEpoch` отдельно удаляет сессии, отставшие от новой эпохи, и обновляет dataplane epoch map/snapshot |
| Derived credentials cache | `App.derived_keys: DashMap<String, [u8; 32]>` | Control-plane cache; ключ — исходный пароль, значение — результат `derive_wrap_key()` | `build_credentials()` читает `main_password` и все непустые пароли из DB, удаляет cache entries, отсутствующие в этом наборе, и использует оставшиеся ключи либо вычисляет и сохраняет недостающие. Кэш содержит только 32-байтовый wrap key: при каждом rebuild заново создаются AES/HMAC contexts и производные DTLS-SRTP keys. `refresh_credentials()` строит новый `CredentialSet`, сначала публикует его в `CREDENTIALS_SNAPSHOT`, затем отправляет `ReplaceCredentials` в dataplane; при обработке команды dataplane удаляет hot sessions с паролями, отсутствующими в новом наборе, и заменяет свой `CredentialSet`. Поэтому публикация snapshot и применение команды не являются одной атомарной операцией, а ошибка enqueue может оставить работающий dataplane со старым набором. Password janitor отдельно удаляет истёкший пароль из DB и `derived_keys`, затем обновляет credentials; остальные устаревшие cache entries удаляются при следующем `build_credentials()` |
| Credential/epoch snapshots | Два независимых process-wide статических snapshot: `CREDENTIALS_SNAPSHOT: OnceLock<Mutex<Arc<CredentialSet>>>` и `EPOCHS_SNAPSHOT: OnceLock<Mutex<HashMap<String, EpochValue>>>` | Каждый snapshot отдельно защищён `std::sync::Mutex`; чтение/запись выполняются синхронно через `lock_unpoison()` | Это не единый атомарный снимок: `latest_engine_state()` независимо клонирует credentials и epochs, поэтому при параллельной публикации теоретически может получить значения из разных моментов времени. `start()` публикует начальный `CredentialSet` и пустую epoch map до создания dataplane factory. `refresh_credentials()` обновляет только credentials snapshot до отправки `ReplaceCredentials`; dataplane обновляет epoch snapshot после изменения/очистки `ProtocolEngine.epochs` (`SetAuthoritativeEpoch` и sweep при удалении записей). Factory читает оба snapshot и передаёт их в новый `ProtocolEngine`. Snapshot глобальны для процесса, не принадлежат `App`; `OnceLock` инициализируется один раз, последующие публикации заменяют содержимое mutex. При неудаче отправки `ReplaceCredentials` опубликованный credentials snapshot уже может опережать активный engine |
| Database | `App.db: tokio::sync::RwLock<Database>` | Единый Tokio `RwLock`; доступ из `protocol.rs` проходит через `db_read()` / `db_write()`, которые оборачивают только ожидание получения read/write guard в `tokio::time::timeout(DB_LOCK_TIMEOUT = 5 s)` | Тайм-аут не ограничивает время удержания guard. В большинстве проверенных участков guard ограничен лексической областью и освобождается до последующих async-операций; `flush_traffic()` явно освобождает write guard до `submit_traffic()`, а `DISCONNECT` — read guard до обхода сессий и отправки команды. Исключение: `handle_getworkers()` держит read guard до конца функции, включая вызов `writer.write(...).await`. Но `ControlWriter::write()` не выполняет сетевую запись: он синхронно вызывает `command()` → `DataplaneHandle::try_send(ProtocolCommand::SendPlain)`, то есть только ставит ответ в bounded dataplane queue. Вызов async-обёртки здесь не содержит внутреннего `.await` и не ожидает фактической отправки UDP-пакета. Поэтому утверждение об удержании DB lock на время сетевой записи было неверным; lock удерживается лишь до завершения enqueue и возврата из handler. Это всё ещё лишнее время удержания read guard, но не network-I/O wait. В `GETCONF` write guard удерживается внутри отдельного блока, без `.await` до его освобождения; preliminary read guard также ограничен блоком до дальнейших async-вызовов. Следовательно, здесь подтверждено удержание read guard до enqueue ответа, но не через сетевой await и не на время фактической отправки UDP. Само по себе это не доказывает существенную задержку writer или deadlock; порядок блокировок требует отдельного анализа по всем путям, доказанного deadlock не установлено. |
| DPI ring | Process-wide `DPI_RING: LazyLock<std::sync::RwLock<VecDeque<DpiFrame>>>` (максимум 100 кадров) и отдельный `DPI_BROADCAST: LazyLock<tokio::sync::broadcast::Sender<DpiFrame>>` (capacity 64) | Кольцо использует blocking `std::sync::RwLock`; dataplane пишет через `try_write()` без ожидания, диагностический клиент читает через `try_read()`. Потоковая доставка не использует lock кольца, а идёт через Tokio broadcast | `ProtocolEngine.dpi_enabled` обновляется на dataplane tick из `DPI_BROADCAST.receiver_count() != 0` только при feature `diagnostics`; без feature сбор DPI выключен. `should_record_dpi()` дополнительно ограничивает выборку: control-пакеты записываются не чаще одного раза за 200 ms, обычный payload — один из 512 пакетов и также с интервалом 200 ms. При конфликте `try_write()` кадр теряется; при конфликте `try_read()` запрос истории получает пустой список. Кольцо вытесняет самый старый кадр при достижении 100. Broadcast имеет отдельную ёмкость 64; медленный подписчик может получить `Lagged`, который сервер пропускает. `run_dpi_server()` слушает только `127.0.0.1:46003`, допускает до 8 клиентов; handshake timeout — 3 s, write timeout — 5 s, lease потокового клиента — 5 min. Потоковый клиент после отключения последнего receiver очищает кольцо и вызывает `shrink_to_fit()` под blocking write lock; одноразовый `GET_DPI:n` читает историю через `try_read()` и возвращается до этого cleanup-пути. Важно для security review: `DpiFrame` сериализуется целиком и содержит исходные `password` и `salt` в отдельных полях; маскирование пароля в `detail` для `GETCONF` не удаляет эти значения из полей кадра. `record_dpi()` также публикует кадр в broadcast после попытки записи в кольцо, независимо от результата `try_write()` |
| Broadcast/metrics | Process-wide `SYSCALLS_BROADCAST: LazyLock<broadcast::Sender<SyscallsFrame>>` (capacity 16), `GLOBAL_IO_COUNTERS: LazyLock<std::sync::RwLock<IoCounters>>`, atomics `CRYPTO_OPS_COUNTER`, `ACTIVE_SESSIONS_GAUGE`, `HOT_SESSION_CAPACITY_GAUGE`, `ENGINE_EPOCHS_GAUGE`, `STREAM_REPAIRS_GAUGE`, `STREAM_INVENTORY_GAUGE`, `SYSCALLS_CLIENTS` | Tokio broadcast для syscalls stream; blocking `std::sync::RwLock` для последнего `IoCounters`; атомики с `Relaxed` для счётчиков/гейджей и `AcqRel`/`Acquire` для числа syscalls-клиентов | `SyscallsFrame` описывает CPU/thread, UDP/TUN, syscall, crypto и session metrics. `serve_syscalls_client()` подписывается на broadcast, сериализует кадры, пропускает `Lagged`; lease — 5 min, максимум 8 клиентов, handshake timeout — 3 s, write timeout — 5 s. В проверенных `protocol.rs`, `transport/tokio_io.rs`, `dataplane.rs` и `main.rs` найден consumer `SYSCALLS_BROADCAST`, но не найдено создание/публикация `SyscallsFrame` или вызов `SYSCALLS_BROADCAST.send()`; текущий producer этого потока не подтверждён, поэтому нельзя считать syscalls stream реально снабжаемым данными. `SYSCALLS_CLIENTS` увеличивается RAII-guard только после handshake и feature-check; на dataplane tick этот счётчик включает `syscalls_enabled` и `io_metrics_enabled`, а без feature `diagnostics` оба флага принудительно false. `CRYPTO_OPS_COUNTER` увеличивается через `record_crypto_op()` только при `diagnostics` и включённом флаге; само объявление помечено `allow(dead_code)`. `ACTIVE_SESSIONS_GAUGE` меняется add/sub при создании/удалении HotSession; `HOT_SESSION_CAPACITY_GAUGE` использует `fetch_max`, то есть это high-water mark, а не текущая capacity. Epoch/repair/inventory gauges перезаписываются из размеров соответствующих структур через `publish_memory_gauges()` при создании engine, compaction, reconcile и epoch sweep. `on_io_counters()` заменяет `GLOBAL_IO_COUNTERS` целиком на последний snapshot; `ControlEvent::IoCounters` отправляется только если изменились cumulative error/drop/ENOBUFS counters. Не все значения являются самостоятельными живыми метриками: для корректной декомпозиции нужно сохранить различие между event snapshot, high-water mark, текущими gauges и feature-gated counters; atomics используют `Relaxed`, поэтому они не задают межполевая согласованность снимка |

### 3.1. Два представления сессии

- `Session` — публичная проекция в `App.sessions`: `id`, `address`, `password`, `created_at` и `is_srtp` — обычные неизменяемые поля; `generation_id`, `worker_id`, `desired_stream_count`, `last_seen`, traffic counters и флаги — atomics; `session_salt` и `tunnel_ip` — отдельные `std::sync::Mutex`; `stream_debug` и `cancel_token` — самостоятельные объекты. Это не владелец dataplane crypto/session state.
- `HotSession` — dataplane-owned запись в `Slab`: peer/local endpoint, AES/HMAC contexts для входящего и исходящего трафика, `OutState`, `ReplayState`, tunnel/route registration, worker/stream параметры, timestamps и traffic accounting. Вложенный `HotSessionCold` содержит изменяемые `password`, `generation_id`, `session_salt`, исходные `key`/`out_key` и `Arc<Session>`.
- `HotSession::legacy()` создаёт `Arc<Session>` одновременно с `HotSession`; `publish_created_session()` передаёт этот Arc в control plane через `try_send(SessionCreated)`. Событие может быть потеряно при заполненной очереди. Dataplane сохраняет собственную запись независимо от наличия публичной записи в `App.sessions`.
- Некоторые значения дублируются между представлениями, но обновляются разными операциями: `activate_tunnel()` сначала меняет dataplane tunnel/route state, затем публичные `tunnel_ip`, `worker_id`, `desired_stream_count`, `has_tunnel`; `update_epoch()` меняет `HotSessionCold.password/generation_id/session_salt` и публичные `generation_id/session_salt`, но не публичный `Session.password`. Поэтому после cross-password epoch update публичный password может расходиться с dataplane password. `update_epoch()` также не пересоздаёт `HotSession` AES/HMAC contexts или `key`/`out_key`.
- Traffic totals накапливаются в `HotSession`; `publish_counters()` переносит только непереданные дельты в публичные и глобальные atomics и обновляет `last_seen`. Публикация выполняется на maintenance tick и при удалении сессии, а не обязательно на каждый пакет. При удалении dataplane снимает route, сбрасывает публичный `has_tunnel`, отменяет `cancel_token` и отправляет `SessionClosed` через `try_send`.

Это связанные, но неэквивалентные проекции с разными владельцами и разными моментами публикации. Их нельзя объединять или считать атомарно согласованными; при декомпозиции нужно явно сохранить дублирование, порядок обновления, возможную потерю событий и расхождение immutable public `password` с изменяемым dataplane password.

### 3.2. Жизненный цикл ProtocolRuntime

Подтверждённый код `protocol.rs` и `dataplane/dataplane.rs`:

1. `start()` сначала строит credentials из DB; если это не удаётся, runtime не запускается. Затем публикует credential snapshot и пустой epoch snapshot, создаёт bounded `ControlEvent` channel и engine factory.
2. Engine factory при каждом вызове независимо читает последние credential/epoch snapshots через `latest_engine_state()` и создаёт новый `ProtocolEngine`. Это важно не только при первом запуске: та же factory используется при автоматическом перезапуске dataplane после сбоя.
3. `dataplane::spawn()` создаёт отдельный поток `shod-dataplane` с Tokio `current_thread` runtime и ждёт startup handshake. Первый `run_dataplane()` сообщает об успешном старте только после успешного создания `TokioIo`; ошибка первого старта возвращается из `spawn()` и не проходит через цикл автоматического restart.
4. После успешного старта `start()` получает status receiver, сохраняет handle в `App.dataplane` через `OnceLock::set()`, запускает `control_loop` отдельной Tokio task и возвращает `ProtocolRuntime`.
5. Если `App.dataplane.set()` завершается ошибкой после успешного `spawn()`, локальный `DataplaneRuntime` выходит из области видимости. У `DataplaneRuntime` нет `Drop`, который останавливал бы поток; потеря `JoinHandle` отсоединяет поток. Это реальный failure-path повторной инициализации, хотя штатный путь предполагает один запуск.
6. После первого успешного старта ошибка или panic dataplane приводит к повторному созданию `ProtocolEngine` через factory. Backoff начинается с 1 s, удваивается до 30 s; если предыдущая попытка проработала не менее 60 s, backoff сбрасывается к 1 s. Завершение по штатному shutdown не перезапускается. `status` watch receiver получает итоговое состояние потока при его окончательном выходе, а не каждое промежуточное состояние рестарта.

`ProtocolRuntime::shutdown()` сначала abort-ит `control_task`, ожидает его не более 500 ms, игнорируя результат ожидания, затем вызывает `DataplaneRuntime::shutdown()`. Тот выставляет shutdown flag, отменяет cancellation token и пытается поставить `RuntimeCommand::Shutdown` в очередь; заполненная/закрытая очередь не превращает этот вызов в ошибку. Dataplane выходит из event loop по cancellation token/flag и выполняет ограниченный финальный flush UDP/TUN.

`DataplaneRuntime::shutdown()` ждёт завершения потока не более 1 s. Если поток не завершился, пишет `[DATAPLANE] shutdown timed out`, но возвращает `Ok(())`; `JoinHandle` при этом отбрасывается, то есть поток остаётся detached. Ошибку panic/join он возвращает только если поток успел завершиться и `join()` вызван. Поэтому успешный `ProtocolRuntime::shutdown()` не гарантирует, что dataplane thread действительно завершился.

Snapshots статические и живут дольше одного `ProtocolRuntime`. Engine factory получает их при каждом создании экземпляра движка, включая автоматические рестарты; перенос snapshots в обычное поле runtime изменит контракт восстановления.

## 4. Карта подсистем и точные диапазоны

Диапазоны ниже — навигационные границы, не автоматические границы будущих файлов.

| Строки | Содержимое | Примечание |
|---|---|---|
| 1–76 | Imports, константы и начальные настройки | Импорты и compile-time настройки |
| 77–289 | DPI frame/ring/broadcast, sampling, форматирование и запись packet capture; `pad_tunconf` | `pad_tunconf` — протокольный helper, не самостоятельная диагностика; здесь же `epoch_snapshot_len` |
| 290–442 | DPI TCP listener, client lifecycle и request/response helpers | Диагностический listener и его клиенты |
| 443–505 | `ThreadCpuFrame`, `SyscallsFrame` и `SYSCALLS_BROADCAST` | Типы и канал syscall diagnostics; producer в проверенном scope не найден (см. §9.2) |
| 506–531 | Global IO/crypto/session/stream metrics и счётчик syscall clients | Shared metrics; обновляются разными участками engine/control path |
| 532–608 | Syscall diagnostics server/client lifecycle | Диагностический listener |
| 609–669 | Password epoch primitives, `CredentialAccess` и `SessionEpochIdentity` | Общие auth/epoch-типы; не единый изолированный блок |
| 670–752 | `StreamDebugMetrics` и `StreamDebugSnapshot` | API/хранилище debug metrics; включающий и внешний читающий потребитель в проверенном Rust scope не найден (см. §9.13) |
| 753–887 | Public `Session`, `Credential`/`CredentialSet`, `EpochValue`, `EndpointKey` и endpoint/packet helpers | Несколько контрактов control plane и dataplane в одном диапазоне |
| 888–937 | RTP output state (`OutState`) | Внутренние dataplane primitives |
| 938–939 | Объявление `mod replay` и re-export `ReplayState` | Реализация находится в отдельном `protocol/replay.rs` |
| 940–941 | Разделитель модулей | — |
| 942–1156 | `HotDebug`, `HotSessionCold`, `HotSession` и counter publication | Центральное dataplane session state; часть debug-кода feature-gated |
| 1157–1322 | Decoded packet/range helpers, reconnect action, stream identity/inventory и repair round | Используются packet/stream handling |
| 1323–1405 | `ProtocolCommand` и `ControlEvent` | `ProtocolCommand` — pub(crate); `ControlEvent` — private |
| 1406–1431 | `ProtocolRuntime` и shutdown | Публичный runtime contract |
| 1432–1461 | Credential/epoch snapshots и `latest_engine_state` | Два независимых process-wide snapshot |
| 1462–1509 | `start` и `refresh_credentials` | Runtime creation, engine factory и публикация credentials |
| 1510–1560 | DNS/TUNCONF helpers и tunnel configuration broadcast | `effective_dns`, `broadcast_tunnel_configuration` |
| 1561–1643 | Password/session drop, restart notice, memory compaction, command helper и DB locks | App/control-plane API |
| 1644–1688 | `build_credentials` | DB → derived key cache → CredentialSet |
| 1689–1756 | `ProtocolEngine` и вспомогательные engine-owned структуры | Объявления состояния engine |
| 1757–2053 | Engine construction, gauges, compaction, session creation/removal и publication | Hot state lifecycle |
| 2054–2473 | Unknown legacy endpoint, DTLS admission/handshake и flight handling | Ingress/auth/crypto boundary |
| 2474–2751 | Existing-session decrypt/replay/control parsing и uplink ingress | Hot packet path |
| 2752–3117 | Tunnel activation, epoch update, downlink send, stream control/reconcile, epoch sweep и TUN routing | Route/worker lifecycle |
| 3118–3452 | `DataplaneLogic` implementation | UDP/TUN/command/tick callbacks и IO counter handling |
| 3453–3941 | Time, AES/HMAC, RTP/SRTP, wrapping, parsers и classifiers | Wire/crypto helpers |
| 3942–3959 | `getconf_reconnect_action_hot` | Helper находится на границе предыдущего блока; не переносить по диапазону без AST |
| 3960–4184 | Control event loop и event dispatch | Control plane |
| 4185–4263 | GETWORKERS | Control plane |
| 4264–4566 | Credential/routing resolution, epoch locks, session purge/log helpers | Auth and lifecycle |
| 4567–5030 | GETCONF authorization/admission/config response | Самый связный control flow |
| 5031–5084 | Control tunnel setup и disconnect authorization helper | Control plane |
| 5085–5152 | Public disconnect handler | Control plane API |
| 5153–5187 | Traffic flush | Maintenance/accounting |
| 5188–5325 | Monotonic time, janitors, public/password session cleanup | Maintenance |
| 5326–6334 | Unit tests | Весь остаток файла, включая конец |

Примечание: границы 3942–3959 и некоторые соседние строки могут содержать продолжение функций предыдущего/следующего раздела. Разделение выполнять по AST/символам, не по срезам строк.

## 5. Call graph основных сценариев

### 5.1. Запуск и пересоздание engine

`main.rs → protocol::start → build_credentials → publish snapshots → dataplane::spawn(engine_factory)`.

До `protocol::start` в `main.rs` запускаются отдельные Tokio tasks для `run_dpi_server` и `run_syscalls_server` (а также auto-restart loop). `start()` строит credentials, публикует начальные snapshots, создаёт dataplane через factory, сохраняющую `control_tx`, и только после успешного `App.dataplane.set()` запускает `control_loop`. Factory повторно читает `latest_engine_state()` при каждом создании `ProtocolEngine`.

Внешний порядок `main.rs`: после `protocol::start` запускаются `session_janitor`, `password_janitor`, `password_epoch_sweeper`, CPU monitor и локальный proxy monitor. При shutdown сначала останавливается web task и вызывается `protocol_runtime.shutdown()`, затем выполняется proxy cleanup, `flush_traffic`, финальное сохранение DB и `drop_all_sessions`. Диагностические listener tasks и фоновые janitor/monitor tasks явно не отменяются отдельными handles в этом участке; их завершение связано с завершением Tokio runtime.

### 5.2. Входящий UDP

`DataplaneLogic::on_udp`:
1. DTLS marker → `handle_dtls`.
2. Иначе поиск endpoint в `by_peer` → `handle_existing`.
3. При наличии local IP выполняется fallback lookup endpoint без local IP.
4. Если сессия не найдена → `handle_unknown_legacy`.

DTLS и legacy пути создают/обновляют hot/public session state и используют engine-owned индексы. Их нельзя разделять до описания общей операции admission и rollback при ошибке.

### 5.3. Существующая сессия и ingress

`handle_existing` выполняет расшифрование/проверки identity и replay, обрабатывает управляющие payload либо передаёт IP пакет в `write_ingress_packet`.

- Control payload публикуется через `ControlEvent::Payload`.
- Пакет до активации tunnel публикуется через `IngressBeforeTunnel`.
- Control plane подготавливает tunnel через `ensure_control_tunnel`, затем отправляет `ProtocolCommand::InjectTun`.
- Активный ingress проходит проверку назначенного source IP.
- Фрагментация/reassembly использует `crate::wire_protocol`.

Публикация событий использует bounded channel и non-blocking send в dataplane path. При отказе отправки поведение флагов/повторной попытки должно остаться прежним.

### 5.4. Control payloads

`ControlEvent::Payload → control_loop → Semaphore permit → spawned task → process_control_payload_event → process_control_payload`.

Далее три независимые ветви:

- `GETCONF:` → `handle_getconf`: identity parsing, credential access, per-password epoch lock, DB read/write, session purge, IP/routing config, dataplane commands, TUNCONF response.
- `GETWORKERS:` → `handle_getworkers`: password/access resolution, worker limit, обновление desired stream count у public sessions, `UpdateDesiredStreams`, ответ `TUNWORKERS`.
- `DISCONNECT:` → `handle_disconnect`: проверка requester/password/salt, команда удаления сессий и ответ.

Предыдущая версия карты недопустимо подробно разбирала GETCONF, но не описывала две остальные ветви. Для переноса control plane нужны отдельные sequence diagrams и тестовые сценарии для каждой ветви.

### 5.5. GETCONF и блокировки

Подтверждённый порядок в `handle_getconf`:

1. Разбор wire payload и базовые проверки.
2. DB read для предварительной проверки credential/worker limits.
3. Получение per-password epoch mutex через `lock_password_epoch`.
4. Чтение effective DNS.
5. Получение DB write guard.
6. Повторная проверка доступа и лимитов, admission epoch, изменение public Session и очистка старых/заменённых worker sessions.
7. Формирование tunnel/routing response и отправка команд dataplane.
8. Завершение DB write scope и публикация/обновление credentials там, где это предусмотрено кодом.

**Важное уточнение по блокировкам:** в текущем коде `purge_stale_password_sessions` вызывается из блока, где удерживается DB write guard. Эта функция вызывает `log_event`. Следовательно, утверждение «логирование не выполняется при удерживаемом DB guard» неверно. Это не доказывает deadlock само по себе, но создаёт более длинную критическую секцию и должно быть отдельно проверено на lock ordering, latency и re-entrancy. При чисто структурном переносе поведение пока сохраняется; исправление порядка блокировок — отдельное изменение с отдельным разрешением.

Кроме DB guard, в GETCONF удерживается per-password epoch guard на протяжении значительной части сценария. Его область жизни и порядок относительно DB lock — обязательная часть concurrency analysis.

### 5.6. TUN downlink

`on_tun → handle_tun_packet → RouteTable packet lookup → send_down_key → select route/endpoint → send_data_client → wrap_legacy_into`.

Пакеты длиной более 1280 байт разбиваются через `wire_protocol::fragment_packet`. До отправки вычисляется число фрагментов и проверяется per-client headroom; если окна недостаточно, отправка откладывается целиком без отправки первого фрагмента. После успешной проверки фрагменты отправляются последовательно, а downlink accounting обновляется только если отправлены все фрагменты.

### 5.7. Stream repair

`on_tick → reconcile_streams → inventory rebuild → group by StreamIdentity(password, generation, salt) → missing workers → StreamRepairRound → send_stream_control`.

Результат дополнительно публикуется через `control_tx.try_send(ControlEvent::StreamRepair)` для логирования; отказ отправки события игнорируется и не отменяет уже выполненную отправку repair payload. Полная identity — password + generation + salt — нужна для изоляции клиентов/эпох. Reconcile запускается не чаще раза в 3 s; repair grace — 30 s, escalation interval — 60 s, повтор ALIVE — дважды с интервалом 10 s, TTL 60 s применяется только к активным orphan repair rounds; неактивные orphan entries сохраняются из-за условия `!round.active()` в `retain` и могут накапливаться без ограничения (см. §9.12). Inventory resync — 60 s. Эти тайминги и правила изменения sequence являются частью поведения протокола.

## 6. Командные и событийные контракты

### 6.1. `ProtocolCommand` — control → dataplane

Тип объявлен как `pub(crate)` и содержит 12 вариантов:
- `SendPlain`, `BroadcastPlain`
- `ActivateTunnel`, `InjectTun`
- `UpdateEpoch`, `SetAuthoritativeEpoch`
- `DisconnectPassword`
- `ReplaceCredentials`
- `DropSession`, `DropPassword`
- `UpdateDesiredStreams`
- `CompactMemory { completed: oneshot::Sender<bool> }`.

`start()` создаёт `ControlEvent` channel capacity 1024; dataplane command queue — отдельная bounded queue, к которой обращается `command()` через `DataplaneHandle::try_send`. Успешный вызов `command()` означает enqueue, а не исполнение команды. `CompactMemory` дополнительно ждёт oneshot acknowledgement максимум 3 s.

### 6.2. `ControlEvent` — dataplane → control

Тип private:
- `SessionCreated`, `SessionClosed`
- `Payload`
- `IngressBeforeTunnel`
- `StreamRepair`
- `IoCounters`

При переносе сохранять visibility для фактических consumers, обе независимые queue capacity, порядок событий, try_send semantics, ошибки закрытой/заполненной очереди и acknowledgement compaction. ControlEvent channel имеет capacity 1024; control loop дополнительно ограничивает одновременно выполняемые Payload/Ingress задачи semaphore capacity 128. Не заменять non-blocking отправку из dataplane на `.send().await`.

#### Подтверждённая карта ProtocolCommand producer → engine consumer

| Variant | Producer / вызывающий сценарий | Engine-side effect |
|---|---|---|
| SendPlain | broadcast_tunnel_configuration; ControlWriter::write | Находит HotSession по by_id и отправляет control payload через send_plain. |
| BroadcastPlain | notify_panel_restart | Отправляет payload всем HotSession. |
| ActivateTunnel | handle_getconf; ensure_control_tunnel | Регистрирует/заменяет RouteTable endpoint, обновляет HotSession и public tunnel/worker fields. |
| InjectTun | process_ingress_before_tunnel_event | Проверяет source IPv4 against assigned tunnel IP, пишет пакет в TUN и учитывает uplink bytes. |
| UpdateEpoch | handle_getconf | Обновляет cold password/generation/salt у конкретной HotSession и public generation/salt. |
| SetAuthoritativeEpoch | handle_getconf | Удаляет HotSession, отставшие по password/generation/salt; обновляет engine EpochValue и snapshot. |
| DisconnectPassword | handle_disconnect | `on_command` пытается отправить `OK:disconnected` requester через `send_plain`, затем удаляет requester и остальные HotSession с тем же password; успешная отправка UDP не подтверждается. |
| ReplaceCredentials | refresh_credentials | Удаляет HotSession, чьи пароли отсутствуют в новом CredentialSet, затем заменяет Arc snapshot. |
| DropSession | drop_all_sessions, drop_exact_session, purge_stale_password_sessions, purge_replaced_worker_sessions, prune_public_sessions | Удаляет одну HotSession через remove_slot_with_reason. |
| DropPassword | drop_password_sessions | Удаляет все HotSession с точным password. |
| UpdateDesiredStreams | handle_getworkers | Обновляет `desired_stream_count` у HotSession с тем же password и generation, а также соответствующее atomic поле public Session. Не выставляет `stream_inventory_dirty`; inventory может обновиться при 60-секундном resync. |
| CompactMemory | compact_memory | Перестраивает Slab и зависимые индексы/route slots, затем посылает oneshot acknowledgement. |

Все варианты обрабатываются в одном ProtocolEngine::on_command. Producer-side вызовы используют общий command() → DataplaneHandle::try_send; это неблокирующая bounded queue операция. Ошибка queue full/closed возвращается вызывающему коду, но часть callers её игнорирует (см. §9.5). Важно различать producer wrapper, command queue и фактический on_command consumer: успешный try_send означает только enqueue, не исполнение.

#### Подтверждённая карта ControlEvent producer → control_loop consumer

| Variant | Producer | Consumer effect |
|---|---|---|
| SessionCreated | publish_created_session | control_loop вставляет Arc<Session> в App.sessions после prune/limit checks. |
| Payload | `publish_created_session` (через `place_new_session` при создании HotSession); `handle_existing` для последующих control payloads | `control_loop` ждёт semaphore permit, запускает отдельную task; task повторно ищет public Session по ID и вызывает handler, если запись ещё существует. |
| SessionClosed | remove_slot_with_reason | control_loop удаляет App.sessions по session_id и отменяет Session token. |
| IngressBeforeTunnel | handle_existing | control_loop запускает отдельную task для pre-tunnel ingress; handler затем ставит InjectTun command. |
| StreamRepair | reconcile_streams | control_loop пишет WARN log с password tag, generation, missing workers and carrier counts. |
| IoCounters | ProtocolEngine::on_io_counters | control_loop сравнивает счётчики ошибок/drops и пишет WARN log при росте. |

ControlEvent отправляются через один bounded mpsc sender capacity 1024 методом `try_send`; все перечисленные producer-side вызовы игнорируют ошибку отправки. `SessionCreated` и первоначальный `Payload` отправляются двумя независимыми `try_send` в этом порядке: при заполнении/закрытии очереди возможна доставка только одного из них. `SessionClosed` также может потеряться, оставив public Session до janitor/prune. При reconnect replacement события закрытия/создания/payload не образуют транзакцию и могут быть частично потеряны.

`Payload` и `IngressBeforeTunnel` после dequeue ожидают permit semaphore capacity 128 прямо в control loop, затем запускаются отдельными Tokio tasks; поэтому насыщение semaphore останавливает дальнейший dequeue всех типов ControlEvent (head-of-line blocking). После запуска задачи обработка не сериализована по `session_id`; она повторно ищет текущую public Session по ID, поэтому событие может обработать уже обновлённую запись или не найти её. Control loop не подтверждает dataplane, что event успешно применён к `App.sessions`. События не содержат engine generation; см. §9.6–9.9.

## 7. Диагностика и метрики: границы и реальные зависимости

Перенос исходного диапазона 77–608 одним блоком как изолированной диагностики неверен: в нём смешаны packet-path hooks, хранилища/серверы диагностики, глобальные счётчики и helper конфигурационного протокола.

Подтверждённые связи в текущем source snapshot:

- `pad_tunconf` — простой форматирующий helper, возвращающий `base.to_owned()`, вызываемый при формировании TUNCONF; это не диагностический API и не самостоятельная подсистема.
- DPI capture вызывается из входящего packet path и из успешных outbound send paths. `should_record_dpi` ограничивает выборку (control packets — с временным интервалом; обычный payload — 1 из 512 и тот же минимальный интервал) и в сборке без `diagnostics` всегда возвращает false. Включение `dpi_enabled` в engine также выполняется только при feature `diagnostics` и зависит от наличия broadcast receivers.
- `record_dpi` независимо пытается записать кадр в `DPI_RING` через `try_write` и отправляет его в `DPI_BROADCAST` даже если запись в ring не удалась. Ring ограничен 100 кадрами; broadcast capacity — 64. Чтение ring выполняют TCP DPI server и web-panel endpoint `api_diagnostics_dpi`; web-panel также читает его длину для stats. Следовательно, DPI storage имеет как packet-path producer, так и внешние consumers, и его нельзя переносить только вместе с TCP listener.
- `run_dpi_server` доступен только при feature `diagnostics`; слушает loopback `127.0.0.1:46003`. Web-panel DPI endpoint читает ring напрямую и является отдельным consumer.
- `GLOBAL_IO_COUNTERS` обновляется из `ProtocolEngine::on_io_counters`; web-panel `stats` читает snapshot для UDP/TUN статистики. Это общий контракт между dataplane и web-panel, а не локальная деталь diagnostics server.
- `ACTIVE_SESSIONS_GAUGE`, `HOT_SESSION_CAPACITY_GAUGE`, `ENGINE_EPOCHS_GAUGE`, `STREAM_REPAIRS_GAUGE` и `STREAM_INVENTORY_GAUGE` публикуются engine и читаются web-panel monitoring. `HOT_SESSION_CAPACITY_GAUGE` — high-water mark через `fetch_max`, а не текущая capacity. `epoch_snapshot_len()` читает `ENGINE_EPOCHS_GAUGE`.
- `CRYPTO_OPS_COUNTER` увеличивается через `record_crypto_op` в двух packet/crypto paths при включённом diagnostics observability; в проверенных `protocol.rs` и `web_panel/monitoring.rs` reader не найден. Не считать его активным внешним API без подтверждения другого consumer.
- `ThreadCpuFrame` и `SyscallsFrame` — типы wire-формата syscall stream; `SYSCALLS_BROADCAST` имеет capacity 16, а `serve_syscalls_client` подписывается на него. В проверенных `protocol.rs`, `dataplane/dataplane.rs`, `transport/tokio_io.rs`, `main.rs` и `web_panel/monitoring.rs` producer `SyscallsFrame`/вызов `SYSCALLS_BROADCAST.send()` не найден. Поэтому наличие consumer и типов не доказывает, что поток получает кадры. `SYSCALLS_CLIENTS` отдельно учитывает активных клиентов через RAII и управляет включением syscall observability на dataplane tick.

Целевое разбиение должно быть логическим, с явными межмодульными контрактами:
1. DPI capture policy и packet-path hooks остаются рядом с packet/engine path; ring/broadcast storage и TCP/web-panel readers могут быть вынесены отдельно, но с сохранением общего lifetime и поведения при lock contention/lag.
2. Syscall wire types, broadcast и TCP listener — отдельная ветвь, но producer отсутствует в проверенных call sites. До декомпозиции нужно установить, является ли отсутствие producer намеренным, незавершённой реализацией или producer находится вне проверенного набора файлов.
3. Shared I/O counters и engine gauges нельзя переносить в изолированный diagnostics module без сохранения writer/reader API для dataplane и web-panel monitoring.
4. `CRYPTO_OPS_COUNTER` пока следует считать внутренним счётчиком с неустановленным внешним назначением.
5. `pad_tunconf` остаётся в protocol/config/control path, а не в diagnostics.

Эта карта фиксирует найденные зависимости, но не доказывает полноту всех внешних ссылок во всём репозитории. Перед переносом нужно повторно проверить все Rust consumers и feature gates на актуальном source snapshot.

## 8. Кандидатная структура модулей

Это гипотеза целевой структуры, не готовое задание на перемещение. Содержимое ниже сопоставлено с текущими владельцами и потребителями; названия файлов не означают, что каждый блок уже имеет самостоятельную границу.

| Модуль-кандидат | Содержимое | Что проверить до переноса |
|---|---|---|
| `diagnostics/dpi.rs` | `DpiFrame`, ring/broadcast, sampling, запись кадров и TCP listener | `record_packet_dpi` вызывается из packet paths; ring также читает `web_panel/monitoring.rs`. Маскирование применяется к `detail`, но отдельные поля `password` и `salt` остаются в кадре. Общие request/read-write helpers используются обоими диагностическими TCP-серверами — определить общий модуль, а не дублировать их |
| `diagnostics/syscalls.rs` | `ThreadCpuFrame`, `SyscallsFrame`, broadcast, listener и client lifecycle | В проверенных Rust-исходниках найден consumer `SYSCALLS_BROADCAST`, но не найден producer кадров/вызов `send`; не проектировать перенос как будто publisher уже существует. Сохранить feature gate и связь с metrics |
| `metrics.rs` | `GLOBAL_IO_COUNTERS`, atomics/gauges и функции публикации/учёта | Сверить writers в engine/dataplane и readers в `web_panel/monitoring.rs`; не смешивать counters с TCP listeners. Для `CRYPTO_OPS_COUNTER` найден increment path, но reader в проверенных monitoring/diagnostic consumers не найден |
| `session.rs` | Публичный `Session`, `StreamDebugMetrics` и `StreamDebugSnapshot` | `App.sessions` и поля `App` используют тип из `protocol`; проверить все main.rs/web-panel callers и сохранить публичный путь. Не переносить вместе с ним engine-owned `HotSession`/`HotSessionCold`; debug state имеет отдельный lifecycle и потребителей |
| `credentials.rs` | `Credential`/`CredentialSet`, build/refresh и credential-access helpers | Зависимости от DB, `App.derived_keys`, process snapshots и crypto derivation; `CredentialSet` передаётся в dataplane через `ProtocolCommand` и используется runtime factory. Развести credential access/routing helpers, если их DB-зависимость размывает границу |
| `epoch.rs` | `PasswordEpochSlot`/`PasswordEpochState`, per-password lock и admission helpers | Проверить GETCONF, janitors и lock order. Не смешивать control-plane password epoch с engine `EpochValue`: это разные представления. `EPOCHS_SNAPSHOT` — runtime/engine snapshot, а `CREDENTIALS_SNAPSHOT` не относится к epoch state |
| `protocol/replay.rs` | Реализация `ReplayState` и алгоритм replay-window уже вынесены из `protocol.rs`; поле и call sites остались в `HotSession`. | Полный поиск внешних Rust callers на текущем HEAD не повторялся; исторический поиск из §9.1 не подтверждает их отсутствие сейчас. Unit tests пока остаются в родительском файле. |
| `rtp_crypto.rs` | Кандидатно: AES/HMAC key helpers, RTP parsing, SRTP unwrap/wrap и packet crypto primitives | Это не автономный диапазон: AES/HMAC contexts принадлежат `Credential`/`HotSession`, операции используют `OutState`, `ReplayState`, `DecodedPacket` и packet buffers. Сначала определить узкий API и byte-level fixtures; иначе перенос создаст обратные зависимости на engine state |
| `stream_state.rs` | Engine-owned inventory/repair state и связанные алгоритмы | Проверить ownership в `ProtocolEngine`, identity isolation и lifecycle. `StreamDebugMetrics` находится на public `Session` и имеет отдельный cross-layer lifecycle — не объединять автоматически с engine stream state |
| `commands.rs` | `ProtocolCommand`/`ControlEvent` и их wire-internal payload types | Проверить обе стороны bounded channels, enqueue failure semantics и зависимости вариантов от `CredentialSet`, `Session`, `IoCounters` и oneshot |
| `runtime.rs` | `ProtocolRuntime`, `start`, engine factory и process snapshots | Проверить `App.dataplane`, повторное создание engine, snapshot publication/read order, control task и shutdown lifecycle |
| `control/` | `control_loop`, GETCONF, GETWORKERS, DISCONNECT и ingress-before-tunnel handling | Проверить DB/epoch/session lock graph, параллельность handlers, command enqueue и side effects до/после enqueue |
| `engine/` | `ProtocolEngine`, `DataplaneLogic` и engine-owned hot state | Центральный владелец packet-path state; извлекать последним, после определения границ предыдущих модулей |
| `maintenance.rs` | session/password janitors, epoch sweeper, traffic flush и public-session cleanup | Проверить вызовы из `main.rs`, task lifecycle, доступ к `App` и финальный flush при shutdown |

Не обязательно создавать все эти файлы. Сначала нужно доказать, что модуль имеет самостоятельное владение и узкие зависимости. Если модуль лишь переносит код и получает десятки параметров/приватных полей, граница выбрана неправильно.

## 9. Внешний API: подтверждённые ссылки

Видимость символа и наличие внешнего caller — разные факты. Подтверждённые обращения в `main.rs`:

Ранее указанная точечная сверка §9.15 и §9.18 была выполнена на tree commit `8bff6248f5b82ee53a5f9f11680965e381fb5139` и относится к историческому snapshot: `protocol.rs` blob `ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8`, `main.rs` blob `68a5e48cbb3193e15f5054bca28dbed85b23e0a5`, `rust-client/src/protocol/protocol.rs` blob `4b50656fa6f9b18b0ccf13250b61602a4b3d78dd`. В текущем snapshot `protocol.rs` уже имеет SHA `7efeb54a7706e57e3a8b612eb77a33c03014483d`; полное повторное сканирование callers всего дерева в рамках этой проверки не выполнялось. Поэтому отрицательные результаты исторического поиска не следует выдавать за актуальный полный поиск.

| Символ | Внешнее использование |
|---|---|
| `Session` | импортируется в App; App хранит `DashMap<u64, Arc<Session>>` |
| `PasswordEpochSlot` | App хранит `DashMap<String, Arc<protocol::PasswordEpochSlot>>` |
| `ProtocolCommand` | App хранит `DataplaneHandle<ProtocolCommand>` |
| `compact_memory` | вызывается из `trim_memory` |
| `refresh_monotonic_millis` | вызывается из main.rs |
| `unix_time_ms` | вызывается из main.rs |
| `notify_panel_restart` | вызывается при рестарте panel |
| `effective_dns` | вызывается при подготовке tunnel config |
| `run_dpi_server`, `run_syscalls_server` | запускаются из main |
| `DpiFrame` | используется при десериализации diagnostic frames |
| `start` | запускает protocol runtime |
| `session_janitor`, `password_janitor` | запускаются отдельными Tokio tasks |
| `flush_traffic`, `drop_all_sessions` | вызываются в shutdown path |

Внутренние публичные/публичные для crate элементы дополнительно включают `record_dpi`, `epoch_snapshot_len`, `dpi_ring_len`, `hex_and_ascii_dump`, `pad_tunconf`, `record_packet_dpi`, `PasswordEpochSlot::new`, `Session::new`, `StreamDebugMetrics` methods, `ProtocolRuntime` methods, `refresh_credentials`, `broadcast_tunnel_configuration`, `forget_idle_password_epoch`, `drop_password_sessions`, `handle_disconnect`, `purge_stale_password_sessions` и janitor/maintenance functions.

Перечень внешних ссылок выше получен поиском по Rust-дереву пакета на зафиксированном commit. Он не заменяет повторный поиск после изменения исходников и не охватывает автоматически generated code, build scripts и embedded HTML/JS.

## 9.1. Результат полного поиска внешних ссылок по rust-server

Полный поиск выполнен по дереву исходников Rust на историческом commit `d55487f4ebf93c0ffb037d75b120bea392d3d3d9`; на том commit blob SHA `protocol.rs` был `ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8`. Это исторический SHA, не SHA текущего файла из заголовка (`7efeb54a7706e57e3a8b612eb77a33c03014483d`). Этот результат фиксирует состояние того commit, а не гарантирует неизменность всех внешних callers на текущем HEAD. Тогда были просмотрены `main.rs`, `web_panel.rs`, все Rust-модули `web_panel/`, `dataplane/dataplane.rs`, `config/`, `packet/`, `proxy/`, `transport/`, `tun/`, `network/`, `diagnostics/` и сам `protocol.rs`. Это поиск по Rust-коду пакета, а не только по main.rs. Встроенные тесты protocol.rs учитываются отдельно; HTML/JS assets не являются Rust callers.

### Подтверждённые внешние callers

| Символ/состояние protocol | Внешний файл и место | Использование |
|---|---|---|
| `Session` | `main.rs:60,302` | импорт типа; поле `App.sessions: DashMap<u64, Arc<Session>>` |
| `Session::new` | `web_panel.rs:985,1000` | создание тестовых сессий web-panel |
| `Session` | `web_panel/clients.rs:16` | тип параметра в обработчике клиентов |
| `PasswordEpochSlot` | `main.rs:303` | поле `App.password_epochs` |
| `ProtocolCommand` | `main.rs:329` | тип в `App.dataplane` |
| `compact_memory` | `main.rs:353` | memory maintenance |
| `refresh_monotonic_millis` | `main.rs:527` | обновление monotonic clock |
| `unix_time_ms` | `main.rs:559` | timestamp в main |
| `notify_panel_restart` | `main.rs:728` | уведомление клиентов при рестарте panel |
| `DpiFrame` | `main.rs:893` | JSON deserialization diagnostic frames |
| `effective_dns` | `main.rs:1192` | получение DNS при tunnel config |
| `run_dpi_server`, `run_syscalls_server` | `main.rs:1219,1224` | запуск diagnostic listeners |
| `start` | `main.rs:1287` | запуск protocol runtime |
| `session_janitor`, `password_janitor` | `main.rs:1290–1291` | фоновые maintenance tasks |
| `flush_traffic` | `main.rs:1349` | shutdown traffic flush |
| `drop_all_sessions` | `main.rs:1365` | shutdown session cleanup |
| `GLOBAL_IO_COUNTERS` | `web_panel/monitoring.rs:146` | чтение snapshot IO counters |
| `ACTIVE_SESSIONS_GAUGE`, `HOT_SESSION_CAPACITY_GAUGE` | `web_panel/monitoring.rs:249–250` | чтение gauges |
| `epoch_snapshot_len` | `web_panel/monitoring.rs:252` | чтение engine epoch gauge |
| `dpi_ring_len`, `STREAM_REPAIRS_GAUGE`, `STREAM_INVENTORY_GAUGE` | `web_panel/monitoring.rs:262–264` | чтение metrics |
| `DpiFrame`, `DPI_RING` | `web_panel/monitoring.rs:306` | чтение и сериализация ring frames |
| `dpi_ring_len` | `web_panel/monitoring.rs:315` | ring length в diagnostic response |
| `broadcast_tunnel_configuration` | `web_panel/settings.rs:359,429,742`; `web_panel/groups.rs:115` | отправка обновлённого TUNCONF |
| `drop_password_sessions` | `web_panel/clients.rs:484,497,518,944,1071`; `web_panel/groups.rs:147,492,596,722` | отзыв доступа и удаление сессий |
| `forget_idle_password_epoch` | `web_panel/clients.rs:498`; `web_panel/groups.rs:597` | очистка idle epoch |
| `refresh_credentials` | `web_panel/auth.rs:291` | обновление credential snapshot после изменения доступа |

### Внутренние и engine-side связи, важные для внешнего API

- `record_packet_dpi` вызывается из dataplane packet paths: строки 2211, 2582, 3655, 3709; это не только внешний API.
- `record_dpi` вызывается из `record_packet_dpi` и является точкой публикации в ring/broadcast.
- `DPI_BROADCAST.receiver_count()` читается engine на строке 3376 для определения `dpi_enabled`.
- `SYSCALLS_CLIENTS` изменяется RAII `SyscallsClient::new/Drop` и читается engine на строке 3377 для `syscalls_enabled`.
- `GLOBAL_IO_COUNTERS` записывается engine в строке 3435 и читается web-panel monitoring.
- `ACTIVE_SESSIONS_GAUGE` меняется при insert/remove hot sessions (1823, 1828); capacity gauge обновляется в 1819.
- `ENGINE_EPOCHS_GAUGE`, `STREAM_REPAIRS_GAUGE`, `STREAM_INVENTORY_GAUGE` обновляются engine (1835–1837) и читаются monitoring.
- `record_crypto_op` вызывается crypto/dataplane path (3580, 3827).
- `pad_tunconf` вызывается при формировании tunnel config (1534, 4878); тест использует helper на 5604.

### Отрицательные результаты поиска

В проверенных остальных Rust-файлах пакета не обнаружено дополнительных прямых ссылок на `crate::protocol`, `protocol::`, `ProtocolCommand`, `DpiFrame`, `DPI_RING`, `GLOBAL_IO_COUNTERS` или `record_packet_dpi`. Это относится к проверенному дереву commit d554…; после изменения исходников поиск нужно повторить. Не-Rust generated code, build scripts и embedded HTML/JS не следует считать автоматически проверенными по одному только этому поиску.

## 9.2. Детальная карта чтения/записи: диагностическая подсистема

Этот раздел закрывает ранее заявленный пробел для конкретного первого кандидата. Он не распространяет утверждение о полной карте полей на весь ProtocolEngine.

| Объект | Кто пишет/изменяет | Кто читает | Синхронизация/публикация | Важный контракт |
|---|---|---|---|---|
| `DPI_RING` | `record_dpi` добавляет frame; `serve_dpi_client` очищает ring при отсутствии broadcast receivers | DPI TCP snapshot request; web-panel monitoring напрямую | `std::sync::RwLock<VecDeque<DpiFrame>>`; producer использует `try_write`, readers `try_read`/read | При занятом lock frame может не попасть в ring; ring ограничен 100 элементами; очистка зависит от receiver_count |
| `DPI_BROADCAST` | `record_dpi` вызывает `send(frame)` | DPI TCP clients; engine читает receiver_count | Tokio broadcast capacity 64 | Lagged frames пропускаются; send error игнорируется; наличие receivers включает DPI sampling |
| DPI sampling state | `ProtocolEngine` обновляет `payload_counter` и `last_sample_ms` через `should_record_dpi` | только packet path | поля принадлежат конкретному engine/session path; не глобальны | feature `diagnostics`, control payloads и sampling cadence 200 ms/каждый 512-й обычный payload |
| `DpiFrame` | `record_packet_dpi` конструирует значения | TCP serializer, main JSON parser, web-panel monitoring | owned strings; serde Serialize/Deserialize | Публичная структура является JSON contract; имена/типы полей и redaction менять нельзя |
| `SYSCALLS_BROADCAST` | В полном просмотре Rust-дерева `rust-server/src` на проверенном commit publisher `SYSCALLS_BROADCAST.send(...)` не найден; sender объявлен как static, а в protocol.rs есть только subscribe | `serve_syscalls_client` подписывается | Tokio broadcast capacity 16 | До перемещения требуется найти фактического publisher во всём dataplane/transport коде; нельзя объявлять подсистему автономной |
| `SYSCALLS_CLIENTS` | RAII `SyscallsClient::new` increment; `Drop` decrement | engine tick читает значение | AtomicU64 Acquire/AcqRel | Число подключённых diagnostic clients управляет включением syscall collection |
| `CRYPTO_OPS_COUNTER` | `record_crypto_op` при diagnostics feature | Reader в историческом 23-файловом Rust scope `rust-server/src` не найден | AtomicU64 Relaxed | Счётчик feature-gated, увеличивается, но не публикуется в найденный monitoring/syscall response |
| `GLOBAL_IO_COUNTERS` | engine обновляет из `IoCounters` в dataplane callback | web-panel monitoring snapshot | std RwLock; engine write, monitoring read | Внешний consumer читает сам static; перенос требует сохранить публичный путь или изменить caller |
| Session/stream gauges | engine updates | web-panel monitoring | AtomicU64 Relaxed | Это metrics API, не часть независимого diagnostics listener |

### Фактическая зависимость диагностического TCP слоя от engine

1. Engine определяет `dpi_enabled` через `DPI_BROADCAST.receiver_count()`.
2. Engine определяет `syscalls_enabled` через `SYSCALLS_CLIENTS`.
3. Packet paths вызывают `should_record_dpi` и `record_packet_dpi`.
4. `record_packet_dpi` редактирует GETCONF payload перед сохранением: поле credentials скрывается через `display_control_payload`.
5. `record_dpi` публикует frame в ring и broadcast; ring может не обновиться при занятом write lock, а broadcast send может вернуть ошибку, которая игнорируется.
6. Web panel читает ring напрямую, а не через отдельный protocol API.
7. Engine записывает IO counters и gauges, которые web panel читает напрямую.
8. Syscall server держит RAII client count, а engine использует его для включения сбора. Следовательно, listener и сборщик связаны обратным управляющим сигналом.

### Следствие для границ модулей

Нельзя просто переместить строки 77–608 в `diagnostics.rs`. Минимум нужны три отдельных интерфейса:
- DPI producer API (frame construction/redaction + publish), вызываемый packet engine;
- DPI storage/query API, используемый TCP listener и web panel; прямой доступ web panel к `DPI_RING` нужно либо сохранить через стабильный публичный API, либо менять отдельно с caller;
- diagnostic activity state (`DPI_BROADCAST` receiver count и `SYSCALLS_CLIENTS`) используемый engine для включения sampling/collection.

Metrics должны иметь отдельного владельца/модуль, поскольку producer — engine, а reader — web panel. Syscall frame producer в проверенном Rust-дереве не обнаружен: поиск `SYSCALLS_BROADCAST` нашёл только объявление static и subscribe в `serve_syscalls_client`, но не нашёл ни одного `.send(...)`. Поэтому текущий код, по-видимому, не публикует SyscallsFrame вообще. Дополнительно `CRYPTO_OPS_COUNTER` увеличивается, но reader для него в проверенном историческом 23-файловом Rust scope не найден. Это потенциальные функциональные пробелы исходной реализации, а не недостающие элементы карты; исправлять их нельзя в рамках декомпозиции и без отдельного разрешения.



## 9.3. Анализ следующего кандидата: ReplayState и RTP/SRTP

Текущий `protocol.rs` имеет blob SHA `7efeb54a7706e57e3a8b612eb77a33c03014483d` (6 334 строки); реализация `ReplayState` находится в отдельном `protocol/replay.rs` с SHA `e0306a82cf39197c5cdfc41a2c15fe50e53c2e45`. Полный поиск всех Rust-файлов `rust-server/src`, упомянутый ниже, был выполнен на историческом commit `8d31b20e7fa4b4a104a488c91e431c6f838afa18`; его отрицательные результаты относятся только к тому дереву и не подтверждают отсутствие внешних callers на текущем HEAD.

### ReplayState: зависимости и владение

Реализация находится в `rust-server/src/protocol/replay.rs` (строки 1–80). В `protocol.rs` подключение и re-export расположены на строках 938–939. Полный поиск внешних Rust callers на текущем HEAD не повторялся; исторический поиск из §9.1 не является доказательством их отсутствия сейчас. Подтверждённые использования внутри `protocol.rs`:
- поле `HotSession.replay` (989);
- инициализация в `HotSession::legacy` (1050);
- предварительное принятие sequence number при создании новой сессии после reconnect (1957–1958);
- проверка sequence number существующей сессии (2550);
- восемь replay-specific unit tests в общем `tests` module: строки 5542, 5553, 5888, 5979, 5987, 5998, 6285 и 6296; helper `ReplayReference` — 6228–6282.

Состояние принадлежит конкретной `HotSession`; отдельной глобальной синхронизации нет. Все операции происходят в dataplane execution context при обработке конкретной сессии. Оно не зависит от DB, App, Tokio, RouteTable, PacketOutput или crypto keys.

| Поле/операция | Назначение | Риск |
|---|---|---|
| `initialized` | отличает пустое окно от первого принятого sequence | сброс/повторная инициализация изменит admission |
| `highest` | максимальный sequence в принятом окне с учётом u16 wrap | неверное сравнение ломает rollover |
| `bitmap` | ленивый 16 384-битный bitmap, 2 KiB после первой аллокации | индексирование и очистка должны совпадать |
| `accept` | принимает новый пакет, отклоняет duplicate/stale | вызывается после успешной HMAC/decrypt и до обработки payload |

Алгоритм:
1. При первом пакете создаёт bitmap, фиксирует sequence и принимает его.
2. Вычисляет forward distance через `u16::wrapping_sub`.
3. Значение от 1 до 32 767 трактует как движение вперёд. При сдвиге не меньше окна очищает bitmap целиком; при меньшем сдвиге очищает только новые позиции. Это также означает, что действительно старый пакет из предыдущего цикла, отстоящий назад более чем на 32 768 значений, будет выглядеть как forward-пакет и может быть принят: например, после `50000` значение `10000` даёт forward distance `25536` и принимается, если его bitmap slot уже очищен.
4. Иначе вычисляет backward distance. Пакеты старше 16 383 позиций и уже отмеченные sequence отклоняются.
5. Индекс bitmap — `sequence % 16_384`; окно в 16 384 позиции меньше половины пространства u16, поэтому в активном окне индексы однозначны.

Граница в 32 768 sequence является половиной пространства u16 и неоднозначна: текущая реализация считает такой пакет старым и отклоняет. Однако неоднозначность не ограничивается точной границей: старый пакет, отстоящий назад более чем на 32 768 значений, попадает в forward-диапазон 1–32 767 и может быть принят как новый. Пример: после принятого `50000` старый `10000` даёт `forward = 25536`; если соответствующий bitmap slot очищен, `accept()` его принимает. Это фундаментальная неоднозначность 16-битной нумерации без ROC/расширенного индекса, а не только особенность граничного значения.

**Ограничения 16-битного sequence без ROC:** `ReplayState` не хранит ROC/расширенный номер пакета. Поэтому старый пакет из предыдущей половины пространства может быть принят как forward-пакет (пример `50000 → 10000` выше). Кроме того, после продвижения на полный цикл в 65 536 sequence bitmap может очиститься, и то же числовое значение снова принимается. Это воспроизводится последовательностью `[0, 16384, 32768, 49152, 0]`: каждый шаг принимается; последний `0` может быть неотличим от повторной доставки самого первого пакета с `seq=0`. Текущая защита, таким образом, не гарантирует распознавание старых аутентичных пакетов при неоднозначности порядка и после полного rollover. Необходимость исправления зависит от требуемой протокольной семантики; менять алгоритм при структурном переносе нельзя.


### Replay: тестовое покрытие и оставшиеся проверки

Имеются восемь replay-specific unit tests:
- `replay_window_handles_u16_wrap_and_duplicates` — rollover через 65 535 → 0 и дубликаты;
- `replay_window_enforces_exact_window_and_half_range_boundaries` — границы окна и half-range;
- `replay_window_accepts_one_hundred_thousand_packets_through_wraps` — 100 000 последовательных пакетов через несколько rollover;
- `replay_window_rejects_deterministic_duplicates_and_stale_packets` — дубликаты и устаревшие sequence;
- `replay_window_accepts_initial_sequence_in_upper_half` — начальный sequence в верхней половине u16;
- `replay_window_reuses_bitmap_slots_without_accepting_stale_sequences` — повторное использование bitmap slot и stale rejection;
- `replay_window_matches_independent_reference_model` — seeded-random последовательности против независимой set-based reference model; модель независимо реализует текущее правило расширения `u16`, но не может отличить старый пакет предыдущего полного цикла от нового пакета с тем же `u16`;
- `ten_clients_one_gigabit_replay_path_is_predictable` — 10 независимых ReplayState в отдельных потоках и проверка суммарного объёма принятых данных. Это синтетический unit test, не benchmark пропускной способности и не ProtocolEngine integration test.

В текущем snapshot все восемь перечисленных replay-specific unit tests находятся в `protocol/replay.rs` внутри дочернего `#[cfg(test)] mod tests`; helper `ReplayReference` перенесён туда же. Три дополнительных теста покрывают границы окна/half-range, повторное использование bitmap slots и seeded-random сравнение с независимой reference model. Наличие этих unit tests подтверждает поведение алгоритма на указанных сценариях, но не доказывает защиту от повторной доставки аутентичного пакета после полного цикла `u16` и не заменяет отдельную integration characterization через `ProtocolEngine`.

### Оценка извлечения ReplayState

**Извлечение реализации уже выполнено.** В `protocol.rs` объявлен `mod replay;` и сохранён re-export `pub use replay::ReplayState;` (строки 938–939). В `replay.rs` находятся структура, константы и все пять методов алгоритма. `new()` имеет видимость `pub(crate)`, `accept()` — `pub(super)`, внутренние bitmap methods остаются приватными. Поле и оба call sites остались в `protocol.rs`.

**Выполнение этапа:** все восемь replay-specific unit tests и helper `ReplayReference` перенесены в дочерний тестовый модуль `protocol/replay.rs`; из `protocol.rs` удалены только эти тесты и ставшие ненужными тестовые импорты. Реализация `ReplayState`, её видимость, вызовы и алгоритм не менялись. Перенос проверен по итоговым blob SHA и diff. Тесты и CI не запускались, поэтому компиляция и выполнение тестов пока не подтверждены.

### OutState и RTP clocks: не смешивать с ReplayState

`OutState` (888–936) владеет исходящими SSRC, initial sequence/timestamp, абсолютным временем отправки, счётчиком пакетов и transport sequence. Он хранится в `HotSession.output` и создаётся с `OsRng` и wall clock. `clocks_for_type` рассчитывает:
- PT 111: аудиотакт 48 kHz, шаг 960 на 20 ms;
- PT 96: видеотакт 90 kHz;
- abs-send-time: 262 144 ticks/s, 24-bit wrap.

`duration_ticks` и `rtp_clock_rate` используются OutState и тестами; их зависимость мала, но они составляют лишь несколько функций. Отдельный модуль ради этих двух функций пока не оправдан. Сам `OutState` тесно связан с HotSession и генерацией/отправкой пакетов, поэтому его не следует переносить вместе с ReplayState.

Тест `rtp_clocks_follow_elapsed_media_time` проверяет базовые частоты и 20 ms audio step. Отдельных тестов для `OutState::clocks_for_type`, timestamp wrap и transport-sequence wrap в найденной группе нет. Это следует учесть в тестовом плане, но не менять тайминги или формат заголовка в рамках структурного переноса.

### RTP/SRTP crypto helpers: связный, но не автономный блок

Криптографические функции находятся преимущественно в строках 3467–3822:
- `make_aes_key`, `make_hmac_key`, `aes_ctr`, `build_srtp_iv`;
- `rtp_header_len`;
- `unwrap_legacy_in_place`;
- `wrap_legacy_into`;
- `send_data_client`, `send_legacy_plain`.

Внешних Rust callers этих функций за пределами `protocol.rs` не найдено. Но это не означает, что весь блок автономен:
- `HotSession::legacy` создаёт AES/HMAC state из credential keys;
- `handle_unknown_legacy` пробует DTLS-derived и обычные credential keys, вызывает unwrap, создаёт HotSession и передаёт decoded sequence как начальное replay состояние;
- `handle_existing` вызывает unwrap, затем replay admission, затем control/uplink обработку;
- `send_data_client` и `send_legacy_plain` используют `PacketOutput`, `PacketBuf`, `HotSession`, RNG и observability;
- `wrap_legacy_into` изменяет output sequence/counters и записывает packet в переданный buffer;
- key derivation `derive_wrap_key` находится в `config/model.rs`, а не в этом блоке;
- DTLS handshake/negotiation находится в engine ingress path и поставляет cipher keys для этих helpers.

#### Подтверждённый packet contract

- AES-128 использует первые 16 байт 32-байтового derived key.
- HMAC-SHA1 использует последние 16 байт и проверяет усечённый 10-байтовый tag.
- IV строится из SSRC, sequence и timestamp в заданных позициях 16-байтового блока.
- unwrap проверяет RTP version/header extension, допустимый payload type, длину, HMAC, затем расшифровывает payload и проверяет padding.
- wrap формирует 24-байтовый RTP header/extensions, шифрует payload+padding и добавляет 10-байтовый tag.
- Эти детали являются текущим wire behavior; нельзя заменять их предположениями о стандартном SRTP или «улучшать» формат при переносе.

Проверенные тесты включают совместимость с `CLIENT_GETCONF_AUDIO_FIXTURE`, успешную авторизацию правильным password, отказ с неверным password и rejection каждой однобитовой мутации fixture. Это сильная базовая проверка аутентификации и wire fixture, но она не покрывает все RTP extension/padding/DTLS-derived key варианты.

Особенность: аргумент `_expected_srtp` у `unwrap_legacy_in_place` сейчас не используется, а возвращаемое `DecodedPacket.is_srtp` всегда равно `true`. Все найденные успешные пути создания legacy session получают это значение из decoded packet. Это похоже на устаревший параметр/остаток прежней развилки, но без полной проверки истории и всех протокольных ожиданий не объявляется дефектом. Удалять параметр или менять поле при структурном переносе нельзя.

**Рекомендация:** не извлекать весь RTP/SRTP block сейчас. Это более рискованный слой, тесно связанный с HotSession, DTLS admission, PacketOutput, packet buffer и wire fixtures. Извлечение реализации ReplayState уже выполнено; сначала следует завершить перенос относящихся к ней unit tests. Crypto helpers рассматривать позже как единый внутренний модуль с неизменёнными входами/выходами и обязательным сравнением byte-for-byte fixtures.

### 9.4. Session, credentials и password epochs

Первоначальная проверка этого раздела выполнялась по protocol.rs SHA ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8, main.rs SHA 68a5e48cbb3193e15f5054bca28dbed85b23e0a5 и 23 Rust-файлам rust-server/src. После извлечения ReplayState текущий protocol.rs имеет SHA 7efeb54a7706e57e3a8b612eb77a33c03014483d; полный повторный поиск по всем файлам здесь не выполнялся.

#### Владение и назначение типов

| Тип/состояние | Поля и владелец | Вывод для декомпозиции |
|---|---|---|
| Session (753–817) | Публичный объект в App.sessions: DashMap<u64, Arc<Session>>. Содержит immutable identity (id, address, password, created_at, is_srtp), generation/salt, worker/desired streams, tunnel IP, activity/traffic counters, flags, stream debug и CancellationToken. | Не dataplane hot state. Его используют control plane, janitors, web panel и lifecycle handlers. Сохранить публичный путь/совместимость при любом переносе. |
| HotSessionCold (1049–1056) | Dataplane-owned cold metadata: password, generation, salt, wrap key, Arc<Session>, optional outbound key. | Связывает hot session с public Session и credential identity; не извлекать отдельно от lifecycle HotSession. |
| HotSession (980+) | Элемент ProtocolEngine.sessions: Slab<HotSession>; peer/local endpoint, AES/HMAC state, OutState, ReplayState, tunnel/route registration, worker state, counters, cold metadata. | Только dataplane; согласован с by_peer, by_id, RouteTable и engine callbacks. Оставить в engine-модуле на ранних этапах. |
| Credential / CredentialSet (около 819–850) | Immutable credentials, собранные в Arc<CredentialSet>: password, derived key, AES/HMAC и deterministic DTLS client/server keys. Engine читает entries при admission. | Не смешивать с public Session или App epoch mutex. Это engine credential snapshot. |
| PasswordEpochSlot / PasswordEpochState (614–655) | В App.password_epochs: DashMap по password → Arc slot; slot содержит Tokio Mutex состояния generation+salt и AtomicU64 last_used_ms. | State primitive можно рассматривать отдельно, но lock helpers зависят от App, DashMap и Session. |
| ProtocolEngine.epochs: HashMap<String, EpochValue> | Отдельный engine-owned cache, где EpochValue хранит только last_seen_ms. | Это НЕ PasswordEpochState и не авторитетное generation/salt состояние. Не объединять эти два «epoch» слоя. |

#### Создание, синхронизация и удаление сессий

1. ProtocolEngine::create_legacy_session создаёт HotSession::legacy; конструктор создаёт связанный Arc<Session> и кладёт его в HotSessionCold.public.
2. Engine вставляет HotSession в Slab и обновляет by_peer/by_id.
3. publish_created_session отправляет ControlEvent::SessionCreated и затем Payload через bounded mpsc с try_send; ошибки обоих отправлений игнорируются.
4. control_loop обрабатывает SessionCreated и вставляет public Session в App.sessions; Payload запускается отдельной задачей через semaphore.
5. При удалении remove_slot_with_reason engine очищает индексы/route, отменяет public token и отправляет SessionClosed через try_send; ошибка также игнорируется. Control loop удаляет запись из App.sessions, если событие дошло.
6. Control-plane helpers (drop_password_sessions, drop_all_sessions, drop_exact_session, stale-session purge) также самостоятельно отправляют команды и удаляют записи App.sessions.

**Подтверждённый риск:** поскольку lifecycle events отправляются неблокирующим try_send в канал ёмкостью 1024 и send errors игнорируются, при переполнении/закрытии канала SessionCreated или SessionClosed может быть потерян. Тогда App.sessions и engine Slab могут временно расходиться. Это риск существующей реализации, а не доказанный частый runtime-дефект. Любое извлечение Session/lifecycle должно сохранить порядок и отдельно решить, требуется ли обработка отказа отправки; менять поведение без отдельного разрешения нельзя.

#### Credentials: источник и обновление

- build_credentials читает DB и собирает непустой main password и все непустые password keys из db.passwords; дедуплицирует их.
- Для ключей используется App.derived_keys (DashMap): удаляются записи для отсутствующих в DB ключей, недостающие wrap keys вычисляются через derive_wrap_key.
- Для каждого ключа заранее создаются AES/HMAC и deterministic DTLS key material.
- refresh_credentials строит новый Arc CredentialSet, публикует его в статический CREDENTIALS_SNAPSHOT, затем отправляет ProtocolCommand::ReplaceCredentials.
- Engine при ReplaceCredentials удаляет HotSession, пароль которой отсутствует в новом наборе, и только затем заменяет собственный Arc CredentialSet.
- Admission дополнительно проверяет DB: deactivated/expired password отклоняется независимо от наличия derived credential entry.

Внешние вызовы refresh_credentials_report обнаружены в web_panel auth/clients/groups/settings. Проверенные handlers сначала завершают DB write scope и ожидание persistence, затем вызывают refresh. Прямого пути «держать DB write guard и затем ждать refresh_credentials» в этих callers не найдено. Сам refresh_credentials после получения DB snapshot не делает дополнительных async операций до публикации snapshot и enqueue команды.

**Частичная публикация при отказе command queue:** refresh_credentials публикует новый CREDENTIALS_SNAPSHOT до вызова command(ReplaceCredentials). Если try_send не проходит (queue full/closed), функция возвращает Err, но статический snapshot уже обновлён, тогда как текущий ProtocolEngine продолжает использовать старый Arc<CredentialSet>. При внутреннем restart factory создаст engine уже с новым snapshot. То есть после ошибки текущий engine и future engine могут видеть разные credentials до успешного повторного refresh/restart. Это подтверждённое следствие порядка операций; не переставлять публикацию и enqueue при структурном переносе без отдельного решения.

#### Два независимых epoch слоя и очистка

**App-side authorization epoch:**
- PasswordEpochState содержит только generation_id и session_salt; admit заменяет их, если пара отличается.
- lock_password_epoch получает/создаёт slot, захватывает owned Tokio Mutex, обновляет last_used_ms, затем проверяет, что тот же Arc всё ещё лежит в DashMap. Если slot был удалён во время ожидания, helper повторяет цикл.
- lock_existing_password_epoch делает аналогичную проверку для DISCONNECT.
- handle_getconf использует per-password mutex для сериализации admission; handle_disconnect использует тот же mutex перед проверкой DB и авторизации.
- forget_idle_password_epoch и password_epoch_sweeper удаляют slot только при отсутствии public Session с этим password. Sweeper повторно проверяет TTL внутри remove_if; интервал 5 минут, idle TTL 60 минут. last_used_ms — время Unix ms, не engine monotonic time.

**Engine-side activity epoch cache:**
- При GETCONF на существующей HotSession обновляется self.epochs[password].last_seen_ms, если запись существует.
- SetAuthoritativeEpoch удаляет HotSession с несовпадающей generation/salt, вставляет/обновляет EpochValue и публикует snapshot.
- sweep_idle_epochs запускается с интервалом 5 минут; сохраняет пароли активных HotSession и неактивные записи младше 60 минут.
- EPOCHS_SNAPSHOT содержит только копию этой engine activity map для последующего engine factory. Он не содержит App-side mutex state.

#### Проверенный lock order

| Сценарий | Фактический порядок | Что удерживается одновременно |
|---|---|---|
| GETCONF preliminary | DB read → release | Только предварительная проверка credentials/worker limit; guard освобождён до epoch lock. |
| GETCONF admission | per-password epoch mutex → DNS read → DB write | DB write scope включает повторную авторизацию, обновление Session identity, purge stale/replaced sessions, routing/IP selection и persistence submit. |
| DISCONNECT | per-password epoch mutex → DB read → release → App.sessions scan/command/removal | DB guard освобождается до отправки DisconnectPassword и удаления public sessions. |
| Credentials refresh в web panel | DB write/update → release → persistence wait → DB read в build_credentials → publish snapshot → try_send ReplaceCredentials | В проверенных clients/groups/settings callers DB guard не удерживается при refresh. |
| Epoch cleanup | DashMap remove_if → проверка App.sessions | Tokio epoch mutex не захватывается; Arc identity validation в lock helper защищает от продолжения с уже заменённым slot при удалении во время ожидания. |

В GETCONF DB write guard удерживается при вызове purge_stale_password_sessions и purge_replaced_worker_sessions. Первая функция может вызвать log_event; проверенная реализация log_event берёт только отдельный std Mutex App.logs, освобождает его и не обращается к DB. Purge также использует DashMap App.sessions, CancellationToken и command (non-blocking try_send), без дополнительного DB lock и без await. Поэтому найдено удлинение DB critical section, но **не доказан обратный lock order или deadlock**.

Epoch guard в GETCONF освобождается явно на строке 5021 после отправки команд ответа. ControlWriter::write — async-обёртка над синхронным command/try_send, не socket write и не ожидание фактической отправки. После DB scope и освобождения epoch guard возможен вызов refresh_credentials.

В проверенных путях не найдено захвата epoch mutex при уже удерживаемом DB guard. Это вывод по историческому snapshot с 23 Rust-файлами `rust-server/src`, а не по полному текущему дереву; он не является формальной гарантией для будущих изменений или non-Rust/generated code.

#### Вывод по декомпозиции

- Session — публичный межслойный контракт; возможен перенос только с сохранением прежнего пути через re-export и без изменения atomic/mutex semantics.
- HotSession и HotSessionCold должны оставаться вместе с ProtocolEngine на первом этапе.
- CredentialSet и Credential — immutable engine data, но builder/snapshot/refresh тесно связаны с App DB, derived key cache и dataplane commands; извлекать только после отдельного API boundary.
- PasswordEpochState — самый узкий примитивный кандидат. PasswordEpochSlot можно вынести вместе с ним при сохранении прежнего публичного пути. lock_password_epoch, lock_existing_password_epoch, current_password_epoch и purge helpers пока не являются самостоятельным модулем: они зависят от App, Session и DB.
- Не менять одновременно структуру модулей, epoch semantics, lifecycle event delivery и credential refresh behavior.

### 9.5. Lifecycle: создание, reconnect, epoch replacement, disconnect и удаление

Первоначальная проверка карты выполнялась по protocol.rs SHA ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8. В текущем snapshot файл имеет SHA 7efeb54a7706e57e3a8b612eb77a33c03014483d; переходы в этом разделе не перепроверялись по отдельности в рамках текущей проверки.

#### Переходы состояний

| Сценарий | Dataplane (HotSession / индексы / RouteTable) | Control plane (App.sessions / Session) |
|---|---|---|
| Первое успешное подключение | handle_unknown_legacy проверяет credentials, create_legacy_session создаёт HotSession и вставляет в Slab, by_peer, by_id; затем отправляет SessionCreated и Payload. | control_loop обрабатывает SessionCreated, вставляет Arc<Session> в App.sessions; затем Payload запускается отдельной задачей и доходит до handle_getconf. |
| Первичный GETCONF принят | UpdateEpoch обновляет cold password/generation/salt; SetAuthoritativeEpoch удаляет старые HotSession этого пароля; ActivateTunnel регистрирует маршрут для carrier. Команды идут через один dataplane command queue. | handle_getconf обновляет public generation/salt, worker_id, desired_stream_count и tunnel_ip/has_tunnel; при необходимости сохраняет IP и обновляет credentials. |
| Пакет GETCONF с тем же identity | handle_existing пропускает reconnect replacement, затем проверяет ReplayState и обрабатывает пакет существующей HotSession. | Payload обрабатывается через control_loop job; App.sessions сохраняет тот же Session. |
| GETCONF с другой generation/salt или password на том же endpoint | getconf_reconnect_action_hot возвращает Replace; старый HotSession удаляется (включая индексы/route и cancel token), затем создаётся новая HotSession с новым id и входящей generation/salt; отправляются SessionClosed, SessionCreated, Payload. | ControlEvent-очередь обрабатывает успешно поставленные события по FIFO: старый id удаляется, новый id вставляется; затем новый Payload проходит admission. |
| DISCONNECT | После команды DisconnectPassword engine сначала отправляет OK requester_session_id, затем удаляет requester HotSession и все остальные HotSession с тем же password. Это прямо следует из session_is_disconnected_password: session_id == requester_session_id ИЛИ session_password == target_password; удаление идёт через remove_slot_with_reason. | handle_disconnect сначала авторизует requester, ставит команду, затем сам удаляет подходящие App.sessions и отменяет их tokens. SessionClosed от dataplane позднее может прийти для уже удалённых public записей и стать no-op. |
| DropSession / DropPassword / credential removal | Команда удаляет HotSession через remove_slot_with_reason; тот очищает индексы/route, сбрасывает has_tunnel, отменяет token, отправляет SessionClosed. | Отдельные control-plane helpers нередко сразу удаляют App.sessions и отменяют token, не ожидая SessionClosed. |
| Idle janitor | При успешной команде DropSession engine удаляет HotSession. | prune_public_sessions сначала отправляет DropSession, затем удаляет public запись; неактивная сессия удаляется и без tunnel, и с tunnel по разным TTL. |

Примечание к DISCONNECT: команда сохраняет requester только для отправки подтверждения; после этого dataplane также удаляет requester session. Не трактовать requester как сохраняемую сессию.

#### Порядок событий и очереди

- Control event channel: bounded Tokio mpsc capacity 1024. Dataplane вызывает try_send для SessionCreated, Payload и SessionClosed; ошибки игнорируются.
- Для одного успешного вызова publish_created_session порядок строго SessionCreated → Payload. Для замены на том же endpoint отправка в том же sender идёт SessionClosed → SessionCreated → Payload.
- Control loop обрабатывает SessionCreated/SessionClosed последовательно, но Payload/Ingress события превращает в отдельные задачи через Semaphore(128); обработка payload может идти параллельно и не гарантирует завершение в порядке поступления.
- Dataplane command queue по умолчанию имеет capacity 4096 (конфиг ограничивается снизу 16); DataplaneHandle::try_send возвращает ошибку при заполненной очереди. Это отдельная очередь от control events.
- Несколько control-plane путей намеренно игнорируют ошибки command(): drop_password_sessions, drop_exact_session, purge_stale_password_sessions, purge_replaced_worker_sessions и prune_public_sessions. Они удаляют App.sessions даже если DropSession/DropPassword не попал в dataplane queue. В таком случае HotSession может остаться без public registry; engine idle maintenance удаляет setup-сессии после 15 секунд без входящих пакетов, а с tunnel registration — после 10 часов без входящих пакетов (входящий трафик обновляет last_inbound_ms). Это dataplane orphan TTL; он не совпадает с public ghost TTL (120 секунд для authenticated App.sessions и 30 секунд для setup), см. §9.6.
- Обратная сторона: если control event queue заполнена, SessionCreated/SessionClosed/Payload могут теряться независимо друг от друга. Потеря Payload после успешного SessionCreated оставляет public setup-session без GETCONF; потеря SessionCreated при доставленном Payload даёт обработку GETCONF через Arc<Session>, не зарегистрированный в App.sessions; потеря SessionClosed оставляет ghost public entry до prune. Это конкретные последствия отдельных try_send, а не утверждение, что очередь регулярно переполняется.
- PUBLIC_SESSION_LIMIT = MAX_ACTIVE_SESSIONS + 256 (3328 против 3072); нормальный лимит public registry выше dataplane session limit, поэтому штатное ограничение не должно отбрасывать сессии при согласованных реестрах.
- Дополнительная ветка при несогласованных реестрах: control_loop для SessionCreated сначала вызывает prune_public_sessions, затем вставляет новую public Session только если App.sessions.len() < PUBLIC_SESSION_LIMIT. Если после prune лимит всё ещё достигнут (overflow cleanup удаляет только setup sessions без tunnel и может не найти достаточного числа кандидатов), событие SessionCreated просто не регистрирует public Session; ProtocolCommand::DropSession для только что созданной HotSession не отправляется. Такая HotSession остаётся dataplane orphan до собственного idle timeout/другой команды. Это отдельный от потерянного SessionCreated путь рассинхронизации.

#### Обнаруженный identity invariant: password в Session и HotSession

Session.password — неизменяемый String, задаваемый в Session::new. set_public_epoch обновляет только generation_id и session_salt. В то же время ProtocolEngine::update_epoch обновляет HotSessionCold.password, generation_id и session_salt.

При reconnect replacement ветка handle_existing создаёт новую HotSession с прежним cold.password и прежним key, хотя входящий GETCONF identity может отличаться по password (это явно включено в условие Replace). Если последующий handle_getconf авторизует переданный password и отправит UpdateEpoch, engine обновит cold.password, но связанный public Session.password останется прежним. Тогда:
- HotSession и Session расходятся по password;
- session_epoch_identity и control-plane фильтры продолжают видеть старый password;
- операции, ищущие public sessions по новому password (например, drop_password_sessions и password epoch cleanup), могут не найти эту Session до последующего dataplane SessionClosed/другого удаления.

Это подтверждённая несогласованность полей при достижении ветки с изменившимся password; **не доказано**, что штатный клиентский протокол намеренно использует такой reconnect. Требуется отдельное решение по инварианту: либо password immutable и reconnect с другим password должен быть отклонён/создан как полностью новая public Session, либо password должен безопасно обновляться и в public Session. Нельзя исправлять это в рамках структурного перемещения без согласования поведения и тестов. Дополнительное последствие: flush_traffic ищет DB destination по immutable Session.password, а не по HotSessionCold.password. Если такой reconnect происходит, traffic counters могут быть начислены старому password/slot, хотя HotSession уже авторизована по новому password. Это условный риск, следующий из подтверждённого рассогласования identity.

#### Недостающие тесты переходов

Существующий duplicate handshake test проверяет замену HotSession на том же endpoint и наличие SessionCreated ×2, Payload ×2, SessionClosed ×1. Он не проверяет:
- saturation control event queue и каждый вариант частично доставленной тройки событий;
- saturation dataplane command queue и последствия игнорирования command error;
- согласованность App.sessions с engine после DROP/DISCONNECT/epoch replacement;
- изменение password при GETCONF reconnect и равенство public Session.password и HotSessionCold.password;
- гонку SessionClosed/SessionCreated с janitor или control-plane DropSession;
- повторную отправку/восстановление потерянных lifecycle events.

Для декомпозиции: сначала сохранить lifecycle behavior без изменений и добавить тесты на переходы/идентичность; затем отдельно согласовать исправление delivery/error semantics. Не менять размеры очередей, порядок команд, поведение reconnect или password mutability одновременно с переносом модулей.


#### GETCONF: DB/public state и dataplane commands не являются одной атомарной операцией

По фактическому handle_getconf (protocol.rs, строки 4567–5030):

- Внутри per-password epoch lock и DB write scope epoch.admit может изменить App password epoch; set_public_epoch обновляет public Session generation/salt; worker_id/desired_stream_count также записываются в Session. В том же DB scope могут меняться IP и persistence revision.
- Вызовы purge_stale_password_sessions и purge_replaced_worker_sessions ставят DropSession commands, игнорируя ошибки try_send, и удаляют соответствующие App.sessions entries независимо от того, дошла ли команда до engine.
- После выхода из DB scope handle_getconf последовательно ставит UpdateEpoch, затем SetAuthoritativeEpoch; ошибки этих команд propagates через ?. Это две отдельные enqueue операции, не транзакция: первая может попасть в очередь, вторая — нет. Public epoch/DB changes к этому моменту уже выполнены.
- При carrier activation public Session.tunnel_ip/has_tunnel обновляются до enqueue ActivateTunnel. Если ActivateTunnel не попал в queue, public state может говорить has_tunnel=true при отсутствии RouteTable registration в engine.
- ControlWriter::write асинхронно обёртывает command(SendPlain), который только делает try_send; успешный return не означает, что response уже отправлен UDP.

Это подтверждённая частичная последовательность side effects при bounded queue failure. Повторный GETCONF может повторить операции, но нельзя считать, что все промежуточные состояния автоматически откатываются. Characterization tests должны искусственно заполнить command queue перед каждым enqueue boundary и зафиксировать DB, App.sessions, HotSession, RouteTable и client response state. Не менять порядок/rollback semantics при переносе.



### 9.6. Аварийный перезапуск dataplane и восстановление

Первоначальная проверка выполнялась по dataplane.rs SHA 4a058710c07a2f41ca1a6ee8a0fc415279a1efdb, protocol.rs SHA ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8 и main.rs SHA 68a5e48cbb3193e15f5054bca28dbed85b23e0a5. В текущем snapshot protocol.rs имеет SHA 7efeb54a7706e57e3a8b612eb77a33c03014483d; dataplane.rs и main.rs в проверенном source manifest не изменились.

#### Что реально перезапускается

- dataplane::spawn создаёт один OS thread, один Tokio current-thread runtime, один command_rx и один DataplaneHandle.
- После первого успешного запуска последующие ошибки/panic внутри run_dataplane перехватываются внешним catch_unwind; supervisor ждёт backoff (1–30 секунд) и повторно вызывает run_dataplane в том же thread/runtime.
- На каждой попытке заново создаётся TokioIo и вызывается logic_factory(), который создаёт новый ProtocolEngine.
- SESSION_ID_COUNTER и ROUTE_REGISTRATION_COUNTER — module-static AtomicU64; они не принадлежат ProtocolEngine и не сбрасываются при его внутреннем restart. Поэтому в рамках одного процесса новые HotSession получают новые session IDs, а новые registrations — новые registration IDs. Полный process restart сбрасывает эти счётчики.
- command_rx и command_tx не пересоздаются: receiver передаётся в run_dataplane по &mut и остаётся у supervisor между попытками. Поэтому очередь dataplane-команд переживает внутренний restart.
- Первичная ошибка до первого успешного старта не приводит к такому retry loop: spawn возвращает ошибку запуска.
- Status watch обновляется после окончательного выхода supervisor, а не на каждой внутренней попытке. Пока dataplane восстанавливается, main не получает отдельного status event о каждом падении.

#### Что сохраняется и что теряется

| Состояние | После внутреннего restart | Основание |
|---|---|---|
| App, DB, App.sessions, password_epochs, web/control tasks | Сохраняются | Это объекты внешнего процесса Tokio; ProtocolRuntime/control_loop не перезапускаются supervisor-ом dataplane. |
| ControlEvent channel и control_loop receiver | Сохраняются | Создаются один раз в protocol::start; receiver живёт в отдельной Tokio task. |
| Dataplane command queue | Сохраняется, включая команды, ожидающие во время backoff | command_rx живёт вне restart loop. |
| ProtocolEngine.sessions / Slab, by_peer, by_id | Полностью теряются | ProtocolEngine::new создаёт пустые Slab и HashMap при каждой попытке. |
| RouteTable, replay windows, RTP/SRTP state, per-session counters and tunnel registrations | Теряются | Создаются заново в ProtocolEngine::new; reconstruction из App.sessions отсутствует. |
| Credentials snapshot | Восстанавливается | logic_factory читает latest_engine_state(), содержащий CREDENTIALS_SNAPSHOT. |
| EPOCHS_SNAPSHOT | Восстанавливается только как HashMap password → EpochValue(last_seen_ms) | Snapshot не хранит generation_id/session_salt и не содержит HotSession. Это cache активности, не session restore. |
| App.sessions entries от старого engine | Остаются до control event или public janitor | Внутренний restart не вызывает drop_all_sessions, SessionClosed для всех старых сессий или очистку App.sessions. |

**Следствие:** после успешного внутреннего restart dataplane пуст, но public App.sessions ещё содержит Arc<Session> старого engine. Эти записи становятся ghost sessions; старые tunnel routes и replay/RTP state в новом engine отсутствуют. При новом handshake создаётся новая HotSession с новым session id, а старая public запись не сопоставляется с ней автоматически.

#### Срок жизни public ghost — не 10 часов

Важно различать два таймера:
- HotSession authenticated idle timeout — 10 часов; это dataplane maintenance для живого engine.
- Public ghost TTL — 120 секунд для Session с has_tunnel=true и 30 секунд для setup Session без tunnel. Это проверяется тестом public_auth_ghost_ttl_is_two_minutes и функцией public_session_is_stale.
- session_janitor работает каждые 5 секунд и удаляет stale public entry, отменяя её CancellationToken. Поэтому при отсутствии дальнейших обновлений старый authenticated App.sessions entry очищается примерно через 2 минуты после последнего public last_seen, а не через 10 часов. Возможна дополнительная задержка до следующего тика janitor.
- Если уже поставленные в ControlEvent queue старые Payload события будут обработаны после падения, они могут обновить состояние старой Session; отсчёт TTL тогда фактически пойдёт от последнего такого события.

10-часовой HotSession TTL из §9.5 относится к противоположной ситуации — HotSession осталась в живом engine, хотя её App.sessions запись была удалена из control plane. Он не описывает ghost App.sessions после потери engine.

#### Очереди при падении и повторном запуске

- ControlEvent queue создаётся один раз в protocol::start и не очищается при dataplane restart. Уже поставленные SessionCreated, SessionClosed, Payload и другие ControlEvent могут быть обработаны control_loop после того, как старый ProtocolEngine уже исчез.
- Это может временно зарегистрировать в App.sessions SessionCreated от уже потерянной HotSession; последующий Payload может пройти control обработку, хотя новый engine не содержит session_id. Событие не маркировано engine-generation ID, поэтому control_loop не отличает старое событие от события нового экземпляра.
- Dataplane command queue также остаётся общей. Команды, отправленные во время backoff, сохраняют FIFO порядок и будут обработаны новым ProtocolEngine после запуска.
- Session-targeted команды старого engine (например, SendPlain, ActivateTunnel, InjectTun, UpdateEpoch, DropSession) не найдут старый session_id в новом by_id и обычно станут no-op. Глобальные команды (например, ReplaceCredentials, SetAuthoritativeEpoch, DropPassword, BroadcastPlain) могут примениться к новому engine. Это различие важно для проверки последовательности queued commands.
- Во время backoff очередь продолжает принимать команды, пока не заполнится; после заполнения try_send возвращает ошибку. Callers, игнорирующие эту ошибку, теряют соответствующую команду. Это уже описанный в §9.5 риск, но restart увеличивает окно, в котором он может проявиться.
- При внутреннем restart нет восстановления session IDs, маршрутов или регистрации tunnel на основе App.sessions. Публичная запись сама по себе не может восстановить dataplane state.

#### Полный restart процесса

Полный restart Shod отличается от внутреннего restart dataplane: создаются новые App и ProtocolRuntime, in-memory App.sessions/password_epochs и обе очереди пусты; credentials заново строятся из DB. Активные клиентские сессии и dataplane routes не восстанавливаются из БД. Клиенты должны пройти новое подключение/GETCONF. Это не persistent-session архитектура.

#### Недостающие тесты и безопасный следующий шаг

В dataplane.rs не обнаружены тесты, которые симулируют panic/error после первого успешного запуска и проверяют повторное создание logic при сохранении command_rx. В protocol.rs есть тесты TTL и lifecycle отдельных переходов, но нет интеграционного теста restart boundary.

До декомпозиции Session/lifecycle следует добавить тесты без изменения runtime semantics:
1. Успешный запуск → создание сессии → принудительная ошибка/panic → новый ProtocolEngine: новый engine пуст, старый public Session удаляется janitor-ом в пределах public ghost TTL, CancellationToken отменяется.
2. Команда с session_id старого engine в очереди во время backoff: зафиксировать ожидаемый no-op в новом engine.
3. Глобальные команды в очереди во время backoff: зафиксировать, какие команды должны примениться к новому engine и в каком FIFO порядке.
4. Старые ControlEvent в общей очереди: определить, должны ли они обрабатываться или отбрасываться по engine generation; сейчас generation marker отсутствует.
5. Проверить, что после restart новый клиент может заново создать маршрут, а старый route не остаётся в новом RouteTable.

Пока не менять supervisor, queue semantics, snapshots, ghost TTL или Session lifecycle. Сначала зафиксировать текущую семантику тестами, затем отдельно согласовать желаемую политику восстановления.

### 9.7. CancellationToken, in-flight handlers и дополнительные пути удаления

Первоначальная проверка выполнялась по protocol.rs SHA ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8, dataplane.rs SHA 4a058710c07a2f41ca1a6ee8a0fc415279a1efdb и 23 Rust-файлам rust-server/src. Текущий protocol.rs имеет SHA 7efeb54a7706e57e3a8b612eb77a33c03014483d; полный поиск всех Rust-файлов в рамках этой проверки не повторялся.

#### Session.cancel_token сейчас не управляет задачами

- Session::new создаёт CancellationToken и сохраняет его в публичной Session.
- Все найденные обращения к этому полю — создание токена и вызовы cancel() при удалении/замене Session. В проверенных 23 файлах исторического snapshot нет clone(), cancelled().await, is_cancelled() или иного чтения Session.cancel_token.
- Токен не передаётся в process_control_payload_event, process_ingress_before_tunnel_event, process_control_payload, handle_getconf либо в создаваемые ими задачи.
- Поэтому вызовы cancel() сейчас не отменяют фоновые/выполняющиеся session handlers. Поиск не доказывает, что поле не используется внешним потребителем за пределами rust-server/src; в самом серверном исходном дереве потребителя нет.
- Не путать его с отдельным DataplaneHandle.cancel_token: тот действительно читается run_dataplane через is_cancelled()/cancelled() и завершает dataplane loop при штатном shutdown.

#### Гонка удаления Session с уже запущенным handler

control_loop обрабатывает Payload и IngressBeforeTunnel так:
1. Получает permit из Semaphore(128).
2. Запускает отдельную Tokio task.
3. Task ищет App.sessions по session_id и клонирует Arc<Session>.
4. Затем вызывает async обработчик.

Если Session удаляется после шага 3, task сохраняет собственный Arc и продолжает обработку. Удаление записи из DashMap и cancel() токена не прерывают уже запущенный handler. В частности, такой handler может продолжить GETCONF/ensure_control_tunnel, менять public Session state и ставить dataplane commands после того, как запись удалена из App.sessions. Команды, адресованные уже удалённому/старому session_id, могут стать no-op в engine; глобальные команды и DB side effects требуют отдельной проверки по конкретному пути.

Это не доказывает некорректность каждого такого interleaving: для некоторых операций handler может законно завершаться после disconnect. Но текущий CancellationToken не обеспечивает cancellation barrier и не защищает от post-removal side effects.

#### SessionCreated/SessionClosed и dataplane restart

- ControlEvent channel и control_loop создаются один раз в protocol::start, вне dataplane restart loop.
- У событий нет engine-generation ID. После restart старый SessionCreated может быть обработан control_loop и снова добавить public Session, хотя соответствующий HotSession уже потерян.
- Payload/Ingress события превращаются в задачи, которые позднее повторно ищут Session в App.sessions. Если старый SessionCreated успел зарегистрироваться, старый Payload может быть обработан даже после перезапуска engine.
- SessionClosed удаляет public запись по session_id и отменяет token, но не может отменить уже запущенную задачу, которая ранее клонировала Arc<Session>.
- Новый ProtocolEngine не отправляет событие «старое поколение engine завершено» и не инвалидирует события общей ControlEvent queue.

#### Дополнительная ветка удаления при overflow

В prune_public_sessions обычный stale path ставит DropSession в dataplane queue, затем удаляет App.sessions entry. Но overflow path отличается:
- Если App.sessions превышает PUBLIC_SESSION_LIMIT, выбираются setup-сессии без tunnel, начиная с наиболее старых last_seen.
- Эти записи удаляются из App.sessions и их cancel_token отменяется, но ProtocolCommand::DropSession не отправляется.
- Если соответствующая HotSession ещё существует, она остаётся в engine без public registry до собственного idle cleanup (15 секунд без входящих пакетов для setup-сессии) либо до другой команды/перезапуска.
- При согласованной работе лимиты dataplane/public registry (3072/3328) делают штатное достижение overflow маловероятным. Но старые SessionCreated events после restart и потерянные lifecycle events могут нарушать согласованность реестров; поэтому ветку нельзя считать эквивалентной обычному stale path.

#### Штатное завершение процесса и внутренний restart

- ProtocolRuntime::shutdown aborts control_task, затем вызывает DataplaneRuntime::shutdown.
- DataplaneHandle::shutdown отменяет собственный dataplane CancellationToken, выставляет shutdown flag и пытается отправить Shutdown command. Dataplane loop завершает работу; supervisor выходит без внутреннего retry.
- В main после protocol_runtime.shutdown вызывается drop_all_sessions. Этот вызов идёт после попытки остановить dataplane, но завершение OS thread не гарантировано: DataplaneRuntime::shutdown ждёт join не более 1 секунды; если поток не завершился, пишет shutdown timed out, возвращает Ok(()) и оставляет JoinHandle без join. Поэтому нельзя утверждать, что engine во всех случаях уже уничтожен, а receiver закрыт. В обычном успешном завершении supervisor выходит, receiver уничтожается и DropSession-команды, отправленные позже, не доставляются; при shutdown timeout состояние требует отдельной проверки.
- DataplaneHandle::shutdown сначала отменяет CancellationToken и выставляет shutdown flag, затем пытается поставить RuntimeCommand::Shutdown. Если очередь полна или закрыта, ошибка отправки намеренно превращается в Ok(()); завершение в норме инициируется cancellation/flag, а не гарантированной доставкой Shutdown command.
- В run_dataplane tokio::select! имеет biased; и первым проверяет cancel_token.cancelled(), а цикл дополнительно ограничен !shutdown. Поскольку shutdown отменяет token до отправки Shutdown, при следующем select cancellation выигрывает у command_rx.recv(); уже поставленные ProtocolCommand могут остаться необработанными и быть потеряны при уничтожении receiver. Следовательно, нельзя считать, что очередь команд дренируется до shutdown.
- В конце run_dataplane выполняется ограниченный flush: SHUTDOWN_FLUSH_SYSCALLS = 16 — это лимит итераций/syscall batches, а не число datagrams. Один sendmmsg batch берёт не более MAX_DATAGRAMS = 32 pending slots; теоретический максимум при полном успешном batch — до 512 datagrams, но flush может завершиться раньше при WouldBlock/ENOBUFS/частичной отправке. TUN flush циклический, но также может завершиться на WouldBlock или fatal error. Это не гарантирует drain всей pending IO очереди.
- При внутреннем restart ProtocolRuntime и control_loop не завершаются; поэтому process shutdown cleanup path не выполняется.

#### Потеря последних traffic counters при engine restart/shutdown

- HotSession публикует накопленные up_total/down_total в public Session и global counters через publish_counters.
- В штатном режиме publish_counters вызывается из ProtocolEngine::on_tick раз в SESSION_MAINTENANCE_INTERVAL_MS = 1 000 ms, а также при remove_slot_with_reason для конкретной удаляемой сессии.
- При panic/error внутреннего dataplane restart текущий ProtocolEngine уничтожается без вызова remove_slot_with_reason для всех оставшихся HotSession и без финального прохода publish_counters. Новая логика создаётся с пустым Slab.
- При полном shutdown ProtocolRuntime также не вызывает финальную публикацию counters для всех HotSession перед уничтожением engine. main вызывает flush_traffic уже после ProtocolRuntime::shutdown; эта функция читает опубликованные Session.up_bytes/down_bytes, а не недоступные после drop engine up_total/down_total.
- Следовательно, трафик после последнего успешного maintenance tick и до panic/shutdown может не попасть в public Session counters и DB traffic flush. При исправной работе tick интервал номинально до 1 секунды; при задержке event loop верхняя граница не гарантируется. При обычном удалении сессии через remove_slot_with_reason финальная публикация выполняется.
- Это отдельный accounting risk, не исправлять его вместе с переносом Session или изменением restart semantics. Нужен тест, который создаёт непубликованный delta, принудительно завершает engine и проверяет, сохраняется ли/теряется ли delta в текущем поведении.

#### Выводы и тесты перед декомпозицией

1. Session.cancel_token — неиспользуемый внутри rust-server/src сигнал. Не удалять его в рамках структурного перемещения: сначала проверить публичность/внешние потребители и отдельно решить, нужен ли реальный cancellation contract.
2. Если токен должен отменять handlers, потребуется передавать его в session tasks и явно выбирать cancellation в async операциях. Простого cancel() при удалении недостаточно.
3. Добавить тест на удаление Session после клонирования Arc, но до завершения GETCONF/Ingress handler; зафиксировать разрешённые side effects после удаления.
4. Добавить тесты старого SessionCreated/Payload/SessionClosed, поступивших после смены engine generation; решить, должны ли события иметь generation ID и отбрасываться.
5. Добавить тест overflow path: публичная setup-запись удалена, dataplane HotSession остаётся, затем удаляется idle maintenance.
6. Отдельно проверить DropSession для overflow path и для SessionCreated, отвергнутого из-за PUBLIC_SESSION_LIMIT; определить обработку command queue errors. Не менять поведение без согласования.
7. Для декомпозиции оставить Session, ControlEvent/control_loop и dataplane supervisor раздельными этапами. Не совмещать перенос типов с изменением cancellation, queue delivery или restart-generation semantics.


### 9.8. Field-level карта ProtocolEngine: первая итерация

Проверено по protocol.rs SHA 7efeb54a7706e57e3a8b612eb77a33c03014483d, включая объявление ProtocolEngine (строки 1689–1736), конструктор и все методы его impl/DataplaneLogic impl. Реализация ReplayState вынесена отдельно и не меняет ownership ProtocolEngine. Это карта владельца и основных операций, а не окончательная формальная матрица каждого чтения/записи.

| Группа полей | Поля | Основные операции | Граница/риск |
|---|---|---|---|
| Hot-session registry | sessions, by_peer, by_id, routes, stale_slots | create/place/remove, UDP lookup, activate/update epoch, TUN route lookup, compaction, idle cleanup | Изменение любого индекса требует согласованного обновления Slab slot, endpoint, session ID и RouteTable slot. Compaction меняет slots и обновляет все индексы/route endpoints. |
| Credentials and engine epochs | credentials, epochs, epoch_sweep_active | admission, ReplaceCredentials, SetAuthoritativeEpoch, UpdateEpoch, sweep, snapshot publication | credentials — immutable Arc snapshot; epochs — только engine activity cache last_seen_ms, не App PasswordEpochState. |
| Stream reconciliation | stream_repairs, stream_inventory, stream_actions, stream_missing_scratch, stream_inventory_dirty, last_stream_reconcile_ms, last_stream_inventory_resync_ms | activate/remove/update desired count, periodic reconcile, repair/alive send, memory compaction | Identity ключуется password + generation + salt; inventory ссылается на Slab slots и HotSession. Перенос отдельно от HotSession/RouteTable потребует API/снимка, иначе возможны устаревшие slots. |
| DTLS admission | dtls_handshakes, dtls_negotiated | DTLS handshake, negotiated SRTP keys, legacy admission fallback, 10-second TTL cleanup | EndpointKey maps ограничены через insert_bounded_endpoint и очищаются на maintenance tick. DTLS и legacy admission используют общие credentials/HotSession creation. |
| Fragmentation/reassembly | reassembler, next_frag_packet_id | ingress fragment reassembly; downlink fragment emission | Reassembler — тип из shared/wire_protocol.rs, mutable engine-owned instance. Peer key строится из tunnel IP (или session ID); packet ID счётчик wrapping u16. Нужна проверка при переносе wire helpers и сохранение identity/TTL/slot limits. |
| Scratch and random state | setup_scratch, rng | setup packet decrypt/parse; outbound RTP wrapping and stream-control packet generation | Scratch buffer повторно используется синхронно в dataplane callback; RNG общий для всех session output в engine. Не делать его глобальным или разделяемым без отдельного performance/concurrency решения. |
| Time and maintenance | started, batch_now, monotonic_ms, wall_now, last_session_maintenance_ms, last_epoch_sweep_ms, last_memory_compact_ms | begin_batch, tick, TTL, RTP timestamps, route selection, counters and cleanup | В engine одновременно используются monotonic elapsed milliseconds и wall-clock seconds/ms; не взаимозаменять их при переносе. batch_now — один Instant на batch, используемый RouteTable/RTP/reassembly. |
| Diagnostics and counters | stream_debug_active, debug_enabled, dpi_enabled, dpi_sample_counter, dpi_last_sample_ms, syscalls_enabled, last_io_counters, uplink_source_drops, last_uplink_source_log_ms, unauthenticated_setup_logged, last_unauthenticated_setup_log_ms, global_up, global_down | tick feature gates, packet sampling, counter publication, IO error event, rate-limited logs | Часть данных feature-gated; global counters принадлежат App через Arc<AtomicU64>; IO counters приходят из TokioIo и публикуются через static GLOBAL_IO_COUNTERS/ControlEvent. |
| Setup admission budget | setup_budget | handle_unknown_legacy, DTLS admission; reset each tick | Ограничивает работу по неизвестным endpoint между ticks; начальное значение в constructor вдвое больше обычного tick budget. |
| Memory gauges/compaction | memory_compact_pending | set on removal, periodic compaction, explicit CompactMemory | Compaction перестраивает Slab slots, endpoint indexes и RouteTable references; это не автономная операция HashMap shrink. |

Подтверждённое поле без чтения: io_metrics_enabled объявлено и инициализируется, затем присваивается в on_tick в зависимости от diagnostics feature, но по полному поиску в protocol.rs нигде не читается. Это мёртвое/устаревшее состояние в текущем файле; не удалять в рамках декомпозиции без проверки внешнего cfg/макросного контекста и отдельного согласования.

Неочевидные внешние зависимости ProtocolEngine:
- RouteTable находится в rust-server/src/tun/tun_device.rs (SHA 35989a79f1dfe2476a897f5045f1a63535269c69). Engine владеет им и вызывает register/unregister/update_slot/select_packet. Внутренний ClientRoute содержит endpoint list, token buckets, cursor, per-flow state and eviction counter. Выбор потока зависит от packet flow key, sticky small-UDP window, burst window, bulk UDP policy, token refill и flow TTL. При Slab compaction RouteTable slot refs переписываются через update_slot.
- PacketOutput объявлен в rust-server/src/transport/tokio_io.rs (SHA 02728b1ec6b6e902d8d3e0c68077facf4dd3a5ac); ProtocolEngine получает generic sink в DataplaneLogic callbacks, а реальная реализация — PacketSink. Контракт включает client headroom, prioritized/client UDP send, request flush и TUN write. PacketSink — краткоживущий mutable borrow над очередями/пулом TokioIo, а не самостоятельный владелец ресурсов.
- Очереди и буферы определены совместно с rust-server/src/packet/packet.rs (SHA 808a6b6491d90bd75d9772bc233cba54dbdce934): PACKET_CAPACITY=2048, UDP_TX_SLOTS=1024, TUN_TX_SLOTS=512, TUN_MTU=1500, PacketPool capacity = 1536 buffers. TokioIo держит свободные/pending UDP и TUN slots, shared PacketPool и per-client in-flight counters. UDP PacketSink сохраняет 32 control slots; data headroom ограничивается fair-share и числом streams (10 packets/stream heuristic, clamp 64..available). Priority sends вставляются перед обычными client data и запрашивают urgent flush; обычные sends учитываются в per-client in-flight. TUN write сначала пытается синхронную запись, при WouldBlock/ENOBUFS ставит packet в bounded TUN queue. Это реальный backpressure boundary: PacketOutput bool означает принятие/отказ на enqueue/write, а не гарантированную отправку в сеть/TUN.
- Это abstraction boundary между packet logic и IO queue/pool; извлечение send helpers должно сохранить его, а не зависеть напрямую от внутренностей TokioIo.
- Reassembler и fragment_packet находятся в shared/wire_protocol.rs (SHA 2ac9ed2474995531fe6b3ec6a3bd68e09a5916e8). Reassembler имеет 512 slots, максимум 8 probes и TTL 300 ms; входные fragments проверяются по длине/заголовку, дедуплицируются битовой маской и склеиваются в callback. Отдельный ShardedReassembler существует, но помечен allow(dead_code); ProtocolEngine использует обычный mutable Reassembler, не sharded wrapper.
- Тесты этих границ живут в соседних файлах: RouteTable tests в tun_device.rs проверяют registration exactness, slot compaction, IPv4/IPv6 lookup, flow pinning/rotation and throughput scenarios; wire_protocol.rs tests проверяют fragmentation roundtrip, max size, duplicate fragments, timeout recovery, peer isolation and inconsistent lengths. Это не заменяет тест интеграции этих компонентов с ProtocolEngine.

### 9.9. Shutdown queue ordering: дополнительный подтверждённый риск

- ProtocolRuntime::shutdown abort-ит control_loop task и ждёт её максимум 500 ms, но результат timeout игнорируется; после этого функция всё равно вызывает dataplane shutdown. Если control_loop находится в длительном синхронном участке и не завершилась за 500 ms, её завершение не подтверждено к моменту dataplane shutdown/main traffic flush.
- DataplaneHandle::shutdown сначала вызывает cancel_token.cancel() и выставляет shutdown flag, и только потом пытается enqueue RuntimeCommand::Shutdown.
- В run_dataplane цикл проверяет shutdown flag/token; внутри tokio::select! стоит biased; и cancellation branch расположен перед command_rx.recv(). После отмены token эта ветка становится готовой и выигрывает у очереди команд.
- Следовательно, уже принятые ProtocolCommand не гарантированно будут обработаны перед выходом. Если Shutdown command не поставился из-за Full/Closed, это не меняет результат; если поставился, cancellation всё равно может завершить loop раньше обработки команды.
- На выходе выполняется только ограниченный UDP/TUN pending IO flush; очередь логических ProtocolCommand не дренируется. Оставшиеся команды будут уничтожены вместе с receiver при завершении supervisor. При shutdown timeout поток может продолжить работу после возврата из shutdown, поскольку join не был завершён.
- Это отдельная семантика штатного shutdown, не смешивать с internal restart. Нужны characterization tests для: заполненной command queue, нескольких уже принятых команд перед shutdown, успешной/неуспешной отправки Shutdown, задержанного callback/IO и join timeout. Не менять порядок отмены/дренирования без отдельного решения.


### 9.10. DTLS handshake и его связь с ProtocolEngine

Проверено по shared/dtls.rs SHA 407915f519923b70473d48a936c663b98109f222 (2 790 строк) и protocol.rs SHA 7efeb54a7706e57e3a8b612eb77a33c03014483d; реализация shared/dtls.rs в проверенном snapshot не изменилась.

- В main.rs shared/dtls.rs подключён как общий crate module; protocol.rs обращается к нему через crate::dtls. В этом файле реализованы и DTLS client, и DTLS server; ProtocolEngine использует именно DtlsServerHandshake.
- DtlsServerHandshake хранит сертификат, server/client random, handshake state/sequence, transcript, handshake reassembler, ephemeral key, group, master secret, EMS flag, record keys/protectors, SRTP keys, входящие application data и последний flight. Это полноценное отдельное состояние handshake, не часть HotSession.
- ProtocolEngine хранит `dtls_handshakes: HashMap<EndpointKey, (DtlsServerHandshake, Vec<u8>, u64)>` и `dtls_negotiated: HashMap<EndpointKey, (DtlsSrtpKeys, Vec<u8>, u64)>`. `handle_dtls` обновляет timestamp handshake-записи при каждом входящем пакете; поэтому её 10-секундный TTL — idle TTL. Для negotiated-записи timestamp задаётся при вставке и при повторной отправке cached flight не обновляется; её 10-секундный TTL отсчитывается от вставки. Обе таблицы очищаются на maintenance tick с периодом 1 секунду.
- handle_unknown_legacy сначала пытается найти negotiated DTLS keys для EndpointKey (с fallback на peer + local_ip=None), проверяет входящий legacy packet и password, затем создаёт HotSession. В случае DTLS пути client_cipher_key используется для входящего decode, server_cipher_key передаётся как out_key для исходящего wrap. Таким образом, DTLS admission и legacy HotSession creation связаны одним endpoint и credentials snapshot.
- Для нового handshake handle_dtls вызывает DtlsServerHandshake::new(); этот конструктор вызывает DtlsCertificate::generate() на каждый новый handshake. Генерация создаёт новый ECDSA P-256 key pair и self-signed certificate с 30-дневным сроком действия. В текущем ProtocolEngine не найден общий cached certificate или factory injection. Это означает, что certificate fingerprint меняется между новыми handshake; если клиентский путь использует pin_fingerprint для постоянного pin сервера, совместимость требует отдельной проверки. Стоимость генерации также измерить отдельно; не менять при переносе.
- DtlsServerHandshake::new() генерирует сертификат, random и начальное состояние; with_certificate существует как отдельная точка внедрения готового сертификата, но текущий protocol path её не использует. DTLS endpoint maps ограничены DTLS_TABLE_LIMIT = 1024 на map; при local_ip fallback negotiated key может быть записан как для точного EndpointKey, так и для peer + None.
- shared/dtls.rs содержит собственные unit tests: RFC5764 client/server SRTP key exchange, application data roundtrip, fingerprint mismatch, forged server flight rejection, BoringSSL wire compatibility for ClientHello and use_srtp, deterministic ClientHello rebuild, RFC7983 multiplexing boundaries, truncated ClientHello rejection, extension mutation and ClientHello random extraction. Эти тесты покрывают crypto/handshake primitives, но не интеграцию ProtocolEngine endpoint maps, 10-second expiry, DTLS-to-legacy admission, HotSession creation или mixed DTLS/legacy endpoint fallback.

**Граница декомпозиции:** DTLS protocol implementation остаётся в shared/dtls.rs и используется несколькими consumers как общий протокол. Не переносить её внутрь protocol.rs. В ProtocolEngine оставить orchestration: endpoint lookup, bounded handshake/negotiated maps, timeout cleanup, PacketOutput flight delivery, credentials match and HotSession creation. Если потребуется вынести orchestration в отдельный модуль, передавать ему явно типы/функции shared::dtls, а не дублировать handshake/crypto implementation.



### 9.11. Head-of-line blocking внутри control_loop

Повторно проверен control_loop (protocol.rs, строки 3960–4078). Обнаружена важная связь между semaphore и bounded ControlEvent queue:

- CONTROL_TASK_CAPACITY = 128. При обработке каждого Payload или IngressBeforeTunnel control_loop выполняет jobs.clone().acquire_owned().await прямо внутри serial receive loop, до перехода к следующему receiver.recv().
- Когда все 128 permits заняты, control_loop перестаёт читать ControlEvent queue и ждёт освобождения permit. В этот момент не обрабатываются не только новые Payload/Ingress, но также SessionCreated, SessionClosed, StreamRepair и IoCounters.
- ControlEvent queue имеет capacity 1024. Dataplane producers используют try_send и игнорируют ошибки. Поэтому медленные/зависшие control handlers могут вызвать head-of-line blocking, затем заполнение очереди и потерю любых видов ControlEvent, включая lifecycle events. Это связывает длительность DB/control handler с dataplane session lifecycle.
- После получения permit обработка Payload/Ingress запускается отдельной task; сама task позже ищет App.sessions. Значит, serial loop гарантирует порядок dequeue только до момента запуска tasks, но не завершение handlers; при semaphore saturation даже dequeue всех типов событий останавливается.
- ProtocolRuntime::shutdown abort-ит control task; если она в этот момент ждёт semaphore permit, receiver прекращает читать оставшуюся очередь. Это отдельная причина потери ожидающих событий при shutdown.

Это подтверждённая структура backpressure, но не доказательство, что handlers регулярно держат permits достаточно долго для заполнения очереди. Нужны tests с 128 удерживаемыми permits, затем SessionCreated/SessionClosed/StreamRepair events, заполнением оставшихся 1024 queue slots и проверкой try_send error handling. Не менять semaphore capacity, запуск отдельных tasks или очередь в рамках структурного перемещения.



### 9.12. StreamRepairRound: подтверждённое удержание неактивных orphan entries

Проверено по ProtocolEngine::reconcile_streams, StreamRepairRound::active и constants STREAM_ROUND_ORPHAN_TTL_MS.

- На каждом reconcile для каждого StreamIdentity в inventory создаётся или берётся StreamRepairRound; round.last_seen_ms обновляется.
- После удаления identity из stream_inventory reconcile выполняет retain с условием: inventory содержит identity ИЛИ round.active() == false ИЛИ возраст last_seen_ms меньше 60 секунд.
- Следовательно, TTL 60 секунд применяется только к orphan rounds, которые остаются active. Неактивные orphan rounds сохраняются без ограничения времени, поскольку !round.active() == true.
- StreamRepairRound создаётся даже для identity без пропущенных workers; у такого round active() изначально false. Поэтому завершённые/обычные identity после удаления всех соответствующих HotSession остаются в stream_repairs навсегда.
- shrink_stream_bookkeeping уменьшает capacity только когда len значительно меньше capacity; он не удаляет entries и не исправляет удержание. Отдельных remove/clear операций для stream_repairs вне reconcile/retain не найдено.

Это подтверждённый риск неограниченного роста stream_repairs при последовательной смене password/generation/salt identities. Это не просто недостающий тест и не только риск декомпозиции: условие retain фактически исключает inactive entries из orphan TTL. Не исправлять в рамках структурного перемещения; отдельно согласовать желаемую политику удаления и добавить тест: создать identity без missing workers → удалить все её sessions → пройти reconcile после TTL → проверить текущее сохранение записи. При отдельном исправлении тест должен проверять конечное удаление неактивного orphan.



### 9.13. StreamDebugMetrics: подключённый серверный сбор и web consumer

Повторная проверка выполнена на кодовом commit `5c0989db99554c7a3f157aaba175e102c561cde7`, CI run `46968655228` (№1044), ветка `migration/phase-1-foundation`.

Сквозной путь:
- `rust-server/Cargo.toml`: default features теперь включают только `stream-debug`; feature `diagnostics` включает `stream-debug` как зависимость. Поэтому стандартная серверная сборка содержит stream counters, но не включает DPI/syscalls diagnostics, которые по-прежнему gated отдельно через `diagnostics`.
- `App.stream_debug_active` остаётся выключенным при старте (`false)); тот же `Arc<AtomicBool>` передаётся в engine factory, `ProtocolEngine`, `HotSession` и публичный `Session`.
- При `stream-debug` dataplane хранит локальные счётчики в `HotDebug`. Uplink учитывается в трёх фактических успешных путях передачи/приёма; downlink — после успешной отправки пакета/всех его фрагментов. Байты и пакеты накапливаются отдельно по направлениям.
- `ProtocolEngine::on_tick` обновляет `debug_enabled` из общего atomic flag. На maintenance publication `HotSession::publish_counters` передаёт значения в `Session.stream_debug`; удаляемая hot-сессия также публикует финальные counters. Это не синхронный per-packet API: web snapshot может отставать до следующего dataplane publication tick.
- Поколение `StreamDebugMetrics` позволяет сбросить локальные dataplane counters без блокировки hot path. Включение через API делает reset только при переходе disabled → enabled; выключение останавливает новые increments, сохраняя последние опубликованные значения в памяти процесса. Отдельный reset очищает значения, не меняя active state. При старте процесса значения не восстанавливаются из постоянного хранилища.
- `web_panel.rs` добавляет GET/POST `/api/stream-debug` и POST `/api/stream-debug/reset` в защищённый router. GET агрегирует опубликованные public-session counters, ограничивает выдачу 1–200 сессиями и сортирует по суммарному трафику. POST управляет active flag; reset увеличивает generation у текущих public sessions.
- `web_panel/assets/panel.html` содержит переключатель, агрегаты, список сессий и периодическое обновление при открытом разделе мониторинга. Запрос UI ограничен 50 сессиями.
- `cfg!(feature = "stream-debug")` передаётся в API как `available`; сборка без feature корректно сообщает недоступность и отклоняет операции управления статусом 503.

Проверки поведения и границы:
- Добавлены unit tests `stream_debug_metrics_reset_starts_a_fresh_measurement_generation` и `stream_debug_metrics_reset_while_disabled_clears_start_time`; они проверяют generation, очистку counters и состояние start timestamp.
- Кодовая сверка подтвердила реальные packet-path callers `record_debug_up/down`, dataplane publication, маршруты и web consumer. CI подтверждает форматирование, Clippy, server tests, клиентские проверки и сборки платформ; live end-to-end проверка на работающем сервере этим не подтверждена.
- API и UI находятся в защищённой части панели; отдельный публичный unauthenticated route не добавлялся.
- Список сессий строится по `App.sessions`, то есть по публичной проекции, а не напрямую по внутреннему Slab dataplane. Публикация counters идёт по maintenance tick; эти значения не следует трактовать как атомарный packet-by-packet snapshot.
- Клиентский `StreamDiagnostics` и Android parser остаются отдельным локальным журналом TURN/DTLS и не являются consumer этого server-side metrics API.

Проверенные исходники на указанном commit:
- `rust-server/src/protocol/protocol.rs`: blob SHA `2b06577e7cb02a81b8bf181b84e69a8facd19cbb`, 5 253 строки.
- `rust-server/src/web_panel/monitoring.rs`: blob SHA `a6f8cf2070095f92cb8c863b67f31a9d7970ad4c`, 540 строк.
- `rust-server/src/web_panel.rs`: blob SHA `683c0c50697807180a83ec1ee1561a3bb16d4f1a`, 1 029 строк.
- `rust-server/src/web_panel/assets/panel.html`: blob SHA `84de30b9534041838c00194fff246a4365df3a8a`, 5 357 строк.
- `rust-server/Cargo.toml`: blob SHA `a5e8a1de2bd2543776171af4041b9b54c84a5487`, 69 строк.
- `rust-server/src/main.rs` не менялся в этом commit; инициализация `stream_debug_active = false` остаётся прежней.

**Статус:** StreamDebugMetrics подключён к dataplane, защищённому API и web-панели. Реализация прошла CI №1044 на точном кодовом SHA. Live runtime/E2E-проверка не заявляется.

 
### 9.14. Process-static gauges и restart baseline

Проверено по ProtocolEngine::new/session_added/session_removed/publish_memory_gauges, ProtocolEngine::on_io_counters и control_loop.

- ACTIVE_SESSIONS_GAUGE — process-static AtomicU64. session_added делает fetch_add, session_removed — checked fetch_sub. ProtocolEngine::new не устанавливает gauge в self.sessions.len() и не сбрасывает его.
- При внутреннем restart старый ProtocolEngine уничтожается вместе с HotSession без session_removed для каждой записи (см. §9.6/§9.7), а новый engine создаётся с пустым Slab. ACTIVE_SESSIONS_GAUGE сохраняет прежнее значение. Новые sessions добавляют значение поверх stale baseline; удаление всех новых sessions возвращает gauge к прежнему phantom count. Поэтому monitoring hot_sessions может оставаться завышенным после internal restart.
- ENGINE_EPOCHS_GAUGE, STREAM_REPAIRS_GAUGE и STREAM_INVENTORY_GAUGE записываются через store в publish_memory_gauges, который вызывается в constructor; эти gauges при новом engine обновляются по пустым maps. ACTIVE_SESSIONS_GAUGE отличается и не сбрасывается.
- HOT_SESSION_CAPACITY_GAUGE обновляется через fetch_max, поэтому это high-water mark capacity с момента старта процесса, а не текущая capacity после shrink/compaction. Если monitoring трактует поле как текущую ёмкость, название/семантика расходятся; возможно, high-water mark задуман намеренно.
- control_loop хранит last_io локально и переживает dataplane restart; ProtocolEngine.last_io_counters создаётся заново с IoCounters::default(). При первом IoCounters event нового engine control_loop сравнивает новые counters с предыдущими значениями старого engine через saturating_sub. Первое приращение после restart может не попасть в WARN delta, после чего last_io обновляется на новое значение и последующие increments учитываются.
- После выхода из основного run_dataplane loop выполняется финальный flush UDP/TUN, который может изменить IoCounters, но затем функция возвращает Ok(()) без финального logic.on_io_counters(io.counters_snapshot()). Поэтому counters/errors/drops, возникшие именно во время shutdown flush, не публикуются в GLOBAL_IO_COUNTERS и не порождают ControlEvent::IoCounters.

Это metrics/logging consistency issues, не packet routing defects. Не сбрасывать static gauges и не менять delta semantics вместе с декомпозицией. Добавить characterization tests: engine с N sessions → restart/new empty engine → проверить ACTIVE_SESSIONS_GAUGE; отдельно проверить capacity gauge как high-water mark; error counters до/после restart и первый IoCounters event; финальный IO flush, который меняет counters после последнего on_io_counters callback.



### 9.15. GETWORKERS не инвалидирует stream inventory

Повторно сверено на текущем source snapshot с `handle_getworkers`, `ProtocolCommand::UpdateDesiredStreams`, его dataplane consumer и `ProtocolEngine::reconcile_streams`.

- Клиент формирует запрос как `GETWORKERS:{password}|{desired_count}` (`rust-client/src/protocol/protocol.rs::workers_request`). Сервер выбирает пароль из payload, если он задан, иначе использует `session.password`.
- `handle_getworkers` обновляет `desired_stream_count` у public `App.sessions`, совпадающих по выбранному password и caller `generation_id`, затем отправляет `UpdateDesiredStreams`. Ошибка enqueue игнорируется (`let _ = command(...)`).
- Dataplane consumer обновляет `desired_stream_count` у совпадающих HotSession по password + generation_id и соответствующего public `Session`. Поле `session_salt` в команде отсутствует. Consumer не выставляет `stream_inventory_dirty = true`.
- `reconcile_streams` запускается с cadence 3 секунды, но перестраивает inventory только при `stream_inventory_dirty` либо когда с момента предыдущего полного resync прошло не менее 60 секунд. Без этих условий он использует уже построенный `StreamInventory`.
- Поэтому после успешно доставленного `UpdateDesiredStreams` HotSession уже содержит новое значение, но сохранённый `StreamInventory.desired_count` может оставаться старым до следующего полного resync. При отсутствии другого dirty-trigger задержка составляет до 60 секунд плюс до одного reconcile cadence (3 секунды); раньше inventory обновится, если его пометит dirty другой путь.
- Если enqueue не прошёл, public `App.sessions` уже содержит новое значение, а HotSession и inventory сохраняют старое. Handler всё равно формирует `TUNWORKERS`; ошибка enqueue клиенту не сообщается.

Это подтверждённая задержка согласования и потенциальная рассинхронизация control/public state с dataplane stream inventory. Не исправлять в рамках структурного перемещения. Нужны tests для роста и уменьшения desired_count, успешного enqueue, queue-full отказа и проверки момента пересборки inventory; отдельно согласовать, должен ли `UpdateDesiredStreams` помечать inventory dirty и как сообщать enqueue failure. Вопрос о выборе target password и проверке его связи с вызывающей Session разобран отдельно в §9.18.


### 9.16. Traffic accounting после удаления App.sessions

Проверено по HotSession::publish_counters, remove_slot_with_reason, всем путям удаления App.sessions и flush_traffic.

- HotSession сохраняет Arc<Session> в HotSessionCold.public. publish_counters записывает up_bytes/down_bytes в этот объект независимо от того, находится ли он ещё в App.sessions.
- flush_traffic проходит только по app.sessions.iter(), делает swap(0) для Session.up_bytes/down_bytes и добавляет значения в DB по Session.password. Он не имеет доступа к detached Arc<Session> из HotSession и не обходит dataplane Slab.
- Поэтому если control plane удалил App.sessions entry, а DropSession command не доставлен/не отправлен (queue failure, overflow path, SessionCreated rejected at public limit), соответствующая HotSession может продолжать трафик и publish_counters в detached Session, но ни периодический, ни финальный flush_traffic больше не увидит эти counters. Теряются не только bytes после удаления записи, но и уже опубликованные в Session, однако ещё не прошедшие очередной flush_traffic.
- Control-plane helpers часто удаляют App.sessions сразу после enqueue DropSession/DropPassword/DisconnectPassword, не ожидая engine acknowledgement или DB flush. handle_disconnect также ставит DisconnectPassword, затем немедленно удаляет public entries; prune_public_sessions, drop_password_sessions, purge_stale_password_sessions и purge_replaced_worker_sessions имеют аналогичный non-acknowledged порядок.
- Даже если dataplane command успешно доставлен, remove_slot_with_reason лишь делает финальный publish_counters в Arc<Session> и отправляет SessionClosed; это не вызывает flush_traffic и не ждёт DB persistence. Если public entry уже удалена или будет удалена до следующего flush_traffic, финальные counters остаются в detached Arc и недоступны для DB writer. Поэтому потеря возможна и при успешном DropSession/DisconnectPassword, не только при queue failure/orphan HotSession.
- App global bytes counters обновляются при publish_counters независимо от membership в App.sessions; поэтому возможна ситуация, когда глобальная статистика отражает трафик, а per-password DB counters его не получают.
- После drop последнего Arc накопленные counters теряются без DB persistence.
- Это означает, что orphan HotSession accounting risk не ограничен последним maintenance tick: весь трафик после удаления public registry entry может быть потерян для DB, пока HotSession остаётся orphan. На setup orphan lifetime может быть 15 секунд без inbound; authenticated orphan с tunnel route — до 10 часов без inbound, а при продолжающемся inbound traffic TTL продлевается.

Это подтверждённый accounting consequence для путей, где HotSession переживает App.sessions. Он усиливает важность проверки queue errors и overflow cleanup, но не должен исправляться структурным переносом. Нужны tests: создать HotSession → удалить App.sessions без успешного DropSession → отправить трафик/вызвать publish_counters → вызвать periodic/final flush → удалить HotSession → проверить, что текущий DB accounting теряет detached counters. Затем отдельным решением выбрать владельца traffic ledger, который сохраняет counters даже при orphan registry state.



### 9.17. Payload handlers одного session_id выполняются параллельно

Проверено по control_loop, process_control_payload_event, process_ingress_before_tunnel_event и process_control_payload.

- ControlEvent receiver dequeues события последовательно, но каждый Payload/IngressBeforeTunnel получает отдельный semaphore permit и запускается через tokio::spawn. Per-session mutex, sequence number или serial task queue не обнаружены.
- FIFO dequeue не гарантирует порядок старта/завершения handlers. Task может быть запланирована позже другой task; каждая отдельно ищет App.sessions и затем держит Arc<Session> до завершения.
- GETCONF и DISCONNECT используют общий per-password epoch mutex, но GETWORKERS не использует его и обновляет desired_stream_count у public Session до enqueue UpdateDesiredStreams. Поэтому GETWORKERS может пересекаться с GETCONF и его desired_count updates; порядок command enqueue определяется фактическим interleaving задач, а не порядком исходных ControlEvent.
- IngressBeforeTunnel вызывает ensure_control_tunnel параллельно с control payload handler. GETCONF также может выполнять ActivateTunnel; обе ветки могут пытаться активировать/обновить tunnel registration для одной Session. RouteTable/registration semantics должны рассматриваться вместе с этим interleaving.
- DISCONNECT/GETCONF сериализуются по password epoch lock только после своих предварительных операций; GETCONF делает preliminary DB read до захвата lock. Task scheduling и DB-read completion могут влиять на порядок захвата mutex относительно порядка входных payloads.
- Отсутствие Session.cancel_token consumer означает, что task, уже получившая Arc<Session>, не прерывается при SessionClosed/Disconnect. См. §9.7.

Это подтверждённая параллельная структура, но конкретные race outcomes требуют воспроизводимых interleavings. Нужны tests с упорядоченной подачей GETCONF → GETWORKERS, GETWORKERS → GETCONF, GETCONF ↔ IngressBeforeTunnel, GETCONF ↔ DISCONNECT и SessionClosed во время handler. Не добавлять сериализацию и не менять протокол в рамках структурного перемещения; сначала зафиксировать разрешённые/запрещённые interleavings.



### 9.18. GETWORKERS target identity: authorization boundary требует решения

Сверено с rust-client/src/protocol/protocol.rs:90 (клиент формирует GETWORKERS:{password}|{desired_count}) и server handle_getworkers.

- Сервер выбирает target password из pass_part payload, если он задан; иначе использует session.password вызывающей Session.
- Если pass_part задан, handle_getworkers не проверяет равенство target password и session.password, не проверяет target session_salt и не берёт per-password epoch lock для target identity. И public update, и ProtocolCommand::UpdateDesiredStreams выбирают записи только по password + generation_id; session_salt в команде отсутствует.
- getconf_credential_access проверяет, существует ли/активен ли target password, но результат Err не приводит к отказу: server_limit становится None, после чего handler продолжает нормализацию requested count, поиск App.sessions по target password + generation_id вызывающей Session и отправку UpdateDesiredStreams.
- Следовательно, GETWORKERS действует на группу target password + caller generation_id, а не обязательно на identity исходной Session. Если target password отличается, при наличии активной цели handler может изменить её desired_stream_count при условии, что payload содержит этот password; при невалидном target password handler всё равно отвечает TUNWORKERS и может затронуть оставшиеся stale public entries с таким password/generation.
- В SHOD_PROJECT_OVERVIEW перечислен сквозной контракт identity и привязки управляющего запроса к исходной сессии, но конкретное исключение/правило для GETWORKERS cross-password targeting не описано.

Это не объявляется доказанным unauthorized access без решения о намеренной семантике GETWORKERS. Нужно явно выбрать: (a) GETWORKERS разрешён только для password/session identity отправителя — тогда требуется проверка password + generation + salt и отказ при mismatch; или (b) cross-password управление допустимо — тогда требуется документированный proof-of-possession/authorization для target identity и тесты. До решения не менять handler при декомпозиции.


## 10. Проверенные проблемы и открытые concurrency-вопросы

Исходная точечная сверка этого раздела была выполнена для `protocol.rs` blob `ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8`, `main.rs` blob `68a5e48cbb3193e15f5054bca28dbed85b23e0a5`, `dataplane/dataplane.rs` blob `4a058710c07a2f41ca1a6ee8a0fc415279a1efdb`, `web_panel/monitoring.rs` blob `7afef16ee91c331f1eb184a173dedd8222d19324`, `transport/tokio_io.rs` blob `02728b1ec6b6e902d8d3e0c68077facf4dd3a5ac`. Текущий `protocol.rs` имеет SHA `7efeb54a7706e57e3a8b612eb77a33c03014483d`; в рамках этой проверки повторно подтверждён его новый snapshot и перенос ReplayState, но не весь перечень concurrency assertions ниже. Ниже отдельно отмечены выводы, основанные на более раннем широком поиске по ограниченному набору Rust-файлов: точечная сверка не является повторным полным поиском по всему дереву и не подтверждает отсутствие callers вне проверенного scope.

1. В `handle_getconf` `purge_stale_password_sessions` вызывается внутри scope с DB write guard; при удалении public Session функция вызывает `log_event`. По проверенной реализации `log_event` использует отдельный `App.logs` mutex и не обращается к DB. Это удлиняет DB critical section и добавляет вложенный захват logs mutex, но обратный lock order или deadlock этим не доказан.
2. GETCONF и DISCONNECT используют порядок per-password epoch mutex → DB lock; preliminary GETCONF DB read завершается до захвата epoch mutex. В проверенных web_panel callers DB write scope освобождается до credential refresh/drop/epoch cleanup. Обратный DB → epoch захват не найден.
3. Public `App.sessions` и dataplane `HotSession` — два состояния с ручной синхронизацией через commands/events. Полная карта переходов и bounded queues приведена в §9.5; restart boundary — в §9.6; cancellation и in-flight handlers — в §9.7. Delivery/generation semantics требуют отдельного решения.
4. `Session.cancel_token` создаётся и отменяется в control-plane lifecycle, но consumer не был найден в ранее проверенных 23 Rust-файлах `rust-server/src`. Это отрицательный результат ограниченного поиска, а не доказательство отсутствия consumer во всём репозитории или generated/embedded code. Не считать token рабочей отменой session tasks; не удалять без повторного полного поиска и проверки внешних consumers.
5. `DataplaneRuntime::shutdown` ограничивает ожидание join одной секундой. При timeout он возвращает `Ok(())`, не подтверждая завершение OS thread; следовательно, последующий `drop_all_sessions` нельзя считать безусловно выполняющимся после уничтожения engine. В обычном успешном shutdown receiver закрывается после выхода supervisor, но timeout path требует отдельной проверки.
6. `DataplaneHandle::shutdown` отменяет token/ставит shutdown flag и лишь затем пытается отправить Shutdown; Full/Closed при отправке не возвращаются как ошибка. В `run_dataplane` финальный UDP flush ограничен 16 batch iterations, каждая берёт до 32 datagrams (`MAX_DATAGRAMS`), но может завершиться раньше при WouldBlock/ENOBUFS/частичной отправке. TUN flush тоже может остановиться на WouldBlock/fatal error. Нельзя считать, что весь pending IO гарантированно отправлен.
7. `ProtocolRuntime::shutdown` abort-ит control task и ждёт её не более 500 ms, но timeout result игнорируется; завершение control task не подтверждается перед dataplane shutdown/main flush. Внутренние ControlEvents, созданные во время завершения, не гарантированно обработаются. Дополнительно engine не делает финальный publish_counters при panic/restart/shutdown; см. §9.7 и §9.11.
8. Статические snapshots переживают runtime. Повторный запуск в том же процессе и factory recreation требуют отдельного теста/подтверждения.
9. Diagnostics, metrics и TUNCONF helper нельзя переносить одним блоком. В ранее проверенном Rust scope не найден `SyscallsFrame` publisher для `SYSCALLS_BROADCAST`, а reader для `CRYPTO_OPS_COUNTER` не найден. Это выводы поиска в указанном scope, не глобальное доказательство отсутствия producer/reader; перед выделением модулей повторить поиск по всему текущему дереву и feature-gated/generated code. См. §9.2.
10. `ProtocolEngine` имеет отдельные группы полей: registry/routes, credentials/epochs, stream reconciliation, DTLS admission, fragmentation, scratch/RNG, time/maintenance, diagnostics/counters, setup budget и memory compaction. Первичная field-level карта добавлена в §9.8; остаются детальная проверка чтений/записей и cross-module call sites.
11. `io_metrics_enabled` присваивается, но не читается в protocol.rs; считать dead state, не удалять без согласования.
12. Shutdown отменяет token до enqueue Shutdown; biased select проверяет cancellation прежде command receiver. Очередь логических ProtocolCommand не дренируется гарантированно; см. §9.9.
13. Для RouteTable, PacketOutput и Reassembler установлены реальные внешние границы и отдельные тестовые suites; см. §9.8.
14. DTLS handshake implementation находится в shared/dtls.rs, а ProtocolEngine владеет только endpoint maps и orchestration; новый DtlsServerHandshake генерирует сертификат при создании каждого handshake. Интеграционное покрытие DTLS admission/expiry в ProtocolEngine не найдено; см. §9.10.
15. control_loop ждёт semaphore permit внутри serial receive loop; при 128 активных jobs останавливает dequeue всех типов ControlEvent. Это создаёт head-of-line blocking → ControlEvent queue saturation → try_send losses; см. §9.11.
16. StreamRepairRound orphan TTL применён только к active rounds; inactive entries удерживаются без срока и могут накапливаться по уникальным password/generation/salt. См. §9.12.
17. В ранее проверенных 23 Rust-файлах `rust-server/src` не найден writer для `stream_debug_active` или внешний consumer `StreamDebugMetrics`; при таком wiring `debug_enabled` остаётся false, а snapshot/reset не вызываются. Это ограниченный отрицательный поиск, а не подтверждение для всего репозитория; перед удалением или переносом повторить поиск по полному дереву и feature-gated code. См. §9.13.
18. ACTIVE_SESSIONS_GAUGE не пересоздаётся при internal engine restart, хотя Slab становится пустым; monitoring может показывать phantom sessions. HOT_SESSION_CAPACITY_GAUGE — high-water mark; control_loop IO delta baseline также переживает restart. См. §9.14.
19. refresh_credentials публикует CREDENTIALS_SNAPSHOT до ReplaceCredentials enqueue; при queue failure текущий engine и будущий engine после restart могут видеть разные credential sets. GETCONF также выполняет DB/public mutations и несколько независимых command enqueues без rollback. См. §9.4 и §9.5.
20. GETWORKERS обновляет public desired_stream_count, но UpdateDesiredStreams не помечает stream_inventory_dirty; reconcile может использовать старое число до 60-секундного resync, а enqueue error игнорируется. См. §9.15.
21. flush_traffic обходит только App.sessions; после удаления public entry финальные counters могут остаться в detached Arc<Session> даже при успешной доставке DropSession/DisconnectPassword и не попасть в DB. См. §9.16.
22. control_loop dequeues FIFO, но Payload/Ingress handlers запускаются параллельно; GETWORKERS не использует per-password epoch lock и может пересекаться с GETCONF/Ingress/Disconnect. См. §9.17.
23. GETWORKERS target password берётся из payload и не привязывается к password/salt исходной Session; invalid target access не приводит к отказу. Семантика cross-password управления не определена в overview; требуется security decision, см. §9.18.
24. `ReplayState` отслеживает только `u16`, без ROC/расширенного packet index. Пакет, действительно отстающий более чем на 32 768 значений, может быть ошибочно принят как forward-пакет (пример `50000 → 10000`); после полного цикла в 65 536 sequence прежнее числовое значение также может быть принято повторно после очистки bitmap. Последовательность `[0, 16384, 32768, 49152, 0]` полностью принимается. Это подтверждённое ограничение, требующее отдельного протокольного/security решения; не исправлять при структурном переносе.

Эти пункты — объекты анализа, не утверждение, что в них уже доказана ошибка выполнения. Никакие исправления логики в рамках документа не предлагаются.

## 11. Тесты и проверки после каждого будущего переноса

**Актуальный snapshot ветки:** `a6298f15bfc2fc35dda0047b6344bc7ba2725f45`. `rust-server/src/protocol/protocol.rs` имеет blob SHA `00d65b2fd6ba4a93541f8826d0bdfffeb2307d00`, 5 444 строки. Встроенный `#[cfg(test)] mod tests` начинается на строке 4 767; в нём 33 тестовые функции. ReplayState и PasswordEpoch tests уже находятся в своих модулях и в это число не входят.

- Конфигурация/auth: `hot_tunnel_configuration_preserves_client_ip_and_replaces_dns`, `password_authentication_authorizes_main_and_slots`, `legacy_json_migration_with_16_char_passwords_and_ip`.
- Session TTL/maintenance: `public_auth_ghost_ttl_is_two_minutes_and_does_not_underflow`, `hot_authenticated_idle_timeout_is_ten_hours`, `idle_keepalives_are_ignored_after_refreshing_session_activity`.
- Epoch/generation: `epoch_cache_is_swept_regularly_and_expires_after_one_hour`, `getconf_epoch_parser_is_strict`, `generation_parser_accepts_decimal_boundaries_without_timestamp_ordering`, `generation_parser_rejects_non_decimal_and_overflow_values`.
- RTP: `rtp_clocks_follow_elapsed_media_time`.
- GETCONF/wire/crypto: `tunconf_padding_is_sized_for_audio_frames`, `client_getconf_fixture_authenticates_with_matching_password_only`, `client_fixture_creates_hot_session_and_control_event_through_engine`, `client_fixture_with_wrong_server_key_cannot_create_a_hot_session`, `client_getconf_fixture_rejects_every_single_bit_wire_mutation`.
- Session admission/reconnect: `duplicate_client_handshake_replaces_in_place_without_a_phantom_session`, `ten_client_endpoints_complete_the_encrypted_setup_path_without_collisions`, `reconnect_session_key_replaces_stale_and_conflicting_values`, `active_session_key_retires_every_different_session`, `disconnect_targets_requester_and_all_password_sessions`.
- Stream control/repair (6 unit tests): `stream_control_payload_is_compact_and_deterministic`, `stream_repair_round_deduplicates_and_escalates_by_sequence`, `stream_repair_round_emits_alive_after_recovery`, `ten_stream_repair_rounds_converge_without_cross_client_state`, `stream_control_payload_represents_all_supported_workers`, `stream_control_payload_caps_untrusted_worker_list_at_u8_limit`.
- GETWORKERS/stream-related characterization: `test_two_stage_handshake_getworkers_parsing_and_limits`, `test_bootstrap_effective_workers_prevents_phantom_max_repair`, `test_stream_descriptor_tracking_and_no_leak_on_reconnect_and_teardown`. Последний проверяет RouteTable registration/unregister, а не StreamInventory/reconcile. `test_bootstrap_effective_workers_prevents_phantom_max_repair` проверяет тестовую модель расчёта, а не вызывает production inventory builder.
- UDP/control flushing: `session_lease_is_control`, `udp_flushes_control_without_flushing_regular_data`.
- DNS: `dns_fallback_identifies_yandex_immediately_without_network`.

В текущем коде нет прямых unit/integration tests для `StreamIdentity` isolation, `StreamInventory::observe/fill_missing`, выбора desired count по максимальному session ID, ограничения carrier list, фильтрации worker IDs, dirty/resync transitions и полного `ProtocolEngine::reconcile_streams`. Отдельно не проверены end-to-end взаимодействия StreamRepair с RouteTable/HotSession, PacketOutput backpressure, заполненной/закрытой ControlEvent queue и потерей StreamRepair log event. Известные состояния orphan cleanup и GETWORKERS invalidation описаны в §9.12 и §9.15; структурный перенос не должен исправлять их.

Наличие unit tests не подтверждает queue saturation, реальный supervisor restart, OS-thread shutdown timeout, pending UDP drain, ProtocolCommand queue drain on shutdown, ControlEvent generation ordering, 128-permit head-of-line blocking, in-flight handler cancellation, SessionCreated rejection at public limit, ACTIVE_SESSIONS_GAUGE reset, StreamDebug activation, DTLS-to-legacy admission, final counter publication или replay rejection старого аутентичного пакета после полного `u16` rollover без ROC/extended index; такие сценарии остаются отдельными integration/characterization gaps.

Перед и после каждого перемещения:
1. Сохранить исходный baseline и точные команды CI для затронутого package/feature/target.
2. Полный `cargo fmt --check` для workspace.
3. `cargo test` для rust-server и связанные integration tests.
4. `cargo clippy` с теми же feature/target settings, что CI.
5. Проверить все server targets, затронутые изменённой структурой.
6. Сравнить wire fixtures, публичные сигнатуры, visibility и serialization.
7. Проверить diff: только переносы, импорты и минимальные изменения visibility.
8. После автоматического CI, вызванного code push, остановиться и дождаться результата пользователя; документальные изменения, исключённые workflow path-фильтром, не требуют ожидания CI.
9. Если baseline не проходит, зафиксировать исходные ошибки отдельно. Не исправлять их в рамках переноса и не приписывать переносимому модулю.
10. Любое расхождение между картой и фактическим кодом сначала исправить в документе, затем пересмотреть план текущего этапа.

Соседние suites, проверенные по отдельным файлам и SHA из source manifest:

- RouteTable (tun/tun_device.rs): `refill_accumulates_intervals_under_100_microseconds`, `route_table_supports_all_stream_scales`, `unregister_is_registration_exact`, `compacted_session_slot_is_updated`, `foreign_subnet_is_rejected`, `route_table_supports_addresses_across_the_full_slash16`, `replacement_transport_atomically_keeps_one_logical_worker`, `downlink_cursor_round_robin_rotates_streams`, `downlink_new_tcp_flows_rotate_without_tick_pinning`, `downlink_tcp_flow_stays_in_burst_then_rotates`, `downlink_small_udp_flow_stays_pinned_for_game_latency`, `downlink_bulk_udp_with_small_packets_is_not_pinned`, `downlink_game_flow_with_large_packets_stays_pinned`, `ipv4_and_ipv6_packet_key_resolution`, `test_downlink_user_benchmark_artificial_ping_scenarios_36_and_99_streams`.
- Fragmentation/reassembly (shared/wire_protocol.rs): `test_frag_roundtrip_1500_mtu`, `test_frag_roundtrip_max_packet_and_oversize_rejected`, `test_frag_wire_ceiling_and_duplicates`, `test_frag_slot_timeout_recovery`, `test_frag_peers_with_same_packet_id_do_not_mix`, `test_frag_rejects_inconsistent_lengths`.
- Packet buffers/pool (packet/packet.rs): `tun_mtu_is_the_shared_safe_default`, `packet_pool_is_bounded_and_recovers_buffers`, `packet_pool_discards_excess_idle_storage`, `ipv6_dst_slot_extraction`.
- Tokio IO/PacketSink (transport/tokio_io.rs): `datagram_mode_labels_identify_active_syscalls`, `fatal_tun_write_errors_are_classified_narrowly`, `fair_share_allocation_and_control_slot_reservation`, `packet_queues_and_socket_buffers_have_bounded_latency_budgets`, `recvmsg_preserves_udp_payload_and_peer_address`, `tun_sink_accepts_a_valid_ipv4_packet` (последний ignored и требует CAP_NET_ADMIN/Linux TUN).
- DTLS (shared/dtls.rs): `rfc5764_dtls_srtp_key_exchange_roundtrip`, `a_pinned_fingerprint_that_does_not_match_is_rejected`, `a_forged_server_flight_is_rejected`, `rfc5764_dtls_srtp_key_exchange_with_app_data_roundtrip`, `dtls12_client_hello_matches_boring_ssl_calls_wire_format`, `dtls12_client_hello_rebuild_keeps_identical_format`, `multiplexing_boundaries_match_rfc7983`, `dtls12_truncated_client_hello_is_rejected`, `extension_helpers_update_in_place`, `extract_client_hello_random_matches`, `use_srtp_matches_the_boring_ssl_wire_format`.

Эти suites подтверждают внутренние контракты соседних компонентов, но не доказывают их интеграционную корректность через ProtocolEngine. Отдельно нужны integration tests на RouteTable registration ↔ HotSession lifecycle, PacketOutput backpressure/drop ↔ counter publication, fragmented ingress ↔ source validation/accounting, DTLS handshake ↔ negotiated map ↔ legacy admission, и shutdown drain/timeout.

## 12. Порядок декомпозиции и рабочая инструкция

Документ является руководством к поэтапной структурной декомпозиции. Он не разрешает менять поведение программы и не заменяет отдельное разрешение пользователя на изменение кода. Функциональные дефекты, спорные security semantics и изменения протокола оформляются отдельно от механического переноса.

### 12.1. Обязательные правила каждого этапа

1. Работать только в migration/phase-1-foundation; перед началом зафиксировать фактический HEAD и убедиться, что рабочее дерево не содержит посторонних изменений.
2. Сверить SHA исходников с source manifest в начале документа. Если SHA изменился, повторно проверить относящиеся к нему утверждения и обновить manifest до переноса.
3. До изменения снять baseline затронутого package и feature/target combinations, используя те же команды, что и CI ветки. Если точные команды CI не установлены, сначала получить их из workflow; не подменять неизвестные настройки предположениями.
4. За один этап перемещать одну самостоятельную ответственность. Не объединять перенос с исправлением алгоритма, auth, concurrency, queue semantics, lifecycle, логирования или производительности.
5. Сохранять существующие Rust paths через pub use/pub(crate) use, если они используются вне нового модуля. Не расширять видимость без подтверждённого caller.
6. Переносить относящиеся к ответственности unit tests вместе с реализацией, сохраняя их поведение и coverage. Тесты, проверяющие интеграцию через ProtocolEngine, оставить на уровне engine.
7. После изменения выполнить проверки из §11, сравнить diff и убедиться, что изменения ограничены перемещением, импортами, re-export и минимально необходимой видимостью.
8. Не запускать CI без отдельного разрешения. Если CI запущен по разрешению пользователя, после запуска остановиться и дождаться результата; не начинать следующий этап до получения результата.
9. Если baseline не проходит, зафиксировать исходные ошибки отдельно. Не исправлять их в рамках переноса и не приписывать переносимому модулю.
10. Любое расхождение между картой и фактическим кодом сначала исправить в документе, затем пересмотреть план текущего этапа.

### 12.2. Последовательность модулей

1. **ReplayState → protocol/replay.rs — полностью выполнено.** Реализация, восемь replay-specific unit tests и helper `ReplayReference` перенесены; CI прошёл. Подробности и оставшиеся characterization-вопросы — §12.3 и §12.4.
2. **PasswordEpochState/PasswordEpochSlot → `protocol/password_epoch.rs` — полностью выполнено.** Перенесены типы, `PasswordEpochDecision` и четыре связанных unit tests; публичные пути типов сохранены через re-export. `lock_password_epoch` и helpers, зависящие от App/DB, остались в родительском control plane. Engine-owned `EpochValue` не объединялся с control-plane epochs. CI после исправления неиспользуемого импорта и rustfmt прошёл успешно.
3. **Diagnostics — перенос начат, но не завершён.** Код уже разделён на `diagnostics/{common,dpi,syscalls}.rs` и `metrics.rs` (commit `d8f0153` с последующими исправлениями). CI №1031 падает на Clippy: удалены test-only импорты из `protocol.rs`, а re-export из `diagnostics/mod.rs` остаётся неиспользуемым в обычной сборке. Полная карта фактических связей и корректная схема `#[cfg(test)]` зафиксированы в §12.6. До исправления и успешного CI этап не считать завершённым. TUNCONF helpers не переносились; `pad_tunconf` остаётся в родителе. В проверенном всём `rust-server/src` найден consumer `SYSCALLS_BROADCAST`, но не найден publisher.
4. **Stream inventory/repair.** Выделять чистые типы/алгоритмы отдельно от orchestration, которая изменяет HotSession, RouteTable и отправляет ControlEvent/ProtocolCommand. Сохранить identity key password + generation + salt, cadence, retry/expiry и queue failure semantics.
5. **Control-plane handlers.** Разделять GETCONF, GETWORKERS и DISCONNECT только после фиксации их sequence diagrams, lock order, DB scopes, credentials semantics и enqueue failure paths. Не менять auth policy или транзакционность.
6. **Session/CredentialSet lifecycle.** Поздний этап из-за связи public Session, HotSession/HotSessionCold, DB, derived key cache, snapshots, janitors и accounting. Сохранить публичные пути и раздельное владение control/dataplane.
7. **Runtime, factory, snapshots и ControlEvent lifecycle.** После фиксации restart/shutdown semantics, generation tagging, bounded queue behavior и counter publication. Не менять restart policy или delivery guarantees в рамках структурного переноса.
8. **ProtocolEngine и DataplaneLogic.** Последними: это интеграционное ядро, связывающее packet IO, HotSession, RouteTable, crypto, metrics и runtime.

Полный integration characterization всего runtime не был предварительным условием для изолированного извлечения реализации ReplayState. Перед следующими этапами он обязателен для тех lifecycle, queue, control-plane и runtime boundaries, которые затрагивает соответствующий перенос.

### 12.3. Завершённый этап: ReplayState

**Итоговый source snapshot после переноса и форматирования:**
- `rust-server/src/protocol/protocol.rs`: SHA `0a40f32ade198941e685800ba27ed19f74436a03`, 6 129 строк.
- `rust-server/src/protocol/replay.rs`: SHA `baccdcc7f2fb2c39558db24b77c1d6455d2ef9c4`, 283 строки.

**Что перенесено:**
- `ReplayState`, его константы, поля и методы находятся в `replay.rs`;
- все восемь replay-specific unit tests перенесены в дочерний тестовый модуль;
- helper `ReplayReference` перенесён вместе с тестом независимой reference model;
- синтетический concurrent test `ten_clients_one_gigabit_replay_path_is_predictable` перенесён: он тестирует независимые экземпляры `ReplayState`, а не интеграцию `ProtocolEngine`;
- из родительского тестового модуля удалены перенесённые тесты, helper и ставшие ненужными импорты;
- публичный путь типа сохранён через `pub use replay::ReplayState`; алгоритм, размер окна и call sites не менялись.

**Проверка результата:**
- в `protocol.rs` больше нет replay-specific тестов и `ReplayReference`;
- в `replay.rs` находятся все восемь тестов;
- автоматический CI после исправления rustfmt прошёл успешно, включая Rust server format, clippy и tests;
- итоговый SHA `replay.rs` указан в source manifest в начале документа.

Этап переноса ReplayState и связанных тестов завершён. Описанное в §9.3 ограничение 16-битного sequence без ROC/extended packet index остаётся отдельным вопросом поведения протокола и не изменялось в рамках декомпозиции.

### 12.5. Проверки и оставшиеся characterization-вопросы

Проверки ReplayState после переноса выполнены автоматическим CI. Отдельные characterization-вопросы, не являющиеся частью механического переноса:
- отдельно зафиксировать поведение при старом пакете, отстающем более чем на 32 768 значений (например, `50000 → 10000` при очищенном bitmap slot);
- отдельно зафиксировать поведение полного `u16` rollover;
- не трактовать принятие таких пакетов как исправленную защиту: для устранения ограничения потребуется отдельное решение по ROC/extended packet index и отдельное разрешение на изменение поведения.

Общие runtime integration tests из §11 обязательны на соответствующих этапах §12.2. Они не были обязательным предварительным условием для изолированного извлечения реализации ReplayState, но остаются обязательными для будущих этапов, затрагивающих runtime/lifecycle boundaries.

### 12.4. Завершённый этап: PasswordEpochState/PasswordEpochSlot

**Итоговый source snapshot после переноса и исправлений CI:**
- `rust-server/src/protocol/protocol.rs`: SHA `e20a1bb0626d3b81823144c3b1b21eaba0ae0d9e`, 5 985 строк.
- `rust-server/src/protocol/password_epoch.rs`: SHA `8dd5d051f626e5d011493ea7aa13f3f6fcf691a9`, 159 строк.

**Что перенесено:**
- `PasswordEpochDecision`, `PasswordEpochSlot` и `PasswordEpochState` находятся в `password_epoch.rs`;
- четыре связанных unit tests перенесены вместе с типами;
- существующие внешние пути `protocol::PasswordEpochSlot` и `protocol::PasswordEpochState` сохранены через `pub use`;
- `lock_password_epoch`, `lock_existing_password_epoch` и `session_is_retired_by_epoch`, зависящие от `App` и control-plane состояния, остались в `protocol.rs`;
- engine-owned `EpochValue` не объединялся с control-plane password epoch state.

**Проверка результата:**
- CI после удаления неиспользуемого `Mutex` и исправления форматирования прошёл успешно (результат подтверждён пользователем);
- SHA и размеры модулей сверены с текущей веткой.

Этап PasswordEpoch завершён. Следующий этап по карте — Diagnostics. Перед изменением кода требуется отдельное разрешение пользователя; сначала нужно актуализировать source manifest и проверить фактическое ownership диагностических listeners, wire frame types, metrics и TUNCONF helpers.

### 12.5. Проверки и оставшиеся characterization-вопросы
- актуальные SHA и размеры `protocol.rs`, `protocol/replay.rs` и `protocol/password_epoch.rs`;
- пересчитанная карта диапазонов `protocol.rs`;
- фактическое состояние извлечения ReplayState и PasswordEpoch;
- актуальный инвентарь тестовых функций;
- завершённый перенос replay-specific tests;
- границы ownership, runtime, queues, shutdown и известные integration gaps.

Два этапа декомпозиции завершены: ReplayState и PasswordEpochState/PasswordEpochSlot выделены вместе со связанными unit tests; CI после каждого этапа прошёл успешно. Известное ограничение 16-битного sequence без ROC/extended packet index, описанное в §9.3, не изменялось. Этап Diagnostics/metrics завершён после исправления связей, переноса reader-теста в `common.rs` и успешного CI №1037 на актуальном HEAD. К следующему этапу переходить только после отдельного разрешения пользователя.

Ограничения остаются обязательными:
1. Не менять код, тесты, workflow или поведение без отдельного разрешения пользователя.
2. Не запускать CI без отдельного разрешения; после разрешённого запуска CI остановиться и ждать результата.
3. Любые исправления найденных функциональных/security/concurrency defects выполнять отдельными согласованными изменениями, не смешивая их с переносом.
4. Если фактический source SHA отличается от manifest, повторно проверить соответствующую часть документа до применения инструкции.

В этом документальном изменении исходный код, тесты и workflow не изменялись. CI не запускался.


### 12.6. Diagnostics — восстановленная карта зависимостей

**Зафиксированный HEAD:** `ae1eec78a4cf438d791e649a0e3efd2811f6f139` (`migration/phase-1-foundation`). CI №1037 (run `46950222236`) завершился успешно: все 9 check runs имеют `conclusion=success`. Все ссылки и выводы ниже сверены с этим snapshot.

#### 12.6.1. Граф модулей и границы владения

```text
protocol.rs
  ├─ diagnostics/mod.rs
  │    ├─ common.rs
  │    │    ├─ read_diagnostic_request
  │    │    └─ write_diagnostic_line
  │    ├─ dpi.rs
  │    │    ├─ DPI_RING / DPI_BROADCAST
  │    │    ├─ DpiFrame / record_dpi / record_packet_dpi
  │    │    ├─ should_record_dpi
  │    │    └─ run_dpi_server
  │    └─ syscalls.rs
  │         ├─ SyscallsFrame / ThreadCpuFrame
  │         ├─ SYSCALLS_BROADCAST
  │         └─ run_syscalls_server
  └─ metrics.rs
       ├─ GLOBAL_IO_COUNTERS
       ├─ CRYPTO_OPS_COUNTER / record_crypto_op
       ├─ session / epoch / stream gauges
       └─ SYSCALLS_CLIENTS

Внешние потребители:
  main.rs
    ├─ запускает run_dpi_server и run_syscalls_server
    └─ читает DpiFrame из TCP listener 127.0.0.1:46003
  web_panel/monitoring.rs
    ├─ читает GLOBAL_IO_COUNTERS и gauges
    ├─ читает DPI_RING / DpiFrame
    └─ вызывает dpi_ring_len и epoch_snapshot_len

ProtocolEngine в protocol.rs:
  ├─ пишет DPI frames
  ├─ проверяет DPI_BROADCAST.receiver_count()
  ├─ читает SYSCALLS_CLIENTS
  ├─ записывает GLOBAL_IO_COUNTERS
  ├─ обновляет session/epoch/stream gauges
  └─ вызывает record_crypto_op
```

`dataplane.rs` непосредственно не импортирует Diagnostics или `metrics.rs`. Он вызывает методы `DataplaneLogic`; фактические записи метрик и DPI выполняет реализация `ProtocolEngine` в `protocol.rs`. `web_panel.rs` делегирует соответствующие HTTP handlers в `web_panel/monitoring.rs`; прямых ссылок на диагностические символы в остальных проверенных Rust-файлах не найдено.

#### 12.6.2. Общие диагностические helpers

| Символ | Определение / видимость | Производственные callers | Тестовые callers | Проверенное состояние |
|---|---|---|---|---|
| `DIAGNOSTIC_CLIENT_LIMIT` | `diagnostics/common.rs`, `pub(super)`, значение 8 | `dpi.rs::run_dpi_server`, `syscalls.rs::run_syscalls_server` | Нет | Общий внутренний лимит обоих listeners |
| `DIAGNOSTIC_HANDSHAKE_TIMEOUT` | `common.rs`, `pub(super)`, 3 s | Оба listener используют timeout чтения первой строки | Нет | Общая настройка |
| `DIAGNOSTIC_WRITE_TIMEOUT` | `common.rs`, `pub(super)`, 5 s | `write_diagnostic_line` | Нет | Общая настройка |
| `DIAGNOSTIC_LEASE` | `common.rs`, `pub(super)`, 5 min | Оба streaming listener продлевают lease при чтении от клиента | Нет | Общая настройка |
| `write_diagnostic_line` | `common.rs`, `pub(super)` | `dpi.rs::serve_dpi_client`, `syscalls.rs::serve_syscalls_client` | Нет | Используется обоими listeners |
| `DIAGNOSTIC_REQUEST_MAX_BYTES` | `common.rs`, приватная константа, 128 | Используется `read_diagnostic_request` для размера буфера | Тест в том же модуле `common.rs` | Не экспортируется из `diagnostics/mod.rs` и не импортируется родителем |
| `read_diagnostic_request` | `common.rs`, `pub(super)` | `dpi.rs::serve_dpi_client`, `syscalls.rs::serve_syscalls_client` | Локальный unit test в `common.rs` | Видимости родительского модуля `diagnostics` достаточно обоим дочерним модулям |

Тест `diagnostic_request_reader_accepts_128_bytes_and_rejects_more` перенесён в `common.rs` рядом с helper-ом. Он проверяет приём ровно 128 байт с завершающим переводом строки и отказ для 129 байт. Тест использует Tokio duplex streams. Родительский `protocol.rs` больше не зависит от тестовых re-export-ов reader-а или его лимита; в `diagnostics/mod.rs` отсутствует test-only re-export. Реализация reader-а и wire protocol не менялись.

Исправления visibility chain завершены: константа приватна внутри `common.rs`, функция reader-а имеет `pub(super)`, а тест располагается в том же модуле. Это устраняет прежнюю неиспользуемую production re-export цепочку и не расширяет API родителя.

#### 12.6.3. DPI: типы, состояние, producer и consumers

| Символ | Владелец и callers | Контракт / зависимость |
|---|---|---|
| `DpiFrame` | Определён в `dpi.rs`; сериализуется/десериализуется через Serde. Используется `main.rs` при чтении TCP-потока и `web_panel/monitoring.rs` для JSON API | Поля включают timestamp, direction, endpoints, protocol, payload type, sequence, lengths, password, generation, salt, detail и hex preview. Это wire/data contract двух потребителей; не менять поля/serde без отдельного согласования |
| `DPI_RING` | Определён в `dpi.rs`; запись через `record_dpi`; чтение в `serve_dpi_client` и `web_panel/monitoring.rs::api_diagnostics_dpi` | `RwLock<VecDeque<DpiFrame>>`, ёмкость 100; при заполнении удаляется старейший кадр. Запись/чтение в отдельных путях используют `try_write`/`try_read`, поэтому contention может приводить к потере записи или пустому snapshot |
| `DPI_BROADCAST` | Определён в `dpi.rs`; sender вызывается `record_dpi`; receiver count проверяется `ProtocolEngine::on_tick`; подписка выполняется `serve_dpi_client` | Tokio broadcast capacity 64; медленный клиент может получить `Lagged`, который listener пропускает |
| `record_dpi` | Внутренний producer: запись в ring и отправка в broadcast | Broadcast send выполняется независимо от результата `try_write` кольца |
| `record_packet_dpi` | Вызывается из `protocol.rs` на inbound/outbound packet paths (в частности, строки 1652, 2023, 3096, 3150) | Создаёт `DpiFrame`; использует `is_dpi_control`, `display_control_payload`, `hex_and_ascii_dump` |
| `should_record_dpi` | Определён в `dpi.rs`, импортируется в `protocol.rs` как приватная зависимость | Имеет две реализации: с feature `diagnostics` и без неё. При включённой feature контролирует sampling и интервал; без feature всегда возвращает false |
| `hex_and_ascii_dump` | Внутренний caller — `record_packet_dpi`; также re-export-ится через `protocol.rs` | Не обнаружен внешний caller в других Rust-файлах |
| `dpi_ring_len` | Вызывается `web_panel/monitoring.rs` для stats/API | Возвращает текущую длину ring |
| `run_dpi_server` | Запускается отдельной Tokio task из `main.rs` | TCP loopback `127.0.0.1:46003`; при отключённой feature сразу возвращает `Ok(())`; поддерживает `GET_DPI:n` snapshot и streaming; лимит 8 клиентов, handshake 3 s, lease 5 min, write timeout 5 s |
| `is_dpi_control`, `display_control_payload`, `serve_dpi_client` | Приватные функции `dpi.rs`; внешних callers нет | `is_dpi_control` использует родительскую константу `PANEL_RESTART_NOTICE`; это реальная cross-module зависимость, её нельзя терять при переносе |

`ProtocolEngine::on_tick` обновляет `dpi_enabled` из `DPI_BROADCAST.receiver_count() != 0` только в ветке `#[cfg(feature = "diagnostics")]`; без feature флаг принудительно false. Sampling вызывается в нескольких inbound/outbound путях. Listener и frame schema не принадлежат dataplane runtime, хотя producer вызывается из него.

#### 12.6.4. Syscalls: schema, listener и неподтверждённый producer

| Символ | Владелец и callers | Контракт / зависимость |
|---|---|---|
| `ThreadCpuFrame` | Тип в `syscalls.rs`; используется как элемент `SyscallsFrame.threads` | Serde schema; production constructor в проверенном Rust scope не найден |
| `SyscallsFrame` | Тип в `syscalls.rs`; сериализуется в `serve_syscalls_client` | Содержит CPU/thread, UDP/TUN, syscall, crypto и session counters; production producer не найден |
| `SYSCALLS_BROADCAST` | Создаётся в `syscalls.rs` с capacity 16; receiver создаётся в `serve_syscalls_client` | Поиск по всем `rust-server/src/**/*.rs` на зафиксированном HEAD не обнаружил `send()`, `send_replace()` или другого publisher. Наличие receiver не доказывает, что кадры публикуются |
| `run_syscalls_server` | Запускается из `main.rs` отдельной Tokio task | Listener на `127.0.0.1:46004`; аргумент `Arc<App>` передаётся, но параметр называется `_app` и внутри не используется. В отличие от DPI listener, bind выполняется до проверки `cfg!(feature = "diagnostics")`; проверка feature находится после handshake |
| `SyscallsClient` / `SYSCALLS_CLIENTS` | RAII guard в `syscalls.rs` увеличивает atomic после handshake и feature check, Drop уменьшает | `ProtocolEngine::on_tick` читает счётчик для `syscalls_enabled` и `io_metrics_enabled` под feature `diagnostics`; без feature оба флага false |

Проверенный scope для отсутствующего producer включал весь `rust-server/src`, в том числе `protocol.rs`, `dataplane.rs`, `transport/tokio_io.rs`, `main.rs` и все остальные Rust-модули. Следовательно, на этом snapshot producer не подтверждён. Не добавлять предполагаемый producer и не менять семантику потока в рамках структурного переноса.

#### 12.6.5. Metrics: полный caller map

| Символ | Writes / updates | Reads / consumers | Семантика |
|---|---|---|---|
| `GLOBAL_IO_COUNTERS` | `ProtocolEngine::on_io_counters` записывает целиком последний `IoCounters` snapshot | `web_panel/monitoring.rs::stats` копирует snapshot | Не отдельные atomics; общий `RwLock<IoCounters>` |
| `CRYPTO_OPS_COUNTER` | `record_crypto_op` вызывается из `protocol.rs` в двух местах (строки 3021, 3268); increment только при feature `diagnostics` и enabled flag | В проверенном Rust scope reader не найден | Счётчик операций, не gauge; объявление имеет `allow(dead_code)` |
| `ACTIVE_SESSIONS_GAUGE` | `ProtocolEngine::session_added` / `session_removed` | `web_panel/monitoring.rs::stats` | Текущее число HotSession, add/sub |
| `HOT_SESSION_CAPACITY_GAUGE` | `publish_session_gauges` использует `fetch_max` | `web_panel/monitoring.rs::stats` | High-water mark capacity, не текущая capacity |
| `ENGINE_EPOCHS_GAUGE` | `publish_memory_gauges` записывает `self.epochs.len()` | `epoch_snapshot_len`, затем monitoring stats | Текущая длина dataplane epoch map на момент публикации |
| `STREAM_REPAIRS_GAUGE` | `publish_memory_gauges` записывает `self.stream_repairs.len()` | Monitoring stats | Текущая длина repair map на момент публикации |
| `STREAM_INVENTORY_GAUGE` | `publish_memory_gauges` записывает `self.stream_inventory.len()` | Monitoring stats | Текущая длина inventory map на момент публикации |
| `SYSCALLS_CLIENTS` | `SyscallsClient::new` / `Drop` в `syscalls.rs` | `ProtocolEngine::on_tick` | Число активных syscalls-клиентов; управляет включением syscall/io diagnostics |

Все эти globals определены в `metrics.rs`, но их владельцем по смыслу не является единый metrics collector: dataplane engine обновляет engine-owned значения, syscalls listener управляет своим client count, а web panel читает агрегированные значения. `epoch_snapshot_len` — helper чтения `ENGINE_EPOCHS_GAUGE`, а не независимый счётчик. Для переноса необходимо сохранять точные точки публикации и порядок обновления, а не переносить все вызовы вместе с объявлениями.

#### 12.6.6. Родительские зависимости, которые не принадлежат Diagnostics

- `PANEL_RESTART_NOTICE` определён в `protocol.rs` и читается дочерним `dpi.rs`; он относится к control protocol и остаётся в родителе.
- `pad_tunconf` определён в `protocol.rs`; в извлечённые файлы не переносился. Сам факт распознавания префикса `TUNCONF:` в DPI-фильтре не означает, что parser/handler TUNCONF принадлежит diagnostics.
- `App` нужен в сигнатуре `run_syscalls_server(Arc<App>)`, но текущая реализация не использует переданный объект. Не удалять параметр или менять startup call site без отдельного решения по API.
- `IoCounters` импортируется `metrics.rs` как тип snapshot; сам transport producer остаётся в `tokio_io.rs`, dataplane передаёт snapshot через `DataplaneLogic::on_io_counters`, а `ProtocolEngine` публикует его в `GLOBAL_IO_COUNTERS`.
- `DPI_RING`, `DPI_BROADCAST`, frame types и metrics re-export-ятся из `protocol.rs`, чтобы сохранить фактические пути, используемые `main.rs` и `web_panel/monitoring.rs`. Не удалять re-export по одному лишь отсутствию локального использования в родителе.

#### 12.6.7. Итоговая проверка этапа Diagnostics

1. Проверены границы модулей: общие helpers находятся в `common.rs`; DPI и syscalls listeners разделены по `dpi.rs` и `syscalls.rs`; глобальные счётчики и metrics helpers находятся в `metrics.rs`.
2. Проверены внешние API-пути: `protocol.rs` сохраняет re-export-ы диагностических типов, broadcasters, ring, listener functions и metrics globals. `main.rs` запускает оба listener и декодирует `protocol::DpiFrame`; `web_panel/monitoring.rs` читает `GLOBAL_IO_COUNTERS`, gauges, `DPI_RING`, `DpiFrame`, `dpi_ring_len` и `epoch_snapshot_len`.
3. Проверены зависимости между модулями и видимость: `dpi.rs` использует родительский `PANEL_RESTART_NOTICE`; оба listener используют общие helpers; syscalls listener обновляет `SYSCALLS_CLIENTS`; test-only reader test размещён внутри `common.rs`. `pad_tunconf`, control handlers, `IoCounters` producer и dataplane runtime остались в своих прежних владельцах.
4. Проверен feature-dependent путь DPI sampling и syscalls/io diagnostics; публичные frame schemas и listener endpoints не менялись.
5. CI №1037 / run `46950222236` на точном HEAD `ae1eec78a4cf438d791e649a0e3efd2811f6f139`: все 9 заданий успешны, включая Rust server format/Clippy/tests, Rust client checks, Linux arm64/amd64/armv7, Android native build, Android lint/unit tests, Android debug APK и deployment shell syntax.
6. Известный функциональный пробел сохранён явно: в проверенном Rust scope нет production publisher для `SYSCALLS_BROADCAST`. Этот gap существовал до извлечения; producer не добавлялся, поскольку это изменило бы поведение и выходит за рамки структурного переноса.
7. Источники и blob SHA в верхнем manifest относятся к зафиксированному HEAD выше. Следующий этап декомпозиции — stream inventory/repair и `StreamDebugMetrics`; он не входит в Diagnostics и не начат.

**Статус:** этап Diagnostics/metrics завершён и прошёл CI. Исходный код на этапе исправления ограничен переносом reader unit test, корректировкой видимости и форматированием; новых изменений протокола или поведения listeners не вносилось. Этот документ обновляет только карту и проверенный source manifest.


### 12.7. Stream inventory/repair — перенос завершён

**Проверенный HEAD:** `7f770b3abdde57427b3a370b11612a8b4540f26f`, ветка `migration/phase-1-foundation`. CI №1043 / run `46960877981` завершился успешно на точном SHA этого HEAD; все 9 заданий успешны, включая Rust server format, Clippy и tests, Rust client checks, Linux server builds (amd64/arm64/armv7), Android native build, Android lint/unit tests, Android debug APK и deployment shell syntax.

**Source manifest:**
- `rust-server/src/protocol/protocol.rs`: blob SHA `1f0f1955b6fc0abd8971446f021fe5e8476fb0d0`, 5 205 строк.
- `rust-server/src/protocol/stream.rs`: blob SHA `9097f63cdc682a162ba853979ac31845ce0ed852`, 259 строк.
- `rust-client/src/protocol/protocol.rs` не менялся; клиентский wire parser/encoder и формат пакетов остались прежними.

#### 12.7.1. Что перенесено

В `protocol/stream.rs` находятся:
- `StreamIdentity`: точный ключ password + generation_id + session_salt.
- `StreamInventory`: desired count, выбор по максимальному session ID, presence map, carrier slots, reset/observe/fill_missing.
- `StreamRepairRound`: repair grace 30 s, escalation 60 s, sequence, recovery и два ALIVE с интервалом 10 s.
- `stream_control_payload`, wire prefixes и относящиеся к чистой логике timing/carrier constants.
- Шесть перенесённых unit tests: payload layout, repair dedup/escalation, ALIVE after recovery, независимые repair rounds, максимальный supported worker count и ограничение списка значением u8::MAX.

Граница модуля проверена:
- `protocol.rs` объявляет `mod stream` и импортирует только типы/константы, необходимые engine orchestration и распознаванию control prefixes.
- `StreamInventory::observe` больше не зависит от `HotSession`: родитель передаёт slot, session ID, desired count и worker ID. Поведение выбора desired count сохранено; перед вызовом родитель отбрасывает desired count вне 1..=100, сессию без registration ID и worker ID вне допустимого диапазона, поэтому индекс presence map остаётся ограниченным.
- Лимит carrier list остаётся 3; порядок слотов сохраняется.
- Сверка diff исходного переноса подтвердила, что чистые типы, алгоритмы, payload bytes, интервалы и шесть тестов перемещены без переписывания логики. Единственная адаптация границы — передача четырёх полей вместо ссылки на `HotSession`.
- Исправления после CI затронули видимость `STREAM_ALIVE_PREFIX`, форматирование перенесённых тестов и `#[cfg(test)]` для импорта `MAX_STREAM_WORKERS_U16`; алгоритм production-кода ими не менялся.

#### 12.7.2. Что осталось в ProtocolEngine

В `protocol.rs` намеренно остались:
- `reconcile_streams`, cadence 3 s, dirty flag, 60 s inventory resync и orphan retain.
- `send_stream_control`, `StreamControlAction` (Slab slots), `StreamRepairLog` и отправка `ControlEvent::StreamRepair`.
- engine-owned `stream_inventory`, `stream_repairs`, `stream_actions`, scratch buffers, memory gauges и dirty-trigger точки.
- `ProtocolCommand::UpdateDesiredStreams`, producer в GETWORKERS и consumer в `on_command`.
- HotSession, RouteTable, session lifecycle, queue delivery и PacketOutput.
- `StreamDebugMetrics`: отдельный путь, не часть этого переноса.

#### 12.7.3. Сохранённые ограничения и непокрытые случаи

1. §9.12: retain predicate сохраняет inactive orphan `StreamRepairRound` без TTL; это не исправлялось.
2. §9.15: `UpdateDesiredStreams` не помечает inventory dirty; успешное обновление может ждать 60 s resync плюс reconcile cadence, а queue failure оставляет public state и dataplane state разными.
3. `ControlEvent::StreamRepair` отправляется через `try_send`; ошибка игнорируется и не отменяет уже выполненный packet send.
4. Шесть unit tests покрывают чистый repair/payload logic, но прямых tests для `StreamInventory` и полного engine reconcile по-прежнему нет. Это остаётся явным пробелом покрытия, несмотря на успешный CI.
5. `test_stream_descriptor_tracking_and_no_leak_on_reconnect_and_teardown` проверяет RouteTable, а `test_bootstrap_effective_workers_prevents_phantom_max_repair` — синтетическую модель, не production inventory builder.

**Статус:** структурный перенос stream inventory/repair завершён и прошёл CI №1043. Поведение orchestration, очередей, таймеров, wire protocol и клиентской стороны не изменялось. Следующая отдельная тема — аудит `StreamDebugMetrics` и его реальных consumers; она не включена в завершённый этап и не изменялась.


### 12.8. StreamDebugMetrics — сквозное подключение завершено

**Кодовый commit:** `5c0989db99554c7a3f157aaba175e102c561cde7`. **CI №1044 / run `46968655228`:** все 9 заданий завершились успешно на точном SHA этого commit.

Выполнено:
- Сборка по умолчанию включает отдельную feature `stream-debug`; `diagnostics` зависит от неё, но не включается автоматически. DPI/syscalls diagnostics не активируются этим изменением.
- Dataplane считает только успешный uplink/downlink, отдельно байты и пакеты, публикует per-session значения в публичные Session snapshots.
- Защищённые API endpoints: GET/POST `/api/stream-debug`, POST `/api/stream-debug/reset`.
- Веб-панель отображает общий трафик, пакеты и top sessions, управляет включением/выключением и сбросом.
- Два unit tests проверяют reset generation и reset при выключенном сборе.

**Source manifest на code commit:**
- `rust-server/src/protocol/protocol.rs`: `2b06577e7cb02a81b8bf181b84e69a8facd19cbb`.
- `rust-server/src/web_panel/monitoring.rs`: `a6f8cf2070095f92cb8c863b67f31a9d7970ad4c`.
- `rust-server/src/web_panel.rs`: `683c0c50697807180a83ec1ee1561a3bb16d4f1a`.
- `rust-server/src/web_panel/assets/panel.html`: `84de30b9534041838c00194fff246a4365df3a8a`.
- `rust-server/Cargo.toml`: `a5e8a1de2bd2543776171af4041b9b54c84a5487`.

**Ограничения:** counters хранятся только в памяти процесса; API читает публичную проекцию сессий, а публикация dataplane выполняется на maintenance tick, не синхронно с каждым пакетом. CI не заменяет live E2E-проверку на развёрнутом сервере; такая проверка не выполнялась.

**Статус:** сквозное подключение завершено и CI подтверждён; следующий шаг — отдельный аудит оставшихся частей `protocol.rs`, без изменения кода до явного разрешения.