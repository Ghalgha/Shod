# Карта зависимостей и декомпозиции rust-server/src/protocol/protocol.rs

> Статус: аналитический документ. Исходный код не изменён. Декомпозиция не выполнена и этим документом не разрешена.
>
> Проверенная версия: ветка migration/phase-1-foundation, blob SHA файла ae7c8f5396e3f76781b13e7b0a3c8b52be77cbd8, 6 280 строк. Диапазоны относятся к этой версии. Перед практическим переносом нужно повторно проверить SHA и диапазоны.

## 1. Назначение и границы

Файл не является одним однородным «протоколом». В нём одновременно находятся:

1. Диагностические API и сбор метрик: DPI, syscalls, счётчики и диагностические TCP-серверы.
2. Модели публичной сессии, учётных данных, эпох пароля и RTP/SRTP-состояния.
3. Горячее состояние dataplane: таблицы сессий, endpoint-индексы, маршруты, DTLS handshakes, фрагментация, replay protection.
4. Обработка UDP-пакетов, DTLS и legacy RTP/AEAD.
5. Обработка TUN-пакетов и маршрутизация downlink/uplink.
6. Управление потоками клиента: инвентаризация, repair/alive, выбор управляющих carrier-сессий.
7. Командный мост между control plane и dataplane.
8. Авторизация GETCONF/GETWORKERS/DISCONNECT, выдача TUNCONF, IP и routing policy.
9. Управление временем жизни сессий, паролей, статистикой трафика и очисткой памяти.
10. Тесты wire-совместимости, аутентификации, reconnect, replay и stream repair.

Механическое разбиение по размеру или по типу сущностей опасно: инварианты обеспечиваются несколькими слоями одновременно.

## 2. Внешние зависимости

### 2.1. Модули Shod

| Зависимость | Использование | Чувствительность |
|---|---|---|
| crate::App из main.rs | База, публичные сессии, эпохи паролей, derived keys, dataplane handle, глобальные счётчики и флаги диагностики | Очень высокая: широкая связность |
| crate::dataplane | DataplaneConfig, DataplaneLogic, запуск runtime | Критическая: граница владения hot loop |
| crate::model | Database, traffic snapshots, ключи, IP, expiry, время, сравнение секретов | Высокая: авторизация и конфигурация |
| crate::packet | PacketBuf/PacketBuffer и ёмкости | Средняя/высокая: буферы hot path |
| crate::tokio_io | IoCounters, PacketOutput | Критическая для callbacks и отправки |
| crate::tun_device | RouteTable, регистрации и выбор endpoint | Критическая для маршрутизации |
| crate::dtls | DTLS handshake, SRTP key derivation, состояния | Критическая для DTLS/SRTP |
| crate::wire_protocol | Reassembler, fragment headers, packet fragmentation | Критическая для формата пакетов |
| crate::log_event и lock_unpoison | Логи и восстановление poisoned std-lock | Средняя |

### 2.2. Сторонние зависимости

Tokio (задачи, каналы, таймауты, TCP diagnostics, async locks); tokio_util CancellationToken; slab, HashMap, HashSet, DashMap; AES-CTR, HMAC-SHA1, SHA-1, RNG; serde/serde_json; flate2/base64; anyhow.

Нельзя перемещать криптографические функции или wire-парсеры без проверки соответствующих fixtures и побитовых тестов.

## 3. Архитектурная схема выполнения

    main.rs / App
      ├─ protocol::start(App)
      │    ├─ build_credentials(App)
      │    ├─ publish credential/epoch snapshots
      │    ├─ dataplane::spawn(DataplaneConfig, engine_factory)
      │    │    └─ ProtocolEngine
      │    │         ├─ on_udp -> DTLS / existing session / unknown legacy
      │    │         ├─ on_tun -> RouteTable -> downlink
      │    │         ├─ on_command -> команды control plane
      │    │         └─ on_tick -> expiry / stream reconcile / epoch sweep / compaction
      │    └─ control_loop(App, ControlEvent receiver)
      │         ├─ SessionCreated/Closed -> App.sessions + cancellation + logs
      │         ├─ Payload -> GETCONF/GETWORKERS/DISCONNECT
      │         ├─ IngressBeforeTunnel -> ensure_control_tunnel -> InjectTun
      │         ├─ StreamRepair -> log
      │         └─ IoCounters -> log
      ├─ session_janitor -> flush_traffic + prune_public_sessions
      ├─ password_janitor -> remove expired credentials + drop sessions
      ├─ run_dpi_server / run_syscalls_server
      └─ web_panel and other App consumers

