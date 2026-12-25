# Temporal Rift Game Orchestration Service

Spring Modulith service that owns the full game lifecycle: lobby management, game sessions, action rounds, and scoring.

## Recovering delayed scoring results

Before upgrading, pause game creation, finish active eras on the current
versions and drain pending Timeline records, parked results and scoring work.
Confirm there are no open eras or unresolved closures. Upgrade every Game
consumer and sweep worker before enabling the upgraded Timeline writer.
Verify that no old consumer remains in the group before resuming ingress.
Old Game versions wrote a global claim without the scoped receipt. Replaying
such a claimed record cannot create that receipt. If versions overlapped,
keep the affected era paused and reconcile its original applied results and
envelope IDs before resuming. A global claim alone cannot establish application.

For rollback, pause ingress and game creation. Keep the upgraded Game readers
and sweep workers until every evidence-bearing era is complete, including
closures still queued for delivery. Drain the new Timeline writer and revert
it first. Do not start an older Game consumer or sweep while any such era
is pending. If recovery cannot finish, retain both upgraded versions and
recover missing records before retrying rollback.

Every `EraResolutionCompleted` must include `actionFactEventIds`,
`mimicCopyEventIds`, `chainFactEventIds`, `objectiveEvaluations` and
`terminalResolutions`. Game rejects omitted or null lists before applying the
closure. Empty evidence lists mean that Timeline emitted no results of that
category. Scoring waits for the named action and chain receipts. It also waits
for copy receipts when copied transfers are mandatory.

For a stalled era, compare the declared envelope IDs with processed event receipts
for `scoring.timeline-events.ACTION.<gameId>.<eraNumber>` and, when required,
`scoring.timeline-events.MIMIC.<gameId>.<eraNumber>`. Recover the original parked
record with its headers and identity intact. Applying the last result retries
completion, and the scoring sweep covers concurrent commits. Never insert a
receipt manually or publish a replacement closure to bypass a missing result.

## Objective games and printed events

New two-slot games pin five eras and at most one mark per player per era in
`GameStarted.objectiveMarkRules`. The saved edition determines the limit after recovery.
An in-progress game without a saved edition prevents startup, even if it already used two slots.
The last remaining player wins with the marks already banked in the ledger. An empty
ledger means zero marks. A missing ledger prevents publication of the result.
Action validation, special availability, scoring, and objective progress read the same
edition by game ID. The service records it in the game-start transaction before the first round can open.

Each of the six themes appears on five cards. A card names two different successor themes
other than its own. The deck advances in order regardless of matches or private previews.
`EventsDrawn` publishes these relationships and the catalog ID only for revealed objective cards.
The position of each saved outcome UUID gives its zero-based `catalogOutcomeIndex`. A carry
reuses the event and outcome UUIDs and the printed weights. Timeline supplies the restored opening weights.

Only the viewer receives `ForesightRevealed`. Its catalog outcome IDs and indices follow the same
printed order, so the viewer can identify a later fresh reveal even when carries shorten the draw.

### Objective settlement cutover

Use a coordinated stop and start for the first deployment with mark banking and for any rollback
across this boundary. The old and new builds share consumer groups but acknowledge different work.

1. Pause game creation. Finish existing games on their original build. Check that
   `SELECT count(*) FROM game WHERE status = 'IN_PROGRESS' AND objective_mark_rules IS NOT NULL`
   returns zero. If any objective game remains, stop the cutover. Earlier score deltas cannot
   reconstruct its marks, even when the current era has already received a resolution.
2. Drain pending publications and consumer lag, stop the outgoing relays and consumers, then
   verify that no old instance can rejoin. Preserve the old database and broker state together.
3. Start the new build on a fresh schema and isolated topics with matching Timeline producers.
   Keep objective creation disabled until end-to-end verification passes. Never replay a
   pre-cutover resolution or copy an earlier objective game into the new schema.
4. For rollback, pause creation and finish active games on the new build first. Repeat the drain
   and stop checks before restoring the matching prior environment. If the drain cannot finish,
   keep the fleet stopped for recovery on its compatible version.

## Requirements

