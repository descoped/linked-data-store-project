---
title: "The application"
description: "How LDS is put together, started and stopped."
order: 10
section: Core
---

# Core: how the application is put together, started and stopped

This document covers the part of `linked-data-store-core` that builds the LDS application from its configuration,
starts it, routes an HTTP request to its handler, says whether LDS is ready, and stops the application in order. It is
for developers and maintainers who change this code. What the handlers do with a document is in
[the REST handlers](core-rest.md), [GraphQL](core-graphql.md) and [the write path](core-write-path.md). The index
queue and the rebuild of the search index are in [search](search.md). The main class and the files of the
configuration are in [the server](server.md).

## What this part is for

`UndertowApplication` is the whole of LDS as one object. Given a configuration it reads the
[model](../glossary.md#model), finds the providers, builds the [sagas](../glossary.md#saga), the parts of search and
the HTTP handlers, and holds them until it is stopped. Each part that holds threads, connections or a client is a
subsystem with a life of its own (a `Lifecycle`), started in the order the subsystems need each other and stopped in
the reverse order. The application is itself a `Lifecycle`. It has no `main` method:
`io.descoped.lds.server.Server` in `linked-data-store-server` builds the configuration and calls it, and the tests
of core call it in the same way.

## Layout

All of it is in `linked-data-store-core`, under `src/main/java/io/descoped/lds/core`.

| Class | Responsibility |
|---|---|
| `UndertowApplication` | `initializeUndertowApplication` makes every subsystem in a fixed order and adds each to the application's `Lifecycles` as it is made. The records `Parts`, `SagaParts` and `Indexing` carry what was made to the constructor, which builds the HTTP handler chain and the Undertow server. `start` and `stop` start and stop the subsystems. It also finds the saga log (`configureSagaLogProvider`) and the transaction log (`configureTxLogRawdataClient`). |
| `lifecycle.Lifecycle` | A subsystem: a name, `start` (nothing by default, for a subsystem that is live once it is made) and `stop(timeout)`. `Lifecycle.of` makes one from a name and the actions. |
| `lifecycle.Lifecycles` | The subsystems in the order they were added. Starts them in that order and stops them in the reverse order, once. |
| `lifecycle.Pools` | The stop of a pool of threads within the time a subsystem is given: its work may complete in that time, then it is interrupted, and its threads get one second more (`GRACE`). |
| `persistence.PersistenceConfigurator` | Finds the persistence provider named in `persistence.provider`, checks that its keys are configured, and initializes it, trying again for a time. |
| `persistence.StoreReads` | The threads the store is read on, so that no thread of a request waits for it: a read transaction is opened, read and closed on one of them. Also the threads a GraphQL query continues on after a search. |
| `search.SearchIndexConfigurator` | Finds the search provider named in `search.index.provider` when `graphql.search.enabled` is true. Otherwise it returns null, and LDS runs without search. |
| `search.IndexQueueConfigurator`, `search.MemoryIndexQueue` | Makes the index queue where the transaction log is kept: the queue of a provider with the name of the transaction log provider (`postgres`), or a queue in memory when the transaction log is `discard` or `memory`. |
| `search.IndexQueueWorker`, `search.IndexEntries`, `search.IndexRebuild` | The worker that sends the updates of the index queue to the search index, what an update becomes in the index, and the rebuild of the index from storage. See [search](search.md). |
| `health.Readiness`, `health.ReadinessCheck`, `health.Health`, `health.ReadinessHandler` | The readiness: every part a write needs is asked, side by side, and `/health/ready` answers with the worst state and an entry for each part. |
| `controller.CORSHandler` | The first handler of every request. Answers a CORS preflight request and adds the CORS headers to other requests. |
| `controller.NamespaceController` | Answers every path that is not a health path or a GraphQL path. It sends a path of the namespace to `DataController` and a path under `/source/` to `SourceHandler`. It answers the list of schemas itself. It holds the locks of the documents (`DocumentLocks`). |
| `controller.DataController` | Reads the time asked for, builds the `ResourceContext` of the path, takes the lock of the document for a write, and hands the request to the handler of a link, a document or a part of a document. |
| `controller.SourceHandler` | Answers `GET /source/{source}` with the last `sourceId` the transaction log holds for that source. |
| `persistence.PersistenceCreateOrOverwriteSagaAdapter`, `persistence.PersistenceDeleteSagaAdapter`, `search.UpdateIndexSagaAdapter`, `search.DeleteIndexSagaAdapter` | The steps of a saga that write to the persistence provider and add an update to the index queue. `SagaRepository` registers them. They are described in [the write path](core-write-path.md). |
| `utils.StartAttempts` | The attempts at start of a part that needs an engine: tried again until the wait is over, and a fault of the configuration not tried again. See [Trying again at start](#trying-again-at-start). |
| `utils.Jitter` | The wait between two attempts at start: the length given, give or take half, drawn anew each time. |
| `utils.RequestTime` | Reads the time a request names, in a REST `timestamp` or a GraphQL `snapshot`. |
| `utils.FileAndClasspathReaderUtils` | Reads a text from a file, or from the class path when there is no such file. `JsonSchemaBasedSpecification` reads the JSON Schema files with it, and tests read their example documents with it. |

The resources are `application-defaults.properties`, the defaults of every key core reads, and
`io/descoped/lds/graphql/graphiql/graphiql.html`, the page served at `/graphiql`.

## How the application is built

`UndertowApplication.initializeUndertowApplication(configuration)` reads `http.port` and calls
`initializeUndertowApplication(configuration, port)`. The tests call the second form with a port of their own.
The parts are made in this order, on the calling thread. Each later part is given the earlier ones. A part that is a
subsystem is added to the application's `Lifecycles` as soon as it is made, under the name in the last column, so
the order of the subsystems is the order in which they were made.

| Step | What is made | Subsystem |
|---|---|---|
| 1 | **The model.** When `graphql.schema` is not empty, the GraphQL schema file is parsed (`parseSchemaFile`), `GraphQLToJsonConverter` writes a JSON Schema for every [entity type](../glossary.md#entity-type), and `createJsonSpecification` builds the `JsonSchemaBasedSpecification` from them. The schema file is read from the class path when it is there, in a folder or in a jar, and from the file at the path otherwise. When `graphql.schema` is empty, the [specification](../glossary.md#specification) is built from the JSON Schema files and folders named in `specification.schema`, separated by commas, each without the spaces around it (`specificationSchemaFiles`, `JsonSchemaBasedSpecification.create`). A model with no entity type stops the start here, and so do a JSON Schema file without `$ref` at its root, a namespace and a name of an entity type longer than the stores have room for (`checkNames`). See [the model](core-model.md). | none |
| 2 | **The persistence provider.** `PersistenceConfigurator.configurePersistence` gives an `RxJsonPersistence`. | `Store` |
| 3 | **The threads the store is read on.** `new StoreReads()`: as many threads as there are processors, at least two, named `lds-store-read-0`, `lds-store-read-1` and so on. With them the threads a GraphQL query continues on after a search: a scheduler of RxJava's io kind, whose threads are named `lds-query-<n>` and are let go when they are not used. All of them are daemon threads. | `Store reads` |
| 4 | **The [saga log](../glossary.md#saga-log) pool.** `configureSagaLogProvider` finds the provider (`sagaLogInitializer`), checks the size of the pool of a saga log that has one (`checkSagaLogPool`, see [below](#the-saga-log-pool-checked-at-start)) and gives a `SagaLogPool`. | `Saga log pool` |
| 5 | **Search**, only when `SearchIndexConfigurator.configureSearchIndex` gives a `SearchIndex`: the search index, the index queue (`IndexQueueConfigurator`), its worker, and the rebuild when `search.index.rebuild` is true. The saga repository is given the queue. | `Search index`, `Index queue`, `Index queue worker`, `Index rebuild` |
| 6 | **The [transaction log](../glossary.md#transaction-log).** `configureTxLogRawdataClient` gives a `RawdataClient`. It is wrapped in a `TxlogRawdataPool` with `txlog.split.sources`, `txlog.default-source` and `txlog.rawdata.topic-prefix`, and with whether it keeps messages: not when `txlog.rawdata.provider` is `discard`. | `Transaction log` |
| 7 | **The saga repository.** `SagaRepository.Builder.build` registers the adapters and the two sagas, one for a write and one for a delete. Each saga has a step that adds to the index queue only when there is search. | none |
| 8 | **The saga observer.** `new SagasObserver(sagaRepository).start()` starts the thread `saga-observer`. | `Saga observer` |
| 9 | **The thread pool of the sagas.** A `SelectableThreadPoolExecutor` with `saga.threadpool.core`, `saga.threadpool.max`, `saga.threadpool.keepalive.seconds` and a queue of `saga.threadpool.queue.capacity`. Its threads are named `sec-1`, `sec-2`, and so on. A task that does not fit is refused (`AbortPolicy`). A warning is logged when the queue capacity is not less than the core size. | `Saga thread pool` |
| 10 | **The recovery thread pool.** A scheduled pool of 10 threads (`SAGA_RECOVERY_THREADS`) named `saga-recovery-1` and so on. `Sagas` stops it first; it is a subsystem of its own so that a start that fails before `Sagas` is made stops it too. | `Saga recovery thread pool` |
| 11 | **The saga execution coordinator.** `SagaExecutionCoordinator` registers `saga.number-of-logs` saga logs in the pool. | in `Sagas` |
| 12 | **The recovery trigger.** A `SagaRecoveryTrigger` when `saga.recovery.enabled` is true, with `saga.recovery.interval.seconds.min` and `saga.recovery.interval.seconds.max`, each from 1 to 86400 seconds and the max not below the min; another value ends the start with `IllegalArgumentException: illegal configuration: ...`. The trigger has a thread of its own, `saga-recovery-trigger-<n>`. Without recovery there is no trigger. | `Sagas`: the coordinator, the trigger and the recovery thread pool |
| 13 | **The namespace controller.** `NamespaceController` with `namespace.default`, the sagas and, with search, the wait of a write that asks to be searchable (`SearchWait`), which lets at most half of the request threads wait at once. | none |
| 14 | **The GraphQL handler and the readiness checks** (in the constructor of `UndertowApplication`). With GraphQL, the schema file is parsed again and the handlers of `/graphql` and `/graphiql` are made. Then the readiness checks: the store, the saga log, the transaction log and, with search, the search index and the index queue. | `Readiness checks` |
| 15 | **The other HTTP handlers and the Undertow server** (in the constructor). The chain described in [The HTTP handler chain](#the-http-handler-chain) and an Undertow server with one HTTP listener on `http.host` and the port, an I/O thread for each processor (at least two) and eight request threads for each I/O thread. The server is not started yet. | `HTTP server` |

The log of a start shows the order. This is the log of LDS started from its image, in memory with the example model,
each line shown from its message on. The lines of the GraphQL schema builder are left out.

```sh
docker run --rm -p 127.0.0.1:9090:9090 descoped/lds
```

```
Initializing Linked Data Store (LDS) server ...
Initializing specification ...
Managed domains: /Company /Person
Creating specification using GraphQL schema: schemas/schema.graphql
Initializing primary persistence ...
Using persistence provider: mem
Persistence provider initialization attempt # 1
Persistence service-provider configured
Initializing saga-log pool ...
Using saga-log-pool provider-class: no.cantara.sagalog.memory.MemorySagaLogInitializer
SagaLogPool provider initialization attempt # 1
SagaLogPool initialized!
Initializing search-index ...
GraphQL Search is disabled. Skipping search index initialisation
Initializing transaction-log ...
Using transaction-log provider: discard
Transaction-log provider initialization attempt # 1
Transaction-log initialized
Initializing saga repository ...
Initializing saga observer ...
Initializing saga thread-pool ...
Initializing saga-recovery thread-pool ...
Initializing saga-execution-coordinator ...
Initializing saga-recovery-trigger ...
Initializing namespace-controller ...
Initializing Http handlers ...
Initializing GraphQL Web API ...
...
Initializing health handlers ...
Using http prefix: /
Initializing CORS-handler ...
Initializing Undertow ...
Starting RxJava schedulers ...
Starting Linked Data Store ...
Starting Store ...
Starting Store reads ...
Starting Saga log pool ...
Starting Transaction log ...
Starting Saga observer ...
Starting Saga thread pool ...
Starting Saga recovery thread pool ...
Starting Sagas ...
Starting saga-recovery-trigger ...
Starting Readiness checks ...
Starting HTTP server ...
starting server: Undertow - 2.4.4.Final
...
Started Linked Data Store server. PID 1
Listening on 0.0.0.0:9090
Server started in 309ms..
```

With search on, the log has `Search index provider configured: solr` and `Initializing index queue ...` after the
saga log pool, and the start has `Starting Search index ...`, `Starting Index queue ...` and
`Starting Index queue worker ...` between `Starting Saga log pool ...` and `Starting Transaction log ...`. With a
transaction log that keeps nothing durable the index queue is in memory, and a warning says so:

```
The index queue is in memory, as the transaction log (discard) is: updates the search index has not taken when LDS
stops are lost, and are found again only by a rebuild of the index
```

With a durable transaction log the log says `The index queue is kept in postgres, where the transaction log is`. When
no index queue provider has the name of the transaction log provider, the start ends with `No index queue provider for
the transaction log provider <name>: the queue is kept where the transaction log is`.

The GraphQL schema file is parsed twice: once for the model, and once more in the constructor for the GraphQL
API.

### How the providers are found

Every provider is found with `java.util.ServiceLoader`. LDS runs on the class path, so a provider is found
through its file in `META-INF/services`. The `provides` clause of its module descriptor is not read then.

| Part | Service interface | Chosen by | Configuration it is given |
|---|---|---|---|
| Persistence | `io.descoped.lds.api.persistence.PersistenceInitializer` | `persistence.provider` equals the value of the `@ProviderName` annotation on the class. The instance must give the same id from `persistenceProviderId()`. | The keys the provider names in `configurationKeys()`. Each must be configured, or the start fails with `Configuration missing for: [...]`. It is also given `namespace.default` and the names of the entity types. |
| Saga log | `no.cantara.sagalog.SagaLogInitializer` | `sagalog.provider` equals the name of the class, without the spaces around it. A value that is missing, or that names no provider on the class path, stops the start with the key and the names of the providers there are. | Every key that starts with `sagalog.config.`, without that prefix. |
| Search | `io.descoped.lds.api.search.SearchIndexProvider` | `search.index.provider` equals `getProviderId()`. Only when `graphql.search.enabled` is true. | The whole configuration as a map. `SearchIndexProvider.configurationKeys()` is not read, so core does not check that the keys of the search provider are configured. |
| Index queue | `io.descoped.lds.api.search.IndexQueueProvider` | `txlog.rawdata.provider` equals `providerId()`. Only with search, and not when the transaction log is `discard` or `memory`. | The whole configuration as a map. The queue in PostgreSQL reads the keys of the transaction log in PostgreSQL. |
| Transaction log | Found by `RawdataClient.create` of `io.descoped.rawdata:rawdata-client-api`. | `txlog.rawdata.provider` is the name of the provider. | Every key that starts with `txlog.config.`, without that prefix. |

The persistence providers and their ids are in [the persistence interface](persistence-api.md). The search
provider and the index queue are in [search](search.md).

### Trying again at start

A store may not be up when LDS starts. Three of the parts are therefore initialized by `StartAttempts.until`, which
tries again until a time has passed. A wait of 0 means one attempt. The time between two attempts is drawn anew each
time, from half the interval to one and a half times it (`Jitter.around`), so that several LDS that start together
do not keep trying at the same moments; it never goes past the end of the longest wait.

| Part | Longest wait | Time between attempts |
|---|---|---|
| Persistence | `persistence.initialization.max-wait-seconds` | One second, give or take half. There is no key for it. |
| Saga log | `sagalog.provider.initialization.max-wait-seconds` | `sagalog.provider.initialization.retry-interval-seconds`, give or take half |
| Transaction log | `txlog.rawdata.provider.initialization.max-wait-seconds` | `txlog.rawdata.provider.initialization.retry-interval-seconds`, give or take half |

A `RuntimeException` of an attempt is tried again, unless it is a fault of the configuration, which no later attempt
can mend (`StartAttempts.isFaultOfConfiguration`): an `IllegalArgumentException`, which a value the provider refuses
and a number that is not one are, and a `ProviderException`, a provider that is not there. Such a fault ends the start
at once, whatever the wait. An engine that cannot be reached, or that refuses the user, fails in another way and is
tried again. The search provider is not tried again. The index queue in PostgreSQL waits for its database itself, for
as long as the transaction log does (see [search](search.md)).

Each attempt writes one line to the log, `... initialization attempt # n`, and an attempt that fails and is tried
again writes `... could not be made, tried again: <the exception>`. When the wait is over, the exception of the last
attempt is thrown and the start fails. This is LDS started with the PostgreSQL provider and nothing listening on the
port, with a wait of 3 seconds:

```sh
docker run --rm -e LDS_PERSISTENCE_PROVIDER=postgres -e LDS_POSTGRES_DRIVER_PORT=1 \
  -e LDS_POSTGRES_DRIVER_PASSWORD=x -e LDS_PERSISTENCE_INITIALIZATION_MAX_WAIT_SECONDS=3 descoped/lds
```

```
... 19:04:50.197Z [main] INFO  ...StartAttempts - Persistence provider initialization attempt # 1
... 19:04:51.249Z [main] INFO  ...StartAttempts - Persistence provider could not be made, tried again: ...
... 19:04:52.672Z [main] INFO  ...StartAttempts - Persistence provider initialization attempt # 2
... 19:04:53.678Z [main] ERROR ...UndertowApplication - LDS could not be made; what was made is stopped
Exception in thread "main" com.zaxxer.hikari.pool.HikariPool$PoolInitializationException: Failed to initialize ...
...
Caused by: org.postgresql.util.PSQLException: Connection to localhost:1 refused. Check that the hostname and ...
...
Caused by: java.net.ConnectException: Connection refused (connect failed)
```

The process ended with exit code 1. An attempt takes a second of its own here, the time the pool waits for a
connection, so the wait of 3 seconds holds two attempts.

A configuration that is wrong ends the start at once, also when the wait is long: a `postgres.driver.port` that is
not a number, a transaction log provider that is not found, a transaction log in PostgreSQL without a password, a
`sagalog.config.cluster.name` the saga log in PostgreSQL refuses, a `persistence.fragment.capacity` that is not a
number. A persistence provider or a saga log provider that is not found fails before the attempts, and so do a
`persistence.provider` or a `sagalog.provider` that is not set, a model with no entity type and a saga log pool that
is too small. With `LDS_TXLOG_RAWDATA_PROVIDER=nosuch` and a wait of 3 seconds:

```
... 19:04:49.720Z [main] INFO  ...StartAttempts - Transaction-log provider initialization attempt # 1
... 19:04:49.722Z [main] ERROR ...UndertowApplication - LDS could not be made; what was made is stopped
Exception in thread "main" ...ProviderException: No provider named 'nosuch'; available: [discard, memory, postgres]
```

With `LDS_SAGALOG_PROVIDER=nosuch` the start ends with this, where `[...]` names the classes of the two saga log
providers of the image, `no.cantara.sagalog.memory.MemorySagaLogInitializer` and
`no.cantara.sagalog.postgres.PostgresSagaLogInitializer`:

```
... IllegalStateException: No saga log provider nosuch (sagalog.provider); there are: [...]
```

### The saga log pool, checked at start

Before the saga log provider is initialized, `checkSagaLogPool` refuses a pool of connections smaller than
`saga.number-of-logs` + 11 (`sagalog.config.connection-pool.max-size`, or the provider's default of it). A saga log
provider whose options do not name the key keeps its logs without a pool and is not checked, also when the key is
given, as the defaults of the server give it for every provider. [The saga log in
PostgreSQL](saga.md#the-saga-log-in-postgresql) explains the size.

### When the start fails

When a part cannot be made, `initializeUndertowApplication` logs `LDS could not be made; what was made is stopped`,
stops every subsystem made before it, in the reverse order and with the time of a stop for each, and throws what went
wrong. `Server.main` then stops what the process made (RxJava's shared schedulers) and lets the exception end the
main thread: it is printed as `Exception in thread "main" ...`, and the process ends with exit code 1.

This holds wherever the start fails: in a part that is tried again (the examples above), and in a part made later,
such as the saga observer or the thread pools, whose threads are stopped. Each of these ended the process with exit
code 1, within a second:

| Variable | What it ended with |
|---|---|
| `LDS_HTTP_CORS_ALLOW_ORIGIN=[` | `java.util.regex.PatternSyntaxException: Unclosed character class near index 0` |
| `LDS_SAGA_RECOVERY_INTERVAL_SECONDS_MIN=90` (more than the `max`) | `java.lang.IllegalArgumentException: illegal configuration: intervalMaxSec < intervalMinSec` |
| `LDS_HTTP_REQUEST_DUMP=yes` | `ConfigurationException: Configuration key 'http.request.dump' from env LDS_HTTP_REQUEST_DUMP is not a valid boolean: 'yes' (expected true or false)` |
| `LDS_SAGA_THREADPOOL_CORE=x` | `ConfigurationException: Configuration key 'saga.threadpool.core' from env LDS_SAGA_THREADPOOL_CORE is not a valid int: 'x' (For input string: "x")` |
| `LDS_GRAPHQL_SEARCH_ENABLED=true LDS_SEARCH_INDEX_PROVIDER=testSearchIndex` | `java.lang.IllegalStateException: No search index provider found for providerId: testSearchIndex` |

A failure in `start` is handled by `Lifecycles.start`: when a subsystem cannot start, every subsystem is stopped,
those after it that did not start included, and the start fails with `IllegalStateException: <name> could not
start`. A port that is taken fails so: the log shows every subsystem started up to `Starting HTTP server ...`, and
then

```
Exception in thread "main" java.lang.IllegalStateException: Linked Data Store could not start
...
Caused by: java.lang.IllegalStateException: HTTP server could not start
...
Caused by: java.lang.RuntimeException: java.net.BindException: Address already in use
...
Caused by: java.net.BindException: Address already in use
```

The process ended with exit code 1. That was a second LDS started in the network of a running one
(`docker run --network container:<the first> descoped/lds`).

## The HTTP handler chain

The constructor of `UndertowApplication` builds one chain. A request passes it from the top:

```mermaid
flowchart TD
    L["Undertow listener<br/>http.host, http.port"] --> C["CORSHandler<br/>answers a preflight request itself"]
    C --> G["GracefulShutdownHandler<br/>counts the requests in flight;<br/>answers 503 while the application stops"]
    G --> P["PathHandler for http.prefix<br/>404 for a path outside the prefix"]
    P --> D["request dump<br/>only when http.request.dump is true"]
    D --> R[PathHandler]
    R -->|"/graphql, exact, only with GraphQL"| GQ[GraphqlHttpHandler]
    R -->|"/graphiql, exact, only with GraphQL"| GI[the GraphiQL page]
    R -->|"/health/alive and /ping, exact"| OK[200]
    R -->|"/health/ready, exact"| RH[ReadinessHandler]
    R -->|"/, prefix"| N[NamespaceController]
```

The `PathHandler` for the prefix is left out when `http.prefix` is empty. LDS then answers as with the prefix `/`.

The `GracefulShutdownHandler` is inside the `CORSHandler`, so that its 503 has the CORS headers and a browser can
read the answer. `ApplicationStopTest` checks it. A handler that must count as a request in flight goes inside the
`GracefulShutdownHandler`.

There is no handler for authentication, and the listener is plain HTTP.

### The paths

| Path | Handler | Answer |
|---|---|---|
| `/ping`, `/health/alive` | `ResponseCodeHandler` | 200 with no body, for every method, whenever the process answers. Nothing is checked. |
| `/health/ready` | `ReadinessHandler` | 200 when LDS is `UP` or `DEGRADED`, 503 when it is `DOWN`, with a JSON body, for every method. See [Readiness](#readiness). |
| `/graphql` | `GraphqlHttpHandler` | Only when `graphql.enabled` is true and `graphql.schema` is not empty. See [GraphQL](core-graphql.md). |
| `/graphiql` | Undertow resource handler | Only with `/graphql`. Redirects to `/graphiql/`, which gives `graphiql.html` from the class path. The page loads its scripts from `unpkg.com` and sends its queries to `/graphql` under the same prefix. |
| Every other path | `NamespaceController` | See [the way in](core-rest.md#the-way-in). |

These paths are matched exactly, and the case of the letters counts. One `/` at the end is the same path:
`/ping/` gives 200. `/ping/x` is not a health path. It goes to the `NamespaceController`, which answers 400
`Unsupported namespace: "ping"`, and `/PING` is answered in the same way. So is `/graphql` when GraphQL is off.

What `NamespaceController` does with every other path (the namespace, `?schema`, `/source/`, the answer
`Unsupported namespace`) and what `DataController` does then are in [the way in](core-rest.md#the-way-in), and how
it reads the time a request names is in [the time of the request](core-rest.md#the-time-of-the-request).
`GET /source/{source}`, answered by `SourceHandler`, is in [topics and sources](core-write-path.md#topics-and-sources);
any other method there, `HEAD` included, is answered 400 `Unsupported managed resource method: <method>`.

### The CORS handler

`CORSHandler` is given the list of origin patterns, the methods and the headers from the configuration. The
patterns are regular expressions, split at commas, and an origin must match one of them as a whole. The preflight
answer has the status 204.

- A request without an `Origin` header is passed on unchanged.
- A request with an `Origin` that matches, and a method other than `OPTIONS`, is passed on with
  `Access-Control-Allow-Origin` set to the origin sent, `Vary: Origin`, and `Access-Control-Expose-Headers` set to
  the list of `http.cors.allow.header` and `LDS-Searchable`, the header that says whether a write is searchable,
  sorted by name. With `http.cors.allow.credentials` it also has `Access-Control-Allow-Credentials: true`.
- An `OPTIONS` request with an `Origin` is a preflight request. It is answered by the handler and not passed on
  when the origin matches, there is one `Access-Control-Request-Method` and it is in `http.cors.allow.methods`,
  and every name in `Access-Control-Request-Headers` is in `http.cors.allow.header` (the case of a header name
  does not matter). The answer has the allowed origin, methods and headers and `Access-Control-Max-Age`, and
  with `http.cors.allow.credentials` also `Access-Control-Allow-Credentials: true`.
- A request that fails one of these tests, or has more than one `Origin` header, is passed on without CORS
  headers. It is not refused. The next handler answers it as it answers any request.

```sh
curl -s -i -X OPTIONS -H 'Origin: https://app.example' -H 'Access-Control-Request-Method: PUT' \
  -H 'Access-Control-Request-Headers: content-type' http://localhost:9090/ns/Person/1
```

```
HTTP/1.1 204 No Content
Access-Control-Allow-Origin: https://app.example
Vary: Origin
Access-Control-Allow-Headers: Content-Type,Authorization
Access-Control-Max-Age: 900
Access-Control-Allow-Methods: PUT,HEAD,POST,DELETE,GET
Date: Tue, 24 Nov 2026 23:22:31 GMT
```

A preflight request for a method that is not allowed is passed on, and the handler of a document answers the
`OPTIONS` request itself:

```sh
curl -s -i -X OPTIONS -H 'Origin: https://app.example' -H 'Access-Control-Request-Method: PATCH' \
  http://localhost:9090/ns/Person/1
```

```
HTTP/1.1 400 Bad Request
Connection: keep-alive
Content-Type: text/plain
Content-Length: 44
Date: Tue, 24 Nov 2026 23:22:31 GMT

Unsupported managed resource method: OPTIONS
```

The methods and headers of a preflight answer are kept in a `Set`, so their order in the answer differs from one
start to the next.

### The prefix and the request dump

With `http.prefix=/lds` every path above is under `/lds`, and a path outside it is answered 404 with no body.
The default is `/`. Seen with `LDS_HTTP_PREFIX=/lds`: `/lds/ping` gives 200 and `/ping` gives 404.

With `http.request.dump=true` the chain has the request dump handler of Undertow (`Handlers.requestDump`). It
writes every request and its answer, headers included, to the log at level INFO under the logger
`io.undertow.request.dump`.

`SourceHandler` takes the source from the path under the prefix (`exchange.getRelativePath()`), as
`NamespaceController` routes on it, so `/lds/source/A` asks for the source `A`.

Not finished: the addresses in the answer to `?schema` do not follow the prefix. They are written without it:
`/lds/ns?schema` gives `["/ns/Company?schema","/ns/Person?schema"]`.

## Readiness

`/health/ready` says whether LDS can take writes. `Readiness` asks every part a write needs, side by side, each
within 2 seconds (`CHECK_TIMEOUT`), and `ReadinessHandler` answers with the worst of their states and one entry for
each, in the order of the checks. It holds no thread while it waits for the answers.

| Check | What is asked | When it fails |
|---|---|---|
| `persistence` | A read of one document of the first entity type by name, in a read transaction opened and closed on a thread of `StoreReads`. | `DOWN` |
| `sagaLog` | The ids of the saga logs of the cluster (`SagaLogPool.clusterWideLogIds`): a query of its database for the saga log in PostgreSQL, an answer from memory or from its files for the others. The entry has `logs`, their number. See [the readiness of the saga log](saga.md#the-readiness-of-the-saga-log). | `DOWN` |
| `transactionLog` | The last message of the topic of the default source. The entry has `keepsMessages`, false for `discard`. | `DOWN` |
| `search` | Only with search: `SearchIndex.health()`, which the Solr provider answers with a query of no rows on its core. | `DEGRADED` |
| `indexQueue` | Only with search: the number of updates in the index queue and the time the oldest was added (`IndexQueue.lag`). The entry has `durable` (false for the queue in memory), `updates` and, when there are updates, `oldest`. | `DOWN`. It is `DEGRADED` when it answers and the oldest update has waited more than a minute (`INDEX_LAG_DEGRADED`). |

The saga log and the transaction log have clients that block (JDBC), so they are asked on a virtual thread of their
own, which is interrupted when the check is given up. A check that does not answer in 2 seconds has the entry
`"error": "no answer within 2000 ms"`; a check that fails has the simple name of the class of the exception as its
`error`, and its message goes to the log only, as a warning, since it can name hosts and databases. Every answer
that is not `UP` is also logged as a warning: `LDS is DEGRADED: [...]`.

The answer of LDS in memory, as the image starts:

```sh
curl -s http://localhost:9090/health/ready
```

```json
{
  "status": "UP",
  "checks": {
    "persistence": {"status": "UP", "millis": 9},
    "sagaLog": {"status": "UP", "millis": 2, "logs": 30},
    "transactionLog": {"status": "UP", "millis": 0, "keepsMessages": false}
  }
}
```

The answer of the whole stack of the [compose file](server.md#the-compose-file), with search:

```json
{
  "status": "UP",
  "checks": {
    "persistence": {"status": "UP", "millis": 34},
    "sagaLog": {"status": "UP", "millis": 1, "logs": 30},
    "transactionLog": {"status": "UP", "millis": 1, "keepsMessages": true},
    "search": {"status": "UP", "millis": 3},
    "indexQueue": {"status": "UP", "millis": 0, "durable": true, "updates": 0}
  }
}
```

The answer of LDS in memory with search on and nothing listening at `search.index.url`, with the status 200:

```json
{
  "status": "DEGRADED",
  "checks": {
    "persistence": {"status": "UP", "millis": 8},
    "sagaLog": {"status": "UP", "millis": 0, "logs": 30},
    "transactionLog": {"status": "UP", "millis": 1, "keepsMessages": false},
    "search": {"status": "DEGRADED", "millis": 2, "error": "ConnectException"},
    "indexQueue": {"status": "UP", "millis": 0, "durable": false, "updates": 0}
  }
}
```

`/ping` and `/health/alive` answer 200 whenever the process does, so that a liveness probe does not restart LDS for
a part it needs that does not answer. `Readiness.close`, the stop of the subsystem `Readiness checks`, ends the
threads of checks that still wait.

## Start

`UndertowApplication.start` starts the subsystems in the order they were made (`Lifecycles.start`), and logs
`Starting <name> ...` for each. Most are live once they are made and do nothing more. Four do:

- `Index queue worker` starts the thread of the worker, `lds-index-queue-<n>`, which sends the queue to the index.
- `Index rebuild`, when it was asked for, starts the rebuild on a virtual thread, `lds-index-rebuild`.
- `Sagas`, when there is a recovery trigger, asks the coordinator to complete the unfinished sagas in the saga logs
  of this instance (`SagaExecutionCoordinator.completeLocalIncompleteSagas`, on the recovery thread pool), and starts
  the trigger when that is done, whether it failed or not. The start does not wait for the recovery.
- `HTTP server` starts the Undertow server, which opens the port.

Then `start` logs the process id and the address it listens on.

`Server.main` then calls `enableSagaExecutionAutomaticDeadlockDetectionAndResolution`, which starts the thread
`Saga-Threadpool-Watchdog` of the coordinator. The test server does not call it.

## Stop

`UndertowApplication.stop()` stops the subsystems one at a time, in the reverse order of the one they were made in
(`Lifecycles.stop`), so that a subsystem stops before what it needs does. A saga hands each of its steps to the
thread pool of the sagas, writes each step to its saga log and writes to the stores and the index queue; so the sagas
that are running complete before any of those is stopped. Each subsystem is given the time of the stop,
10 seconds (`STOP_TIMEOUT`), and waits that time at most: the table says what each one waits for.

| Order | Subsystem | What its stop does |
|---|---|---|
| 1 | `HTTP server` | `GracefulShutdownHandler.shutdown` makes every request from here on get 503 Service Unavailable, and the stop waits for the requests that are being handled, the time of the stop at most; after that a warning is logged. Then the Undertow server stops, also when the wait was interrupted, closing a connection that is still open one second later (`SHUTDOWN_TIMEOUT`), so a client that sends its body slowly does not hold the stop. |
| 2 | `Readiness checks` | The threads of checks that still wait are ended. |
| 3 | `Sagas` | The recovery stops: `SagaRecoveryTrigger.stop` shuts down the thread of the trigger and then the recovery thread pool, the two within the time of the stop together, or without a trigger the recovery thread pool alone, because a write also uses it for recovery. Then the stop waits for the sagas that are running, the time of the stop at most, and logs a warning after that. Then the watchdog is told to stop (`SagaExecutionCoordinator.shutdown`), also when a wait before it was interrupted. See [how LDS stops the sagas](saga.md#how-lds-stops-the-sagas). |
| 4 | `Saga recovery thread pool` | Stopped as the pools are (below); `Sagas` has stopped it already, so this ends at once. |
| 5 | `Saga thread pool` | Stopped as the pools are. A walk of a saga that waits in its queue is cancelled, so its saga fails and gives back its saga log. |
| 6 | `Saga observer` | Stopped: the stop waits for its thread to end, the time of the stop at most, and logs a warning after that. |
| 7 | `Transaction log` | Its client is closed. |
| 8 | `Index rebuild` | Only when it was asked for. A rebuild that is not done is given up, with a warning, and its thread is stopped as the pools are, so the stop waits for its read transaction to be closed the time of the stop at most. |
| 9 | `Index queue worker` | Stops after the round it is sending, the time of the stop at most; then its thread is interrupted and gets one second (`Pools.GRACE`) to end. The updates it has not removed stay in the queue. |
| 10 | `Index queue` | Closed. |
| 11 | `Search index` | Closed: the Solr provider closes its client. |
| 12 | `Saga log pool` | Shut down. After that it gives out no log. |
| 13 | `Store reads` | No read starts after this; the reads that run are given the time of the stop, and are then interrupted. The threads of queries are let go. |
| 14 | `Store` | `RxJsonPersistence.close`. |

The subsystems that were not made (search without a search index, the rebuild when it was not asked for) are not in
the list. `Server` stops RxJava's shared schedulers after the application (see [the server](server.md)). A saga that
is still running when its thread pool is shut down fails if it hands a step to the pool. Its saga log holds what it
did, and the saga is recovered from it later.

A pool of threads is stopped by `Pools.stop`: it takes no more work, and the work it has taken, running or waiting
in its queue, may complete within the time of the stop. Then what still runs is interrupted, a task that waits and
is a `Future` is cancelled, so that whoever waits for it is told, and the threads get one second more
(`Pools.GRACE`); a warning is logged for each.

`stop(timeout)` is the same with another time. Every wait of the table follows it, and a pool that is interrupted
adds at most a second, so `stop(Duration.ofMillis(200))` with a saga whose step does not end takes the 200 ms of the
running sagas, the 200 ms of the saga thread pool and the second of its threads (`ApplicationStopTest`). Four more
things hold:

- A subsystem that fails to stop is logged at level ERROR (`<name> did not stop cleanly`), and the subsystems after
  it are stopped all the same. A stop that is interrupted is logged at level ERROR as `Interrupted while stopping
  <name>`, and the subsystems after it are stopped as well, with the thread still interrupted.
- The application is stopped once. A second call returns at once and does not wait for the first. `Server.main`
  does not call it: it puts RxJava's shared schedulers and the application in a `Lifecycles` of its own, and stops
  that in a `finally` block, when the start fails and when its shutdown hook interrupts it (see [the
  server](server.md)). That too is stopped once.
- No subsystem is added while the subsystems stop: `Lifecycles.add` then throws `IllegalStateException: The server
  is stopping: <name> is not added`.
- A stop on a thread that is interrupted does not wait: the stop of every subsystem is called, each wait ends at
  once, and each pool is interrupted at once. The HTTP server is stopped and the thread of the index queue worker
  ends all the same.

What a client and the log see while LDS stops (the 503 answers, the waits, the exit code 143) is in
[stopping](../user/operations.md#stopping). The 503 of a request that has an `Origin` has the CORS headers, and a
preflight request is answered 204 during the stop as well, because the `CORSHandler` answers it before the
`GracefulShutdownHandler` sees it.

## Configuration

Core reads its configuration from a `DynamicConfiguration` (`io.descoped.config:dynamic-configuration`). The
caller builds it. `UndertowApplication.DEFAULT_CONFIGURATION_RESOURCE_PATH` is the name of the file with the
defaults of core, `application-defaults.properties`, which `Server` and the tests read first. `Server` reads the
defaults of the server over them, and those differ for some keys: see [the server](server.md).

An environment variable or a system property sets only a key that one of the files has. So a key that core reads gets a
default in `application-defaults.properties` when it is added. The rule holds for the keys under `sagalog.config.` and
`txlog.config.` too: with the defaults of core alone, `LDS_SAGALOG_CONFIG_X=1` sets nothing, and `Server` refuses to
start with it (see [the server](server.md#the-rules-of-dynamic-configuration-3)).

| Key | Default in core | Meaning |
|---|---|---|
| `http.host` | `0.0.0.0` | The address the HTTP listener binds to. |
| `http.port` | `9090` | The port of the HTTP listener. |
| `http.prefix` | `/` | The path every address of LDS is under. |
| `http.request.dump` | `false` | True writes every request and its answer to the log. |
| `http.cors.allow.origin` | `.*` | Regular expressions for the origins that are allowed, separated by commas. |
| `http.cors.allow.header` | `Content-Type,Authorization` | The request headers a preflight request may ask for, separated by commas. Also sent, with `LDS-Searchable`, as `Access-Control-Expose-Headers`. |
| `http.cors.allow.methods` | `POST,GET,PUT,DELETE,HEAD` | The methods a preflight request may ask for, separated by commas. |
| `http.cors.allow.credentials` | `false` | True adds `Access-Control-Allow-Credentials: true`. |
| `http.cors.allow.max-age` | `900` | The value of `Access-Control-Max-Age`, in seconds. |
| `namespace.default` | `ns` | The namespace LDS answers for. Also given to the persistence provider and to the GraphQL schema builder. At most 64 bytes in UTF-8. |
| `graphql.schema` | empty | The GraphQL schema file that is the model. Empty: the model is read from `specification.schema`. |
| `specification.schema` | empty | JSON Schema files and folders, separated by commas. Read only when `graphql.schema` is empty. |
| `graphql.enabled` | `true` | True adds `/graphql` and `/graphiql`, when `graphql.schema` is not empty. |
| `graphql.search.enabled` | `false` | True makes LDS find a search provider and make the index queue. A write then also adds an update to the queue. |
| `search.index.provider` | empty | The id of the search provider. Read only when `graphql.search.enabled` is true. |
| `search.index.rebuild` | `false` | True rebuilds the search index from storage at start. See [search](search.md). |
| `search.index.commit-within` | `1000` | Within how many milliseconds Solr makes a write searchable. Read by the Solr provider. |
| `persistence.provider` | empty | The id of the persistence provider. It has no default: a start without it ends with `persistence.provider is not set: name the persistence provider, such as mem, postgres or neo4j`. |
| `persistence.initialization.max-wait-seconds` | `0` | The longest time to try to initialize the persistence provider. |
| `sagalog.provider` | `no.cantara.sagalog.memory.MemorySagaLogInitializer` | The class name of the saga log initializer. |
| `sagalog.provider.initialization.max-wait-seconds` | `0` | The longest time to try to initialize the saga log. |
| `sagalog.provider.initialization.retry-interval-seconds` | `1` | The time between two attempts, give or take half. |
| `sagalog.config.*` | `cluster.owner=lds`, `cluster.name=lds-test`, `cluster.instance-id=01` | Given to the saga log initializer without the prefix. The owner is the schema of the tables of the saga log in PostgreSQL, so letters, digits, `_` and `-`. |
| `saga.number-of-logs` | `50` | The number of saga logs the coordinator registers. |
| `saga.threadpool.core`, `saga.threadpool.max`, `saga.threadpool.keepalive.seconds`, `saga.threadpool.queue.capacity` | `100`, `200`, `60`, `20` | The thread pool of the sagas. The comments in `application-defaults.properties` say how to size it. |
| `saga.recovery.enabled` | `true` | True makes LDS recover unfinished sagas at start and then at intervals. |
| `saga.recovery.interval.seconds.min`, `saga.recovery.interval.seconds.max` | `30`, `60` | The time between two recovery passes is a random number of seconds between these. |
| `saga.commands.enabled` | `false` | True passes the commands in the `saga` query parameter of a write to the saga. |
| `txlog.rawdata.provider` | `discard` | The name of the transaction log provider. It also chooses the index queue. |
| `txlog.rawdata.provider.initialization.max-wait-seconds` | `0` | The longest time to try to initialize the transaction log. |
| `txlog.rawdata.provider.initialization.retry-interval-seconds` | `1` | The time between two attempts, give or take half. |
| `txlog.config.*` | none | Given to the transaction log provider without the prefix. |
| `txlog.split.sources` | `false` | True gives every source a transaction log of its own. |
| `txlog.default-source` | `default` | The source of a write that names none. The only source when `txlog.split.sources` is false. A blank value counts as `default`. |
| `txlog.rawdata.topic-prefix` | `txlog-` | Put before the source to make the name of a topic of the transaction log. Spaces around it are taken off. |

The keys of the saga and the transaction log are explained in [the write path](core-write-path.md), and those of
search in [search](search.md).

The code has a default of its own for some keys, used when no file has the key: `http.request.dump`,
`graphql.enabled`, `graphql.search.enabled`, `search.index.rebuild`, `http.cors.allow.credentials`,
`txlog.split.sources`, `saga.commands.enabled` and `saga.recovery.enabled` are then false, `txlog.default-source`
is `default`, `txlog.rawdata.topic-prefix` is empty and `txlog.rawdata.provider` is `discard` for the index queue. The
numbers (`http.port`, `http.cors.allow.max-age`, the thread pool, the number of saga logs, the waits and intervals)
and `specification.schema` are read with `getInt` and `get`, which throw `Missing configuration key` when no file has
the key. The other texts are read with `find(key).orElse(null)` and are not checked for null. The three lists of
`http.cors.allow.*` are split at once, so a configuration without them ends in a `NullPointerException`. A
configuration without `http.prefix` gets no prefix.

The lists of `http.cors.allow.*` and `specification.schema` are split at commas, and an entry is what is between
two commas without the spaces around it: `POST, GET` is `POST` and `GET`.

## The module descriptor

The module is `io.descoped.lds.core` (`src/main/java/module-info.java`).

- It `requires` the two LDS interfaces (`io.descoped.lds.persistence.api`, `io.descoped.lds.search.api`), the
  configuration (`io.descoped.dynamic.config`), the saga library (`no.cantara.saga.api`,
  `no.cantara.saga.execution`, `no.cantara.sagalog`, `no.cantara.concurrent.futureselector`), the transaction log
  (`io.descoped.rawdata.api`), Undertow (`undertow.core`, `xnio.api`), GraphQL (`com.graphqljava`,
  `com.graphqljava.extendedscalars`), RxJava (`io.reactivex.rxjava3`), Jackson (`tools.jackson.core`,
  `tools.jackson.databind`, `jackson.dataformat.msgpack`), the validator (`com.networknt.schema`), Tika
  (`org.apache.tika.core`), `org.slf4j`, and from the JDK `java.net.http` and `jdk.unsupported`.
- It `uses` the four service interfaces it loads: `PersistenceInitializer`, `SearchIndexProvider`,
  `IndexQueueProvider` and `SagaLogInitializer`.
- It provides no service.
- It `exports` `io.descoped.lds.core`, which holds `UndertowApplication`, and `io.descoped.lds.core.lifecycle`, which
  `Server` uses.
- It `opens` `io.descoped.lds.graphql.graphiql`, the package of the GraphiQL page.

LDS runs on the class path, so the descriptor is checked when the module is compiled and is not used at run time.

The main code and the descriptor hold nothing for the tests: the search index in memory that the tests use is in the
tests, and `CoreModuleTest` holds the module to that.

Not finished: no `requires` of the descriptor is `transitive`, though the public
methods of `UndertowApplication` return types of other modules and of packages that are not exported. The
compiler does not report this, because the lint categories `exports` and `requires-automatic` are among those
the POM of core turns off.

## Tests

The tests named here start the application, or a part of it, in the JVM with the memory provider, and do not need
Docker. Other tests of core do: see [the write path](core-write-path.md).

`TestServer` (`src/test/java/io/descoped/lds/test/server`) calls
`UndertowApplication.initializeUndertowApplication(configuration, port)` in its constructor and gives the
address of a path with `testURL`. The host of that address is `http.host`, which is `0.0.0.0` in the tests.

`TestServerListener` is a TestNG listener. A test class names it with `@Listeners(TestServerListener.class)` and
declares a field of type `TestServer` or `TestClient` with `@Inject`. Before every test method the listener:

1. builds a configuration from `application-defaults.properties`, then `application_test.properties`, then the
   pairs of key and value in the `@ConfigurationOverride` annotation of the method, if it has one, and keeps it
   under the name of a profile: the value of the method's `@ConfigurationProfile` annotation, or `TEST_DEFAULT`;
2. stops the server of the test before, when that one had another configuration;
3. starts a server for the configuration if none is running, on a free port between 9000 and 9499
   (`findFreePort`), and puts it, or a `TestClient` for it, into the fields.

So tests that follow each other with the same configuration share one server and its data. A test whose
configuration differs from that of the test before gets a new server. The listener does not stop the last
server. It ends with the JVM of the tests.

`application_test.properties` sets the provider `mem`, the namespace `data`, the model
`gqlschema/schema.graphql`, search on with the provider `testSearchIndex` (so the index queue is in memory, as the
transaction log is `discard`), a saga log in files under `./target/test-sagalog`, no recovery, and
`graphql.enabled=false`. The provider `testSearchIndex` is `TestSearchIndex` with `SimpleSearchIndex`, a search index
in memory in the tests (`src/test/java/io/descoped/lds/core/search`), registered in the `META-INF/services` of the
test resources.

A test class that needs to stop its server starts one itself, as `ApplicationStopTest` does: it builds the
configuration, makes a `TestServer` on a free port between 9500 and 9999 and calls `getApplication().start()`.
`ApplicationStopTest` is in the package `io.descoped.lds.core.saga`, because it reads fields of
`SagaExecutionCoordinator` that are not public.

| Test class | What it holds this part to |
|---|---|
| `ApplicationStopTest` (JUnit) | The stop. The subsystems stop in the reverse order of the one they were made in, `HTTP server` first and `Store` last. The worker of the index queue runs from the start and its thread has ended after the stop; so have the threads the store is read on, and a read asked for after that fails. A saga that is running completes before the application stops. The stop waits for a saga for as long as it is told. A saga in the middle of its steps completes. A saga that outlasts the wait fails and leaves its log for recovery. A request that arrives while the application stops is answered 503, with the CORS headers, while the request in flight is answered 201. A request that is not completed in time does not hold the stop up. A saga whose step does not end holds the stop no longer than it is told, and a saga that waits in the queue of the thread pool when the pool is interrupted fails and gives back its saga log. An interrupted stop does not wait, and still stops the HTTP server and the thread of the index queue worker. A part that fails to stop does not keep the rest from stopping. After the stop the saga log pool gives out no log. Its saga log is `SlowTruncateSagaLogInitializer`, whose writes take time, so that a saga is still running when the server is stopped. |
| `LifecyclesTest` (JUnit) | Subsystems start in the order they were added and stop in the reverse order, once. One that cannot start stops every subsystem, also those not started. One that fails to stop does not keep the others running. None is added while they stop. Each is given the time of the stop. |
| `ReadinessTest`, `ReadinessHandlerTest` (JUnit) | The state is the worst of the checks, and the entries keep the order of the checks. A part that writes need is `DOWN` with its error, search is `DEGRADED`. Checks that do not answer are given up side by side after the time limit, and the thread of a check that is given up is interrupted. The index queue is `DEGRADED` when its oldest update has waited over a minute and `DOWN` when it does not answer. Over HTTP: 200 for `UP` and `DEGRADED`, 503 for `DOWN`, with an entry for each check. |
| `ModelAtStartTest` (JUnit) | A model with no entity type, or no model, stops the start at once with a text that names it. A namespace or an entity type over its limit stops the start. The files of `specification.schema` are taken without the spaces around their commas. |
| `GraphQLModelFileTest` (JUnit) | The GraphQL schema is read from the class path, in a jar or in a folder whose path is escaped in a URL, and from the file at the path otherwise. |
| `ConfigurationFaultsAtStartTest` (JUnit) | A value of the configuration that can never work ends the start at once, though the part is given 30 seconds: a transaction log provider that is not there, the transaction log in PostgreSQL without a password, a cluster name the saga log in PostgreSQL refuses, a value of the store that is no number. An engine that is not up is tried again until the wait is over. |
| `SagaLogProviderAtStartTest` (JUnit) | The saga log provider is found by the name of its class; a name that is missing or that no provider has stops the start with the key and the providers there are. |
| `SagaLogPoolAtStartTest` (JUnit) | A pool with room for the logs, the recovery and its own queries is taken; one connection short is refused with the keys to change; the default of the provider is checked when the key is not set; a saga log without a pool is not checked, also when the key is given. |
| `RecoveryPoolAtStartTest` (JUnit) | The recovery thread pool is a subsystem made before `Sagas`, and a start that fails at the recovery trigger stops it. |
| `CoreModuleTest` (JUnit) | The main code holds no search index for the tests, and the module provides nothing for them, exports no package for them and requires nothing only they need. |
| `CORSHandlerTest` (TestNG), `CORSHandlerRulesTest` (JUnit) | The CORS headers of a request and of a preflight request, on an Undertow server of its own. A request the rules do not allow goes on without them. |
| `CORSConfigurationTest` (TestNG) | The entries of the CORS lists are read without the spaces around their commas. |
| `NamespaceControllerTest` (TestNG) | 404 for `/`, and 400 `Unsupported namespace` for another namespace, also one that only begins with the name of the namespace. |
| `NamespaceSchemaTest` (TestNG) | `?schema` and `?schema=embed` on the namespace give a JSON array with more than one element. |
| `DataControllerTest` (TestNG) | 400 `Not a managed resource name: "bull"` for a path with an entity type the model does not have. Its other five tests are disabled. |
| `SourceTest` (TestNG) | `/source/{source}` with the transaction log in memory, split by source and not split, also under a prefix, and 409 with `discard`. |
| `PersistenceConfiguratorTest`, `SearchIndexConfiguratorTest` (TestNG) | A provider is found by its id. A key that is missing and a provider that is not there fail. |
| `JitterTest`, `RequestTimeTest` (JUnit) | The wait between attempts, and the reading of the time a request names. |
| `ServerTest` (TestNG) | The test server has a running HTTP listener. |

One test class of core is run with `./mvnw test -pl linked-data-store-core -Dtest=<Class>`, with the name of a
class above. A new test class that starts a server of its own is JUnit 6 with AssertJ. A test that takes its
server from `TestServerListener` is TestNG until core is revised.

`DevServer` (`src/test/java/io/descoped/lds/server`) is a main class for starting core from an IDE with the
memory provider. It does not start as it stands: see [Not finished](#not-finished).

## Rules to keep

- **Every subsystem is a `Lifecycle`**, added to the application's `Lifecycles` as it is made, after what it needs.
  They start in that order and stop in the reverse order, also when the start fails part of the way. A new pool of
  threads, client or worker is added there, never kept as a static or global pool. `ApplicationStopTest` holds the
  order of the stop.
- **A new handler goes inside the `GracefulShutdownHandler`**, or its requests are not counted and not completed
  before the stop goes on. The `CORSHandler` stays outside it.
- **No thread waits.** A handler never waits on an I/O thread: one that calls a store or a client moves off it first
  (`exchange.isInIoThread()`, then `exchange.dispatch(this)`), as `DataController` and `SourceHandler` do. A read of
  the store that is composed runs on a thread of `StoreReads`, which opens and closes its transaction there. A client
  that only blocks is asked on a thread of its own, as the readiness asks the saga log and the transaction log.
  Some handlers do not meet the rule yet: see [Not finished](#not-finished).
- **A provider is registered in `META-INF/services` and with `provides`.** LDS runs on the class path, where only
  the file in `META-INF/services` is read.
- **The process is configured from outside by environment variables**, which set only keys that a file has. A new
  key gets a default in `application-defaults.properties`.
- **`Server` stops the application when the process is asked to end.** The image relies on it. Do not add a thread
  or a hook that keeps `stop` from being reached.
- **No name from a request goes into a key, a topic or a path without being checked.** See the source name below.
- **The lint and Javadoc overrides in the POM of core are removed, not widened**, when core is revised.
- **No code for what came before.** No alias for a key that is renamed, and no code for an earlier configuration.

## Not finished

Not finished: this part of core is not revised yet. What is known to be incomplete or wrong is listed
here and where it belongs above.

- The answer to `?schema` does not follow `http.prefix`. See [The prefix and the request
  dump](#the-prefix-and-the-request-dump).
- `SourceHandler` puts the source of the address into the name of a topic without checking it. With
  `txlog.split.sources=true` and the transaction log in memory, `GET /source/a/b` is answered 500 with no body; the
  client of the transaction log refuses the name.
- `SearchIndexConfigurator` does not read `SearchIndexProvider.configurationKeys()`, so core does not tell at
  start that a key of the search provider is missing, as it does for the persistence provider.
- LDS answers for one namespace, `namespace.default`. Any other first part of a path is answered 400.
- A REST read, a write of a link or of a part of a document (which reads the document first), and `SourceHandler`
  wait on the request thread they move to: the first two for the store ([the way in](core-rest.md#the-way-in)),
  `SourceHandler` for the transaction log.
- `TestServerListener.findFreePort` looks for a free port first and the server binds it afterwards, so another
  process can take the port in between. `CORSHandlerTest` lets the system pick the port and says why in a
  comment.
- `DevServer` names the model files `spec/demo/contact.json` and `spec/demo/provisionagreement.json`. The test
  resources have no such files; the two schemas are in `spec/schemas`. Started with the test resources on the
  class path, `DevServer` ends with `java.lang.IllegalArgumentException: Unable to find resource:
  spec/demo/contact.json`.
- Six tests of the package `controller` are disabled in the source (`enabled = false`): five in
  `DataControllerTest` and `NamespaceControllerTest.thatPUTOnLegalNamespaceAndDocumentAcceptsWith200`.