Это две разные плоскости исполнения:

- **Dataplane** — синхронные callbacks DataplaneLogic; изменяет ProtocolEngine и его внутренние структуры. Не должен получать async DB-lock или выполнять тяжёлую работу control plane.
- **Control plane** — Tokio-задача и ограниченный пул обработчиков; читает/меняет App, проверяет полномочия, работает с DB и посылает ProtocolCommand обратно в dataplane.

Связь dataplane → control plane идёт через ограниченный mpsc Sender<ControlEvent>; обратная связь — через DataplaneHandle::try_send(ProtocolCommand). Это не обычный вызов функции: команды могут быть отклонены при заполнении очереди или остановке dataplane. Часть событий отправляется через try_send и не блокирует hot path.

## 4. Владение состоянием и синхронизация

| Состояние | Владелец/хранилище | Доступ и синхронизация | Основной риск |
|---|---|---|---|
| Hot sessions | ProtocolEngine.sessions: Slab<HotSession> | Только mutable dataplane callbacks | Согласованность индексов и RouteTable при удалении |
| Endpoint index | ProtocolEngine.by_peer | Dataplane-owned | Не должен ссылаться на удалённый/переиспользованный slot |
| Session ID index | ProtocolEngine.by_id | Dataplane-owned | Должен обновляться вместе с вставкой/удалением |
| Tunnel routes | ProtocolEngine.routes: RouteTable | Dataplane-owned | Регистрация/отмена регистрации и stale endpoint |
| DTLS handshake state | dtls_handshakes, dtls_negotiated | Dataplane-owned HashMap | EndpointKey, TTL, bounded table |
| Replay protection | HotSession.replay | Dataplane-owned | Корректность wrap/duplicate/stale sequence |
| Stream repair/inventory | stream_repairs, stream_inventory, scratch/actions | Dataplane-owned | Изоляция клиентов/эпох, stale carrier, тайминги |
| Public sessions | App.sessions: DashMap<u64, Arc<Session>> | Общий доступ; atomics, std Mutex и CancellationToken | Согласованность с hot session и гонки закрытия |
| Password epochs | App.password_epochs: DashMap<String, Arc<PasswordEpochSlot>> | DashMap + tokio::Mutex<PasswordEpochState> | Один актуальный generation/salt на пароль |
| Credential cache | App.derived_keys: DashMap<String, [u8;32]> | DashMap | Очистка/обновление вместе с DB и snapshot |
| Credential snapshot | OnceLock<Mutex<Arc<CredentialSet>>> | Снимок для создания engine | Новый engine должен увидеть актуальные credentials |
| Epoch snapshot | OnceLock<Mutex<HashMap<...>>> | Снимок для создания engine | Публикация после изменения epoch state |
| DB | App.db: tokio::RwLock<Database> | Async read/write с 5-секундным timeout | Нельзя держать guard во время долгих операций |
| Traffic counters | Atomics в public Session, engine/global | Atomics; периодический перенос в DB | Двойной учёт/потеря дельт |
| DPI ring/broadcast | Статические LazyLock | std RwLock + Tokio broadcast | Не блокировать dataplane и не раскрывать секреты |
| Syscall metrics | Статические broadcast/counters | Atomics + broadcast | cfg(feature=diagnostics) и согласованность метрик |

### 4.1. Два представления сессии

Session (строки 753–805) — публичное представление в App.sessions, доступное control plane и другим подсистемам. В нём находятся address/password, generation/salt, worker id, desired stream count, tunnel IP, last_seen, traffic counters, handshake/tunnel flags и CancellationToken.

HotSession (строки 1049–1232) — dataplane-представление с AES/HMAC state, RTP output state, replay window, route registration, counters и ссылкой на публичный Arc<Session> в HotSessionCold.