- Java 26+
- Maven 4.0.0-rc-7+
- Docker (for Testcontainers and local infrastructure)
- A `github` server in `~/.m2/settings.xml` holding your GitHub username and a token with `read:packages`: shared
  artifacts resolve from GitHub Packages, which needs a token even for public packages. The registry itself is declared
  in `.mvn/settings.xml`. To build the image, pass the settings as a secret:
  `docker build --secret id=maven_settings,src=$HOME/.m2/settings.xml .`

## Local infrastructure

From the workspace root, run:

```bash
docker compose -f infrastructure/compose.yml up --build
```

Each deployable owns its own repository-root Dockerfile. The sibling `infrastructure` repository owns the shared
Compose topology that builds game-service and the sibling `timeline-service` and `read-service` repositories, then
starts all three services, Kafka, Kafka UI, Zipkin, and one local PostgreSQL instance with an isolated database per
service. It creates `game.events`, `timeline.events`, `game.commands`, and `game.dlq` with three partitions before
applications start; service containers become healthy only after `/actuator/health` is healthy.

- Game service: `http://localhost:8080`
- Timeline service: `http://localhost:8081`
- Read service: `http://localhost:8082`
- Kafka UI: `http://localhost:8083`
- Zipkin: `http://localhost:9411`

Set `JWT_ISSUER_URI` to a reachable issuer before calling authenticated game-service or read-service endpoints. To
discard local database data and reinitialize all service databases, run `docker compose -f infrastructure/compose.yml
down -v` from the workspace root.

## Deployment configuration

The default runtime profile intentionally has no insecure fallbacks for external services. Set these environment variables in every non-Docker deployment (for example, Kubernetes or Cloud Foundry):

| Variable | Purpose |
| --- | --- |
| `SPRING_DATASOURCE_USERNAME` | PostgreSQL login user |
| `SPRING_DATASOURCE_PASSWORD` | PostgreSQL login password |
| `KAFKA_BOOTSTRAP_SERVERS` | Kafka broker addresses |
| `KAFKA_SECURITY_PROTOCOL` | Kafka transport protocol, such as `SASL_SSL` |
| `JWT_ISSUER_URI` | Trusted OAuth2/OpenID Connect issuer URI |

`infrastructure/compose.yml` supplies local Docker values. Store credentials in the deployment platform's secret store
rather than in application configuration. If a required variable is missing, startup fails with a diagnostic that
identifies the variable and the required configuration contract.

### Continuous deployment

CI's `Deploy to Render` step (`.github/workflows/ci.yml`) is dormant: no Render service is configured, and
`RENDER_DEPLOY_HOOK_URL` is intentionally left unset. The step is guarded on that secret being present, so a push to
`main` reports it as skipped rather than failing. When a hosted target is chosen, set `RENDER_DEPLOY_HOOK_URL` as a
repository secret to re-enable the step.

### Isolated simulation deployment

`GAME_SIMULATION_ENABLED=true` (property `game.simulation.enabled`, default `false`) turns a deployment into an isolated simulation lane. Never set it on an ordinary deployment: it replaces the system clock and randomness.

| Behavior | Ordinary deployment | Isolated simulation deployment |
| --- | --- | --- |
| `/internal/simulation/v1/*` | not registered, `404 SIMULATION_CONTROL_UNAVAILABLE` for every caller, without reading credentials | requires the `simulation:control` scope; participant tokens receive `403` |
| Random choices and gameplay identities | unpredictable | derived from the configured case seed and stable semantic coordinates, and stored durably |
| Rules | read once from the deployment's `game.rules.*` configuration | read from the open execution context, which carries that game's effective rules |
| Time | system clock, wall-clock timers | logical clock moved only by `PUT /internal/simulation/v1/clock`; due work runs when it advances |
| Faction assignment | random draw | the seats configured for the case; the lobby must contain exactly those players |

A lane plays one game at a time on its own database and topics. Open the game's context with `PUT /internal/simulation/v1/execution`; until then gameplay routes return `409 EXECUTION_NOT_CONFIGURED`. The context carries the game's effective rules; the service validates every `game.rules.*` value it uses exactly as configuration binding does and answers `400 INVALID_EXECUTION_CONTEXT`, naming the key, when one is missing or invalid. After a restart the open context, realized random choices and clock operations are read back from the database, so a repeated step makes the same choices and spends no extra draw. Poll `GET /internal/simulation/v1/checkpoint` until `drained` after each clock advance. Close the context with `DELETE /internal/simulation/v1/execution?caseKey=`, in any state, to discard all of the game's state, work and pending timers and accept the next context without a restart; `timeline.events` records of any game other than the open context's are consumed without a handler, and still advance the consumer groups' positions.