Эти представления не взаимозаменяемы. Часть полей дублируется и синхронизируется вручную через atomics или std Mutex. Перенос типов не должен менять место и порядок синхронизации.

## 5. Карта подсистем и диапазонов строк

Диапазоны — ориентиры для чтения, не готовые границы модулей.

| Диапазон | Подсистема | Главные элементы |
|---|---|---|
| 1–74 | Импорты, лимиты, константы и глобальные счётчики | Тайминги, capacity limits, protocol markers, atomics |
| 77–440 | DPI diagnostics | DpiFrame, ring/broadcast, sampling, redaction, TCP diagnostics |
| 443–608 | Syscall diagnostics | SyscallsFrame, counters, TCP diagnostics, client lifetime |
| 609–655 | Password epoch primitives | PasswordEpochSlot/State и admission decision |
| 658–746 | Stream debug metrics | StreamDebugMetrics/Snapshot |
| 753–886 | Session and credential primitives | Session, CredentialSet, EndpointKey, endpoint helpers |
| 888–1017 | RTP output and replay | OutState, ReplayState, SRTP replay bitmap |
| 1019–1232 | Hot session representation | HotDebug, HotSessionCold, HotSession, counter publication |
| 1235–1398 | Control/session stream state | DecodedPacket, StreamIdentity, StreamInventory, StreamRepairRound |
| 1401–1502 | Command/event/runtime contracts | ProtocolCommand, ControlEvent, ProtocolRuntime |
| 1505–1765 | Startup, snapshots, App-facing API, credentials | start, command, DNS/TUNCONF, drop/compact, DB locks, build_credentials |
| 1767–1835 | Engine state declaration | ProtocolEngine, StreamControlAction, EngineShared |
| 1836–2130 | Engine construction and session bookkeeping | new, gauges, compaction, create/remove/insert |
| 2132–2550 | New endpoint and DTLS admission | legacy setup, unauthenticated setup, DTLS state and flights |
| 2552–2828 | Existing session and uplink ingress | decrypt/replay/control detection, packet validation, TUN ingress |
| 2830–3047 | Tunnel activation and downlink | route registration, epoch update, send, stream control |
| 3049–3193 | Stream reconciliation, epoch sweep, TUN routing | inventory rebuild, repair/alive, downlink route selection |
| 3196–3528 | DataplaneLogic implementation | UDP/TUN callbacks, command execution, ticks, I/O counters |
| 3531–4020 | Wire/crypto/protocol primitives | time, AES/HMAC, RTP/SRTP, wrapping, parsers, control classifiers |
| 4038–4210 | Control event dispatcher | bounded job pool, session lifecycle, payload and ingress dispatch |
| 4212–4643 | Control helpers and session authorization | ControlWriter, GETWORKERS, epoch locks, stale-session cleanup |
| 4645–5107 | GETCONF flow | access check, epoch admission, IP/routing config, tunnel activation, response |
| 5109–5228 | Control tunnel and disconnect | fallback tunnel activation, disconnect authorization/removal |
| 5231–5402 | Maintenance | traffic flush, public session janitor, password janitor |
| 5404–6278 | Unit tests | wire, replay, epochs, stream repair, session setup, diagnostics |

## 6. Внутренние call graph по основным сценариям

### 6.1. Запуск

main.rs → protocol::start → build_credentials → snapshots → dataplane::spawn с factory → ProtocolEngine::new; параллельно запускается control_loop.

Factory создаёт engine из последних snapshots. Нельзя выносить snapshots в объект, который создаётся позже factory или имеет другой жизненный цикл без изменения и отдельной проверки этого контракта.

### 6.2. Входящий UDP

DataplaneLogic::on_udp:
1. DTLS marker → handle_dtls.
2. Иначе поиск EndpointKey(peer, local_ip) в by_peer → handle_existing.
3. Fallback на EndpointKey(peer, None) при наличии local_ip.
4. Иначе handle_unknown_legacy.

handle_unknown_legacy выполняет ограниченную проверку/дешифрование, распознаёт GETCONF identity, создаёт hot/public session и публикует событие создания. handle_dtls обслуживает DTLS state machine, endpoint bounds, negotiated SRTP keys и создание hot session. Обе ветки используют общие функции создания/публикации сессии.

### 6.3. Существующая сессия и ingress

handle_existing → unwrap_legacy_in_place → проверка replay/identity/reconnect → обработка специальных управляющих payload (READY/keepalive/control) или передача обычного IP-пакета в write_ingress_packet.

- Control payload ставится в очередь ControlEvent::Payload через try_send.
- Пакет до активации tunnel ставится в очередь IngressBeforeTunnel; флаг pending_tunnel сбрасывается, если очередь не приняла событие.
- Активный tunnel проходит проверку source IP и только затем PacketOutput::write_tun.
- Фрагментированные пакеты идут через wire_protocol::Reassembler.

### 6.4. GETCONF

ControlEvent::Payload → control_loop → ограниченный semaphore → task → process_control_payload_event → process_control_payload → handle_getconf.

Внутри GETCONF задействованы:
- строгий разбор generation ID;
- разрешение Main/Slot credential;
- DB read/write;
- per-password epoch lock и admission;
- синхронизация публичной Session с generation/salt;
- очистка устаревших сессий и заменённых worker-сессий;
- вычисление лимита потоков, tunnel IP и routing rule;
- команды UpdateEpoch, SetAuthoritativeEpoch, ActivateTunnel;
- TUNCONF response и, для основного carrier, сериализация/compress/base64/chunking routing policy;
- обновление credential snapshot после изменения DB.

Это наиболее связный сценарий файла. Перенос handle_getconf отдельно от epoch helpers, DB helpers, credential resolution, session purge и command bridge создаст циклические зависимости либо потребует большого интерфейса.

### 6.5. TUN downlink

on_tun → handle_tun_packet → RouteTable::packet_key → active_path_count/headroom → send_down_key → RouteTable::select_packet → send_down_endpoint → send_data_client → wrap_legacy_into.

Для больших пакетов используется wire_protocol::fragment_packet; до отправки резервируется headroom на все фрагменты. Это важный инвариант: нельзя отправить часть пакета, если окна отправки недостаточно для всех фрагментов.

### 6.6. Stream repair

on_tick → reconcile_streams (каждые 3 секунды) → при необходимости перестроить inventory из активных HotSession → сгруппировать по полной StreamIdentity (password + generation + salt) → вычислить missing workers → StreamRepairRound → send_stream_control по ограниченному числу carrier → ControlEvent::StreamRepair для логирования.

Состояния repair и inventory изолируются полной identity. Нельзя ключевать их только паролем или только session ID. Тайминги grace/escalation/alive и TTL orphan-state являются частью поведения протокола.

## 7. Командный и событийный контракты

### 7.1. ProtocolCommand — control → dataplane

- SendPlain, BroadcastPlain: отправка управляющих payload.
- ActivateTunnel: регистрация tunnel/worker в RouteTable.
- InjectTun: ingress до полной активации, с повторной проверкой source IP.
- UpdateEpoch, SetAuthoritativeEpoch: синхронизация session identity и удаление старых поколений.
- DisconnectPassword: подтверждение disconnect и удаление всех сессий пароля.
- ReplaceCredentials: удаление сессий с отозванными credentials и замена набора ключей.
- DropSession, DropPassword: удаление hot sessions.
- UpdateDesiredStreams: обновление stream target для поколения.
- CompactMemory: принудительная compaction с oneshot acknowledgement.

### 7.2. ControlEvent — dataplane → control

- SessionCreated, SessionClosed: жизненный цикл public Session.
- Payload: control plane protocol request.
- IngressBeforeTunnel: IP ingress, требующий подготовки tunnel.
- StreamRepair: журналирование repair.
- IoCounters: публикация изменившихся ошибок I/O.

При переносе типов контрактов нужно сохранять доступность для обоих концов, порядок команд, bounded capacity, try_send/ошибки и поведение при переполнении. Не заменять try_send на send().await в dataplane callbacks.

## 8. Кандидатная декомпозиция

Это возможная целевая структура, а не указание немедленно перемещать код. Границы должны уточняться по фактической приватности типов и Rust visibility.