#### Running in a host JVM without PostgreSQL or Kafka

A simulation host can run the service in-process with the Spring profile `in-memory`, which replaces PostgreSQL, the Spring Modulith event registry and Kafka with in-memory equivalents. It needs `game.simulation.enabled=true` and a parent application context that supplies:

- a `Consumer<Map<String, Object>>` bean named `simulationEventSink`, which receives every record the service would publish to `game.events`;
- the rules properties (`game.rules.*`), the JWT settings and, if tokens are not issued by a real issuer, its own `JwtDecoder`.

The application exposes a `Consumer<Map<String, Object>>` bean named `simulationEventDelivery`; passing it a record runs every Kafka listener subscribed to the record's topic once per consumer group and returns after their transactions commit. A record is a map with `topic` (`String`), `key` (`String`, the game id), `headers` (`Map<String, String>`: `eventType`, `eventId`, `aggregateId`, `aggregateType`, `gameId`, `occurredAt`, `version`) and `payload` (`byte[]`, the JSON the Kafka adapter would send).

```java
new SpringApplicationBuilder(GameServiceApplication.class)
        .parent(hostContext)
        .profiles("in-memory")
        .run("--game.simulation.enabled=true");
```

The profile listens on an ephemeral port unless `server.port` is given. State lives in the application context, so several instances can share a JVM.

## Era hand offers

The configured `game.rules.cards-per-deal` cannot exceed nine cards, the maximum supported by
the `HandDealt` event contract.

The pinned two-slot action mode gives every player a seven-card offer containing at least
`game.rules.objective-marks.minimum-offered-inward-cards` Push or Swing cards (default 2).
The weighted type distribution is conditioned on that minimum, and each card uses its normal
enabled-grade weights. Configured forced cards count toward the minimum when they qualify;
a profile that cannot meet the minimum is rejected. Players can keep any five offered cards.
Timeout selection remains a uniformly random five-card subset. Re-delivery of an era start
retains the original offer.

`game.rules.action-mode` defaults to `TWO_SLOT`. A single-slot override or an in-progress
single-slot game prevents startup. Round closure sends the frozen plans to Timeline.
Session waits for settlement before advancing the round.

## Build and test

```bash
# Unit tests
mvn test

# Full suite, including integration tests on main
mvn verify

# Single test class
mvn test -Dtest="LobbyTest"

# Architecture tests only
mvn test -Dtest="*ArchitectureTest"

# Integration test (Testcontainers PostgreSQL + Kafka + Modulith verify)
mvn verify -Dit.test="GameServiceApplicationIT"

# Mutation testing over the domain/application unit suite (on demand, not CI)
mvn test-compile pitest:mutationCoverage

# Check and fix formatting
mvn spotless:apply

# Run all quality gates (formatting + Checkstyle)
mvn validate
```

## Module structure

```
src/main/java/io/github/temporalrift/game/
├── session/    ← lobby + game lifecycle
├── action/     ← action round processing
├── scoring/    ← score tracking
├── simulation/ ← isolated simulation controls (disabled by default)
└── shared/     ← cross-cutting concerns
```

Each module follows a hexagonal layout: `domain/` → `application/` → `infrastructure/`.
Modules communicate only via Spring `ApplicationEvent` — never by direct cross-module bean injection.

## Dependencies

- Parent BOM: `temporal-rift-bom:2.2.2` (Spotless, Checkstyle, OpenAPI generator)
- Event contracts (spec-only AsyncAPI modules from `apis`, code-generated at build time):
  `session-event`, `action-event`, `scoring-event`, `timeline-event` — versions pinned as `<*-event.version>` properties in `pom.xml`
- Operator contract: `simulation-control-api` (spec-only OpenAPI), pinned as `<simulation-control-api.version>`
- Timeline compatibility: consumes `timeline.events` published under timeline-event 7.6.0 — producer and consumer pin the same contract major.