| Новый модуль | Что переносить | Зависимости/сложность |
|---|---|---|
| diagnostics.rs | DPI и syscall frames, ring/broadcast, diagnostic listeners, formatting/redaction | Низкая–средняя; проверить публичные static/function exports и feature gates |
| session.rs | Public Session, CredentialSet, PasswordEpochState/Slot, StreamDebugMetrics | Средняя; публичные типы используются main.rs и web panel |
| replay.rs | ReplayState и SRTP replay constants | Низкая по связям, высокая по корректности; сохранить wrap tests |
| rtp_crypto.rs | AES/HMAC helpers, RTP header, unwrap/wrap, SRTP IV/timing | Очень высокая; wire fixtures и packet format |
| stream_control.rs | StreamIdentity/Inventory/RepairRound, payload builder, reconciliation policy | Высокая; зависит от HotSession и engine-owned route slots |
| commands.rs | ProtocolCommand, ControlEvent, ProtocolRuntime и snapshots | Очень высокая; API между control/dataplane и main.rs |
| credentials.rs | DB lock helpers, build_credentials, credential access resolution | Высокая; зависит от App/Database/epoch helpers |
| control.rs | control_loop, payload dispatcher, GETCONF/GETWORKERS/DISCONNECT и authorization | Очень высокая; App, DB, sessions, commands, routing policy |
| engine.rs | ProtocolEngine, session lifecycle, UDP/DTLS/TUN callbacks | Критическая; центральный владелец hot state |
| maintenance.rs | traffic flush, janitors, monotonic clock helpers | Средняя; App sessions, DB, command API |

### Предпочтительный порядок

1. Зафиксировать тестовый baseline и список внешних ссылок на публичные элементы файла.
2. Вынести диагностику как наиболее изолированный блок — только после проверки внешних обращений к static items и feature gates.
3. Отдельно оценить Session/credential/replay primitives: они могут быть общими контрактами, но не следует сливать их в один модуль models.
4. Затем вынести чистые RTP/crypto primitives с сохранением fixtures и побитовых тестов.
5. Stream control выносить только после определения узкого интерфейса к engine-owned sessions/routes.
6. Control plane и GETCONF — поздно, одним связным этапом после фиксации контрактов Command/Event и epoch locking.
7. Перемещение самого ProtocolEngine и DataplaneLogic — последним; это центральная интеграционная граница.

## 9. Инварианты, которые нельзя нарушить

### Сессии и индексы
- sessions, by_peer, by_id и RouteTable должны изменяться согласованно.
- При удалении hot session должны очищаться route registration, индексы, счётчики/гейджи и публичное состояние через событие.
- Slot в Slab может переиспользоваться; endpoint identity должна учитывать session_id и registration_id, а не только slot.

### Идентичность и авторизация
- Полная identity эпохи — password + generation_id + session_salt.
- Для одного пароля admission сериализуется через PasswordEpochSlot.epoch: tokio::Mutex.
- Старые/конфликтующие поколения и worker sessions должны удаляться по текущим правилам.
- Disconnect привязан к requester identity и проверке действующего пароля в DB.
- Credential removal должен обновлять cache/snapshot и удалять hot sessions.

### Пакеты и криптография
- Сохранить wire bytes, AES-CTR/HMAC порядок, RTP/SRTP IV, sequence/replay semantics и payload type behavior.
- Не ослаблять проверку source IP перед TUN.
- Сохранить строгий parser generation ID и GETCONF identity.
- Сохранить reassembly/fragment length checks и all-fragments headroom reservation.

### Потоки и таймеры
- Максимум 100 worker streams; bootstrap default и ограничения должны остаться прежними.
- Repair grace 30 s, escalation 60 s, reconcile 3 s, alive interval 10 s/repeat 2, orphan TTL 60 s, inventory resync 60 s.
- Inventory/repair должны быть изолированы по полной StreamIdentity.
- Сохранить setup/auth idle timeouts, public ghost TTL и epoch sweep/idle TTL.

### Асинхронность и блокировки
- Не переносить async DB-lock внутрь dataplane callbacks.
- Не удерживать DB guard во время сетевых операций, логирования или ожидания dataplane.
- Не менять ограниченные каналы на неограниченные.
- Не менять try_send на блокирующий/await-вызов в hot path.
- Сохранить таймауты DB locks, diagnostic handshake/write/lease и memory compaction acknowledgement.

## 10. Тестовое покрытие и проверки после переноса

Внутренние тесты расположены в строках 5404–6278. Основные группы:

- DB legacy JSON migration и credential Main/Slot.
- Диагностический request reader и лимит 128 байт.
- Public ghost TTL, authenticated idle timeout, keepalive.
- Epoch cache sweep и parser generation ID.
- RTP clock calculation, replay wrap/duplicates/stale packet.
- GETCONF wire fixture, matching/wrong password, single-bit mutation rejection.
- Creation of hot session, duplicate handshake replacement, endpoint collision.
- Stream repair payload encoding, dedup/escalation/alive, multi-client isolation, 100-worker cap.
- GETWORKERS limits and bootstrap behavior.
- RouteTable registration/replacement/unregister and no stream leak.
- DNS fallback.

Перед и после каждого перемещения требуется:
1. Полный cargo fmt --check для затронутого workspace/package.
2. cargo test для rust-server, включая перечисленные тесты.
3. cargo clippy с теми же feature/target settings, что CI.
4. Проверка сборки серверных targets, которые затрагивает CI.
5. Сравнение wire fixtures и проверка, что не изменились публичные типы/сигнатуры/visibility.
6. Просмотр diff: только переносы, импорты и необходимые visibility; никакой смены логики.
7. После запуска CI — остановиться и дождаться результата пользователя.

Тесты внутри этого файла не доказывают корректность всех межмодульных сценариев. До переноса control plane нужно найти внешних callers публичных API, а также тесты dataplane, RouteTable, DTLS и wire_protocol в соседних модулях.

## 11. Внешние точки интеграции, подтверждённые в main.rs

- protocol::Session импортируется в App.
- App хранит DashMap<u64, Arc<Session>>, DashMap<String, Arc<PasswordEpochSlot>> и OnceLock<DataplaneHandle<ProtocolCommand>>.
- protocol::compact_memory вызывается из обслуживания памяти.
- refresh_monotonic_millis и unix_time_ms используются вне файла.
- notify_panel_restart, effective_dns, run_dpi_server, run_syscalls_server, start, session_janitor, password_janitor, flush_traffic и drop_all_sessions вызываются из main.
- DpiFrame используется при десериализации диагностических сообщений.

Это подтверждённый минимум внешнего API. Web panel и остальные модули ещё нужно просканировать по фактической ветке, чтобы установить полный список ссылок перед перемещением/изменением видимости.

## 12. Не закрытые вопросы — обязательные до первого переноса

1. Получить полный список внешних ссылок на каждый публичный символ protocol.rs по всей ветке, включая web_panel и тестовые/feature-gated модули.
2. Зафиксировать точный контракт DataplaneLogic и жизненный цикл engine factory из dataplane/dataplane.rs.
3. Сверить, где ещё читаются/меняются поля Session и PasswordEpochSlot; типы публичны и хранятся в App.
4. Составить symbol-level dependency graph для выбранного первого блока с точными импортами, типами и visibility.
5. Отдельно проверить конкурентные сценарии GETCONF/reconnect/DISCONNECT и удаление сессий между App.sessions и HotSession.
6. Установить все feature combinations для diagnostics и соответствующие CI команды.
7. Проверить состояние ветки и blob SHA непосредственно перед изменениями.

## 13. Вывод

Файл можно декомпозировать, но безопасный первый кандидат — диагностический блок (строки 77–608), а не GETCONF, engine или криптография. Даже для диагностики перед переносом надо проверить внешние обращения к статическим каналам/структурам и feature gates. Центральные блоки — ProtocolEngine, DataplaneLogic, GETCONF/epoch authorization и packet crypto — должны оставаться нетронутыми до построения более узких интерфейсов и отдельного symbol-level анализа.

**В этом этапе изменён только документационный слой. Код, тесты, workflow и CI не запускались и не изменялись.**
