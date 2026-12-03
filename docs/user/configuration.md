---
title: "Configuration"
description: "Every key, its default and its meaning, and how keys are set."
order: 6
section: Reference
---

# Configuration of Linked Data Store

This document tells how Linked Data Store (LDS) is configured and lists every key that can be set: what it
means, its default and an example. It also shows which keys go together to choose where LDS keeps its data, and
what happens when LDS starts with a value that is wrong. It is for people who run LDS.

[Getting started](getting-started.md) shows how to start LDS from its image or build it from the repository. Most
commands in this document start LDS with `java` in the directory `linked-data-store-server` of the built
repository, and LDS listens on port 8080 in them. Without configuration the port is 9090. The image takes the same
keys; [In the image](#in-the-image) shows how.

## How a key is set

A key has a name, such as `http.port`, and a value. LDS reads its configuration once, when it starts. A change
is seen at the next start.

### The sources and their order

LDS collects the keys from these sources, in this order. A later source wins over an earlier one.

1. The defaults that are built into LDS. With them LDS keeps everything in memory.
2. The file `conf/application.properties`.
3. The file `conf_dev/application.properties`.
4. The environment variables whose names start with `LDS_`.
5. The system properties of the JVM.

The paths of the files are relative to the working directory, which is the directory LDS is started in. In the
image the working directory is `/lds`, so the file is `/lds/conf/application.properties`. A file that is not
there is passed over.

The built-in defaults are two files inside LDS, `application-defaults.properties` and then
`application-server-defaults.properties`. A file with one of these names in the working directory is read
right after the built-in one of the same name and wins over it. Do not give another file one of these names.

A profile adds files. With the variable `CONFIG_PROFILES=test` or the system property `config.profiles=test`,
each file of the list is followed by a file with `-test` before `.properties`:
`conf/application-test.properties` is read right after `conf/application.properties` and wins over it, and
`conf_dev/application.properties` wins over both. The variable has no `LDS_` prefix. Several profiles are
separated by commas. Without the variable and the property there is no profile.

### The properties file

`conf/application.properties` has one key on a line, `key=value`. A line that starts with `#` is a comment. The
file is read as UTF-8.

- A backslash in a value is written twice. One backslash alone is taken away: `https://app\.example` in the
  file gives the value `https://app.example`, and `https://app\\.example` gives `https://app\.example`.
  In a variable and in a system property a backslash is written once.
- Spaces at the end of a line belong to the value. With a space after `persistence.provider=mem`, LDS does not
  start and prints `No persistence providers found for providerId: mem` with the space at its end. A number
  and a truth value are read without the spaces around them, except in four keys that are read as they are
  written: with a space after it, a number in `persistence.fragment.capacity` stops the start at once, and so does
  one in `txlog.config.postgres.driver.port` when search is on, and `true` in `neo4j.cypher.show` or
  `sagalog.config.postgres.driver.tcp-keep-alive` is read as `false`.
- LDS does not tell about a key it does not know in a file. A key that is spelled wrong in a file changes nothing and
  gives no message. A variable that is spelled wrong stops the start; see [A variable or a system property sets only a
  key that a file has](#a-variable-or-a-system-property-sets-only-a-key-that-a-file-has).

With this file:

```properties
http.port=8080
namespace.default=data
```

and LDS started with no variable:

```sh
java -cp "target/*:target/lib/*" io.descoped.lds.server.Server
```

LDS listens on port 8080 and its [namespace](../glossary.md#namespace) is `data`:

```sh
curl -s 'http://localhost:8080/data?schema'
```

```json
["/data/Company?schema", "/data/Person?schema"]
```

### Environment variables

The name of the variable is `LDS_`, then the key in upper case with `_` for every character that is not a letter
or a digit. The key may also keep its own case: `LDS_http_port` sets `http.port` too.

| Key | Variable |
|---|---|
| `http.port` | `LDS_HTTP_PORT` |
| `neo4j.driver.url` | `LDS_NEO4J_DRIVER_URL` |
| `sagalog.config.connection-pool.max-size` | `LDS_SAGALOG_CONFIG_CONNECTION_POOL_MAX_SIZE` |

```sh
LDS_HTTP_PORT=8080 java -cp "target/*:target/lib/*" io.descoped.lds.server.Server
```

```
... Listening on 0.0.0.0:8080
... Server started in 364ms..
```

A variable wins over the files. With the file of the section before and the variable
`LDS_NAMESPACE_DEFAULT=test`, the namespace is `test`:

```sh
LDS_NAMESPACE_DEFAULT=test java -cp "target/*:target/lib/*" io.descoped.lds.server.Server
curl -s 'http://localhost:8080/test?schema'
```

```json
["/test/Company?schema", "/test/Person?schema"]
```

A variable that is set and empty sets the key to an empty value. `LDS_GRAPHQL_SCHEMA=` is used that way in
[The model and the namespace](#the-model-and-the-namespace).

### System properties

A system property has the name of the key, with no prefix. It wins over a variable and over the files.

```sh
java -Dhttp.port=8080 -cp "target/*:target/lib/*" io.descoped.lds.server.Server
```

```
... Listening on 0.0.0.0:8080
```

Where the command that starts the JVM cannot be changed, as in the image, a system property is given in the
variable `JAVA_TOOL_OPTIONS`: `JAVA_TOOL_OPTIONS=-Dhttp.port=8080`. The JVM then prints
`Picked up JAVA_TOOL_OPTIONS: -Dhttp.port=8080` as its first line.

### In the image

In the image LDS runs in the directory `/lds` as the user `lds` (uid 1000), and listens on port 9090. A variable
is given with `-e`. A `conf/application.properties` is mounted as `/lds/conf/application.properties`, and that
user must be able to read it. With a folder `conf` that holds an `application.properties` with the line
`namespace.default=data`:

```sh
docker run -d --rm --name lds -p 127.0.0.1:8080:9090 -v "$PWD/conf:/lds/conf:ro" descoped/lds
curl -s 'http://localhost:8080/data?schema'
```

```json
["/data/Company?schema", "/data/Person?schema"]
```

Keep `http.port` at 9090 in the image, or publish the port it is given instead. [Operations](operations.md#the-image)
tells more about the image.

### A variable or a system property sets only a key that a file has

LDS takes a variable or a system property only for a key that is in one of the files: the built-in defaults,
`conf/application.properties` or `conf_dev/application.properties`. A variable that starts with `LDS_` and is
for no such key stops the start, so that a name that is spelled wrong is not a setting that is silently not made.
`LDS_NAMESPACE_DEFALT=x` gives:

```
io.descoped.config.ConfigurationException: environment variable(s) LDS_NAMESPACE_DEFALT match no configuration
key: a variable LDS_<KEY> overrides a key that a source defines, written as the key, with every non-alphanumeric
character as _, or that in upper case (LDS_SERVER_PORT for server.port)
```

LDS then ends at once with exit code 1. A system property for a key that no file has is passed over without a
message.

The built-in defaults have the 67 keys of [The keys](#the-keys), so each of them can be set by a variable. The
[saga log](../glossary.md#saga-log) and the [transaction log](../glossary.md#transaction-log) read some more keys,
listed in [Keys that no file has](#keys-that-no-file-has). Such a key is first written in
`conf/application.properties`. After that a variable can set it too.

An example, with the transaction log in PostgreSQL. It opens 10 connections unless
`txlog.config.postgres.driver.max-pool-size` says another number, and no built-in file has that key.

- With only the variable `LDS_TXLOG_CONFIG_POSTGRES_DRIVER_MAX_POOL_SIZE=3`, LDS does not start: no file has
  the key.
- With the line `txlog.config.postgres.driver.max-pool-size=3` in `conf/application.properties`, LDS opened 3.
- With that line and the variable `LDS_TXLOG_CONFIG_POSTGRES_DRIVER_MAX_POOL_SIZE=5`, LDS opened 5.

### One key from another

In a value, `${key}` stands for the value of another key. The other key can be one of your own. This
`conf/application.properties` keeps the documents, the saga log and the transaction log in one PostgreSQL, and
names its address and its password once:

```properties
http.host=127.0.0.1
http.port=8080

db.host=localhost
db.port=5432
db.password=

persistence.provider=postgres
postgres.driver.host=${db.host}
postgres.driver.port=${db.port}
postgres.driver.password=${db.password}

sagalog.provider=no.cantara.sagalog.postgres.PostgresSagaLogInitializer
sagalog.config.cluster.owner=development
sagalog.config.cluster.name=lds
sagalog.config.postgres.driver.host=${db.host}
sagalog.config.postgres.driver.port=${db.port}
sagalog.config.postgres.driver.password=${db.password}

txlog.rawdata.provider=postgres
txlog.config.postgres.driver.host=${db.host}
txlog.config.postgres.driver.port=${db.port}
txlog.config.postgres.driver.password=${db.password}
```

`db.host`, `db.port` and `db.password` are now keys of a file, so variables can set them. Here the password is
given from outside:

```sh
LDS_DB_PASSWORD=lds java -cp "target/*:target/lib/*" io.descoped.lds.server.Server
```

```
... Using persistence provider: postgres
... Using saga-log-pool provider-class: no.cantara.sagalog.postgres.PostgresSagaLogInitializer
... Using transaction-log provider: postgres
... Listening on 127.0.0.1:8080
... Server started in 1575ms..
```

Four more rules:

- `${key:default}` gives a value to use when no source has the key. The default does not make the key a key
  of a file: with `http.prefix=${my.prefix:/}` in the file and nothing else, the variable `LDS_MY_PREFIX=/lds`
  sets no key and stops the start.
- A reference to a key that no source has, without a default, stops LDS at start. So do two keys that refer to
  each other. See [A value that is wrong](#a-value-that-is-wrong).
- `$${` is a literal `${`.
- A reference is read in the value of a variable and of a system property too. A password with `${` in it is
  written with `$${` there as well. Otherwise LDS takes it for a reference: it does not start, or it puts the value
  of another key in the password.

### The form of a value

- A truth value is `true` or `false`, in upper or lower case. Any other value stops the start. One key is
  read in another way, `neo4j.cypher.show`; see its row in [The keys](#the-keys).
- A number is a whole number. Any other value stops the start.
- A list is separated by commas. The spaces around an entry are taken away: `GET, PUT` for
  `http.cors.allow.methods` allows `GET` and `PUT`, and `schemas, more` for `specification.schema` names the
  folders `schemas` and `more`.
- A value can be empty: `graphql.schema=` in a file, or `LDS_GRAPHQL_SCHEMA=` as a variable.

## Choosing where LDS keeps its data

LDS keeps four things, and a provider is chosen for each. [The concepts](concepts.md) tells what a
[saga](../glossary.md#saga) and the transaction log are.

| What | Key that chooses | Values | Default |
|---|---|---|---|
| The documents | `persistence.provider` | `mem`, `postgres`, `neo4j` | `mem`: in memory |
| The saga log, where LDS notes each step of a write so that a write that was cut off can be completed | `sagalog.provider` | `no.cantara.sagalog.memory.MemorySagaLogInitializer`, `no.cantara.sagalog.postgres.PostgresSagaLogInitializer` | in memory |
| The transaction log, a list of every write | `txlog.rawdata.provider` | `discard`, `memory`, `postgres` | `discard`: none is kept |
| The search index | `graphql.search.enabled` and `search.index.provider` | `solr` | search is off |

Each choice is independent of the others. The log of a start says what LDS runs with, in the lines that begin
with `Using`.

The sections below show the keys that go together for each choice, as a `conf/application.properties`. Every
key can be given as a variable instead.

No password has a default. The passwords in the examples (`lds`, `lds-development`) are those of the compose
file of the repository, which is for development.

### Everything in memory

This is LDS as it comes. Nothing needs to be set. The keys and their defaults are:

```properties
persistence.provider=mem
sagalog.provider=no.cantara.sagalog.memory.MemorySagaLogInitializer
txlog.rawdata.provider=discard
graphql.search.enabled=false
```

```
... Using persistence provider: mem
... Using saga-log-pool provider-class: no.cantara.sagalog.memory.MemorySagaLogInitializer
... GraphQL Search is disabled. Skipping search index initialisation
... Using transaction-log provider: discard
```

Nothing is left when LDS stops. The provider `mem` is for trying LDS and for tests.

### Documents in PostgreSQL

```properties
persistence.provider=postgres
postgres.driver.host=localhost
postgres.driver.port=5432
postgres.driver.user=lds
postgres.driver.password=lds
postgres.driver.database=lds
```

```
... Using persistence provider: postgres
... Persistence provider initialization attempt # 1
... Persistence service-provider configured
... Server started in 490ms..
```

The database and the user must be there before LDS starts. LDS makes its table in the database at start when
the table is missing, so the user needs the right to make a table. LDS is tested with PostgreSQL 18 and no
other version.

### Documents in Neo4j

The compose file of the repository runs LDS with the documents in Neo4j. These are the variables it gives LDS
for that:

```yaml
      LDS_PERSISTENCE_PROVIDER: neo4j
      LDS_NEO4J_DRIVER_URL: bolt://neo4j:7687
      LDS_NEO4J_DRIVER_USERNAME: neo4j
      LDS_NEO4J_DRIVER_PASSWORD: lds-development
```

The keys are `persistence.provider`, `neo4j.driver.url`, `neo4j.driver.username` and `neo4j.driver.password`.
At start LDS makes a uniqueness constraint and two indexes in Neo4j for each
[entity type](../glossary.md#entity-type) of the [model](../glossary.md#model) when they are missing, so the user
needs the right to make them. The log names each index that LDS finds and does not use. LDS is tested with
Neo4j 2026.10, community edition, and with addresses that start with `bolt://`.

### The saga log in PostgreSQL

```properties
sagalog.provider=no.cantara.sagalog.postgres.PostgresSagaLogInitializer
sagalog.config.cluster.owner=development
sagalog.config.cluster.name=lds
sagalog.config.cluster.instance-id=01
sagalog.config.postgres.driver.host=localhost
sagalog.config.postgres.driver.port=5432
sagalog.config.postgres.driver.user=lds
sagalog.config.postgres.driver.password=lds
sagalog.config.postgres.driver.database=sagalog
sagalog.config.connection-pool.max-size=50
```

```
... Using saga-log-pool provider-class: no.cantara.sagalog.postgres.PostgresSagaLogInitializer
... SagaLogPool provider initialization attempt # 1
... SagaLogPool initialized!
... Server started in 1481ms..
```

- The database (`sagalog` here) must be there before LDS starts. LDS makes a schema with the name of
  `sagalog.config.cluster.owner` in it, `lds` when the key is not set, and its tables in that schema.
- Every LDS that shares the saga log has the same `sagalog.config.cluster.owner` and
  `sagalog.config.cluster.name`, and its own `sagalog.config.cluster.instance-id`.
  [Operations](operations.md#several-lds-on-one-saga-log) tells why.
- `sagalog.config.cluster.owner` is at most 63 bytes, and `sagalog.config.cluster.name` and
  `sagalog.config.cluster.instance-id` are at most 44 bytes together: the tables of the saga log are named with
  both, the longest as `SAGALOG_<name>_<instance-id>_dead-saga`, and a name in PostgreSQL is at most 63 bytes. A
  longer value stops the start.
- `sagalog.config.connection-pool.max-size` must be at least `saga.number-of-logs` and 11 more;
  [Operations](operations.md#connections-and-the-pool) tells why. LDS checks it at start, before it connects. With
  `LDS_SAGALOG_CONFIG_CONNECTION_POOL_MAX_SIZE=30` and 30 saga logs, LDS ended at once with exit code 1 and
  `java.lang.IllegalStateException: The saga log has 30 connections in its pool
  (sagalog.config.connection-pool.max-size) for 30 saga logs (saga.number-of-logs): each open saga log holds a
  connection, recovery opens up to 10 logs of other instances at once, and the pool needs one for its own
  queries. Give the pool at least 41 connections, or use fewer saga logs.`
- At start the saga log takes every connection of its pool from PostgreSQL. When PostgreSQL refuses some of
  them, because it has no more room, the try fails, and LDS ends when the wait of the saga log is over. In a run a
  second LDS on a PostgreSQL that takes 100 connections, with the first LDS holding 60 of them, ended after 31
  seconds with exit code 1 and `no.cantara.sagalog.postgres.PostgresSagaLogException: initialize failed on the
  connection pool: the database gave the pool 30 of its 50 connections (connection-pool.max-size) and refused
  more. ... Lower connection-pool.max-size, or make room on the server: raise max_connections or the CONNECTION
  LIMIT, or close other clients' connections. Last refusal: FATAL: sorry, too many clients already. Server:
  max_connections 100, superuser_reserved_connections 3, reserved_connections 0, 100 client connections in use.
  (SQLState 53300)`.

### The transaction log

In PostgreSQL:

```properties
txlog.rawdata.provider=postgres
txlog.config.postgres.driver.host=localhost
txlog.config.postgres.driver.port=5432
txlog.config.postgres.driver.user=lds
txlog.config.postgres.driver.password=lds
txlog.config.postgres.driver.database=txlog
```

```
... Using transaction-log provider: postgres
... Transaction-log provider initialization attempt # 1
... Transaction-log initialized
... Server started in 450ms..
```

The database (`txlog` here) must be there before LDS starts. LDS makes its tables in it when they are missing.

The value `memory` keeps the transaction log in memory until LDS stops, and needs no other key. With a
transaction log, `GET /source/{source}` tells the [`sourceId`](../glossary.md#source-and-source-id) of the last
write of a source; with `discard` it is answered `409`.
[The REST API](rest-api.md#sources-and-the-transaction-log) tells what it answers with each setting, and
[The transaction log](#the-transaction-log-1) has the keys that give each source a transaction log of its own.

### Search with Solr

The compose file of the repository runs LDS with search. These are the variables it gives LDS for that:

```yaml
      LDS_GRAPHQL_SEARCH_ENABLED: "true"
      LDS_SEARCH_INDEX_PROVIDER: solr
      LDS_SEARCH_INDEX_URL: http://solr:8983/solr/lds-index
```

`search.index.provider` is `solr` by default, so `graphql.search.enabled=true` and the address are enough. The
address is that of one Solr core and ends with the name of the core. The core must be there; LDS does not make
it, and puts the fields it needs into the schema of the core itself, before the first write or search that
reaches Solr. LDS is tested with Solr 10.1.

LDS starts without Solr. Started with `LDS_GRAPHQL_SEARCH_ENABLED=true` and no Solr, LDS starts, GraphQL has the
query `Search`, and `/health/ready` says that search is away
([Operations](operations.md#the-health-addresses)):

```
... Search index provider configured: solr
... Initializing index queue ...
... WARN  ... The index queue is in memory, as the transaction log (discard) is: updates the search index has not
    taken when LDS stops are lost, and are found again only by a rebuild of the index
... Creating root "Query" search field and search types
```

A write does not wait for Solr: it adds an update to the index queue, which is kept where the transaction log is;
[Operations](operations.md#the-search-index) tells where, and what is lost when the queue is in memory.

Search finds a document by every text in it. A text in an object with the fields `languageCode` and `languageText`
is searched in the language of the code. [The GraphQL API](graphql-api.md) has the query `Search`, and
[Operations](operations.md#the-search-index) says how long a write takes to be found and what happens when Solr is
away.

## The keys

These are the 67 keys of the built-in defaults, by what they are for. "Default" is the value LDS has when
nothing is set. An empty default is written "empty".

### HTTP

| Key | Default | Meaning | Example |
|---|---|---|---|
| `http.host` | `0.0.0.0` | The address LDS listens on. `0.0.0.0` is every address of the machine. | `127.0.0.1` |
| `http.port` | `9090` | The port LDS listens on. | `8080` |
| `http.prefix` | `/` | A path in front of every address of LDS, also `/ping`, `/health/alive`, `/health/ready`, `/graphql` and `/graphiql`. An address outside the prefix is answered `404`. | `/lds` |
| `http.request.dump` | `false` | `true` writes every request and its answer to the log: the address, the method, the query parameters, the status and every header as it was sent, an `Authorization` header too. For finding faults, not for daily use. | `true` |
| `http.cors.allow.origin` | `.*` | Which web pages may call LDS from a browser (CORS): regular expressions, separated by commas. A request whose `Origin` header matches one of them as a whole gets the CORS headers in its answer. `.*` is every origin. An empty value allows no origin. In a properties file each backslash is written twice. | `https://app\.example,https://.*\.example\.org` |
| `http.cors.allow.header` | `Content-Type,Authorization` | The request headers a browser may ask for before a call, separated by commas. A name matches without regard to case. LDS also gives the list in `Access-Control-Allow-Headers`, and in `Access-Control-Expose-Headers` with `LDS-Searchable` added. | `Content-Type,X-Request-Id` |
| `http.cors.allow.methods` | `POST,GET,PUT,DELETE,HEAD` | The methods a browser may ask for before a call, separated by commas. A method matches only as written: `get` does not allow `GET`. | `GET,PUT` |
| `http.cors.allow.credentials` | `false` | `true` adds `Access-Control-Allow-Credentials: true` to the answers. | `true` |
| `http.cors.allow.max-age` | `900` | The seconds a browser may keep the answer to its question before a call (`Access-Control-Max-Age`). | `60` |

[The REST API](rest-api.md#a-prefix-and-another-namespace) shows LDS under a prefix.

Not finished: the addresses in the answer to `?schema` do not follow a prefix other than `/`.

[The REST API](rest-api.md#cors) shows what LDS answers a browser with the five CORS keys, and that a request from
an origin that is not allowed is still answered and carried out, without the CORS headers.

### The model and the namespace

| Key | Default | Meaning | Example |
|---|---|---|---|
| `graphql.schema` | `schemas/schema.graphql` | The file with the GraphQL schema that is the model. The path is relative to the working directory, or absolute. When the value is empty, the model is read from `specification.schema`. | `models/library.graphql` |
| `specification.schema` | `schemas` | Read only when `graphql.schema` is empty. Files and folders, separated by commas. A file is the JSON Schema of one entity type, and the name of the file without `.json` is the name of the entity type. In a folder, every file whose name ends with `.json` is read. | `models/jsonschema` |
| `namespace.default` | `ns` | The namespace of this LDS: the first part of the address of every document, and the namespace GraphQL reads from. An LDS answers for one namespace. An address with another first part is answered `400` with `Unsupported namespace: "data"`. At most 64 bytes in UTF-8; LDS does not start with a longer one. | `data` |

The default model is the example of the repository, with the entity types `Person` and `Company`.
[The model](model.md) tells how to write one.

A model of JSON Schema files is given with `LDS_GRAPHQL_SCHEMA=` and `LDS_SPECIFICATION_SCHEMA` naming the folder;
[The model](model.md#json-schema-files) shows it, and what LDS does when the folder has no `.json` file.

### GraphQL

| Key | Default | Meaning | Example |
|---|---|---|---|
| `graphql.enabled` | `true` | `false` takes away the GraphQL API (`/graphql`) and the page `/graphiql`; a request to them is answered `400`. The REST API is as before. `true` gives a GraphQL API only when `graphql.schema` names a model. | `false` |

The key that adds search to GraphQL, `graphql.search.enabled`, is under [Search](#search).

### Persistence: the documents

| Key | Default | Meaning | Example |
|---|---|---|---|
| `persistence.provider` | `mem` | The [persistence provider](../glossary.md#persistence-provider), which keeps the documents: `mem` (in memory), `postgres` or `neo4j`. | `postgres` |
| `persistence.initialization.max-wait-seconds` | `60` | How long LDS keeps trying to start the persistence provider. After a try that fails, LDS waits about a second, from half a second to one and a half at random, and tries again, until this many seconds have passed since the first try. `0` is one try. See [An engine that is away](#an-engine-that-is-away). | `120` |
| `persistence.fragment.capacity` | `8192` | Provider `mem` only: the size in bytes of the pieces a long text is stored in, a whole number above 0; another value stops the start. The text is read back whole. Leave it as it is. | `8192` |

Provider `postgres`:

| Key | Default | Meaning | Example |
|---|---|---|---|
| `postgres.driver.host` | `localhost` | The host of PostgreSQL. An IPv6 address is written `::1` or `[::1]`. | `[::1]` |
| `postgres.driver.port` | `5432` | The port of PostgreSQL. | `5433` |
| `postgres.driver.user` | `lds` | The user LDS connects as. | `lds` |
| `postgres.driver.password` | empty | The password of the user. It has no default and must be given. | `lds` |
| `postgres.driver.database` | `lds` | The database. It must be there; LDS makes its table in it. | `lds` |

Provider `neo4j`:

| Key | Default | Meaning | Example |
|---|---|---|---|
| `neo4j.driver.url` | `bolt://localhost:7687` | The address of Neo4j. | `bolt://neo4j:7687` |
| `neo4j.driver.username` | `neo4j` | The user LDS connects as. | `neo4j` |
| `neo4j.driver.password` | empty | The password of the user. It has no default and must be given. | `lds-development` |
| `neo4j.cypher.show` | `false` | `true` writes every statement LDS sends to Neo4j for a read, a write or a delete to the log, with the values of the documents in it. Any value but `true` is read as `false`. | `true` |

### Sagas: the writes

Every write is carried out by a saga. These keys set how many writes LDS carries out at one time and whether it
completes writes that were cut off. The defaults suit a first set-up.

| Key | Default | Meaning | Example |
|---|---|---|---|
| `saga.number-of-logs` | `30` | The number of saga logs of this LDS. A write holds one saga log from its start to its end, so this is also the most writes LDS carries out at one time. A write that gets no saga log within 10 seconds is answered `500`. | `10` |
| `saga.threadpool.core` | `50` | The threads LDS keeps for the sagas. Keep it larger than `saga.threadpool.queue.capacity`; when it is not, LDS starts and writes a warning to the log. | `20` |
| `saga.threadpool.max` | `100` | The most threads for the sagas. Not smaller than `saga.threadpool.core`. | `40` |
| `saga.threadpool.keepalive.seconds` | `60` | How long a thread beyond `saga.threadpool.core` stays when it has no work. | `30` |
| `saga.threadpool.queue.capacity` | `10` | The places in the queue in front of the threads. At least 1. | `5` |
| `saga.recovery.enabled` | `true` | Whether LDS completes by itself the writes that were cut off: its own when it starts, and those of every LDS that shares the saga log, at intervals. With `false` a write that was cut off is still completed when a later write takes the saga log that holds it. [Operations](operations.md) tells more. | `false` |
| `saga.recovery.interval.seconds.min` | `30` | The shortest wait between two rounds of such completing. Each wait is a random number of seconds between this key and the next. From 1 to 86400. This key and the next are read only when `saga.recovery.enabled` is `true`. | `10` |
| `saga.recovery.interval.seconds.max` | `60` | The longest wait. From 1 to 86400, and not smaller than the key before. | `20` |
| `saga.commands.enabled` | `false` | For the tests of LDS itself: `true` lets a request make its own write fail. Leave it `false`. | `false` |

LDS also carries out no more writes at one time than half of the sum of `saga.threadpool.max` and
`saga.threadpool.queue.capacity`: 55 with the defaults. The smaller of that number and `saga.number-of-logs`
counts.

The warning, with `LDS_SAGA_THREADPOOL_QUEUE_CAPACITY=60`. It is one line of the log, broken in two here:

```
... WARN  ... Configuration: saga.threadpool.core (50) must be greater than
    saga.threadpool.queue.capacity (60) in order to avoid potential deadlocks.
```

### The saga log

| Key | Default | Meaning | Example |
|---|---|---|---|
| `sagalog.provider` | `no.cantara.sagalog.memory.MemorySagaLogInitializer` | Where the saga log is kept. The default keeps it in memory: a write that is cut off when LDS stops is lost. The other value keeps it in PostgreSQL. | `no.cantara.sagalog.postgres.PostgresSagaLogInitializer` |
| `sagalog.provider.initialization.max-wait-seconds` | `30` | How long LDS keeps trying to start the saga log. | `60` |
| `sagalog.provider.initialization.retry-interval-seconds` | `2` | The wait between two tries: at random, from half of this to one and a half times it. | `5` |
| `sagalog.config.cluster.owner` | `lds` | In PostgreSQL: the name of the schema the saga log makes its tables in. Letters, digits, `_` and `-`. | `development` |
| `sagalog.config.cluster.name` | `lds-test` | The name of the cluster. Every LDS with the same owner and name shares the saga log and completes the writes of the others that were cut off. In PostgreSQL: letters, digits and `-`. | `lds` |
| `sagalog.config.cluster.instance-id` | `01` | The name of this LDS in the cluster. Each LDS of a cluster needs its own. In PostgreSQL: letters, digits and `-`. | `02` |
| `sagalog.config.postgres.driver.host` | `localhost` | The saga log in PostgreSQL: the host. | `postgres` |
| `sagalog.config.postgres.driver.port` | `5432` | The port. | `5433` |
| `sagalog.config.postgres.driver.user` | `lds` | The user. | `lds` |
| `sagalog.config.postgres.driver.password` | empty | The password. It has no default and must be given. | `lds` |
| `sagalog.config.postgres.driver.database` | `sagalog` | The database. It must be there. | `sagalog` |
| `sagalog.config.connection-pool.max-size` | `50` | The connections of the saga log to PostgreSQL, all taken at start and kept. At least `saga.number-of-logs` and 11 more; LDS does not start with fewer, also with the saga log in memory, which has no pool. | `50` |

### The transaction log

| Key | Default | Meaning | Example |
|---|---|---|---|
| `txlog.rawdata.provider` | `discard` | Where the transaction log is kept. `discard`: none is kept. `memory`: in memory, until LDS stops. `postgres`: in PostgreSQL. | `postgres` |
| `txlog.rawdata.provider.initialization.max-wait-seconds` | `30` | How long LDS keeps trying to start the transaction log. | `60` |
| `txlog.rawdata.provider.initialization.retry-interval-seconds` | `2` | The wait between two tries: at random, from half of this to one and a half times it. | `5` |
| `txlog.split.sources` | `false` | A write can name where it comes from, with the query parameter `source`. `false`: one transaction log for every write, that of the default source. `true`: one for each source. | `true` |
| `txlog.default-source` | `default` | The source of a write that names none. An empty value, or one of spaces only, is read as `default`. | `main` |
| `txlog.rawdata.topic-prefix` | `txlog-` | A transaction log is stored under a name, its topic: this prefix and then the source. With the defaults the topic is `txlog-default`. Spaces around the prefix are taken away. | `lds-` |
| `txlog.config.postgres.driver.host` | `localhost` | The transaction log in PostgreSQL: the host. | `postgres` |
| `txlog.config.postgres.driver.port` | `5432` | The port. | `5433` |
| `txlog.config.postgres.driver.user` | `lds` | The user. | `lds` |
| `txlog.config.postgres.driver.password` | empty | The password. It has no default and must be given. | `lds` |
| `txlog.config.postgres.driver.database` | `txlog` | The database. It must be there. | `txlog` |
| `txlog.config.postgres.driver.tcp-keep-alive` | `false` | `true` turns TCP keep-alive on for the connections, so that a PostgreSQL that is gone is noticed. An empty value is `false`. | `true` |
| `txlog.config.postgres.driver.ssl-mode` | empty | The TLS mode of the connections: `disable`, `allow`, `prefer`, `require`, `verify-ca` or `verify-full`, in upper or lower case. Empty is `prefer`. | `verify-full` |
| `txlog.config.postgres.driver.ssl-root-cert` | empty | The file with the certificates that sign the certificate of PostgreSQL. Only with `verify-ca` or `verify-full`; with another mode LDS does not start. | `/lds/conf/root.crt` |
| `txlog.config.rawdata.postgres.publish.lock-timeout-ms` | empty | How long a write to the transaction log waits for its topic, in milliseconds, before it fails and writes nothing. Empty: as long as it takes. A number above 0. | `5000` |
| `txlog.config.postgres.migrate-3.1` | `false` | `true` moves a transaction log in PostgreSQL that an earlier LDS wrote to the tables LDS reads it from. Without it LDS does not start on such a log; see [Operations](operations.md#a-transaction-log-written-by-an-earlier-lds). | `true` |

With `txlog.split.sources=true`, `txlog.default-source=main` and `txlog.rawdata.topic-prefix=lds-`, a write
with `source=billing` is stored under the topic `lds-billing` and a write that names no source under
`lds-main`.

Not finished: with `txlog.split.sources=true` the source becomes a part of a topic. A topic has at most 100
characters, of letters, digits, `_`, `.` and `-`, and starts with a letter or a digit. LDS does not check the
source of a request against that. A write with another source, such as one with a space in it, is answered
`500` and is not done.

Not finished: LDS does not check `txlog.default-source` and `txlog.rawdata.topic-prefix` at start either. With
a value that makes no topic, such as a default source with a space in it or a prefix that starts with `-`, LDS
starts and then answers every write `500`. That holds with `txlog.split.sources=false` and with `discard` too.

### Search

| Key | Default | Meaning | Example |
|---|---|---|---|
| `graphql.search.enabled` | `false` | `true` turns search on: every write and every delete of a document is also sent to the search index, through the index queue, and GraphQL gets the query `Search`. | `true` |
| `search.index.provider` | `solr` | The [search index provider](../glossary.md#search-index-provider). `solr` is the only one. Read only when search is on. | `solr` |
| `search.index.url` | `http://localhost:8983/solr/lds-index` | The address of the Solr core, with the name of the core at its end. LDS does not check it at start. | `http://solr:8983/solr/lds-index` |
| `search.index.commit-within` | `1000` | Within how many milliseconds Solr makes a version it is sent searchable. At least 1. | `500` |
| `search.index.rebuild` | `false` | `true` rebuilds the search index from the stored documents at start. Meant for one start of one LDS; [Operations](operations.md#rebuild-the-search-index) tells what it does. Read only when search is on. | `true` |

Not finished: search needs a model that is a GraphQL schema, because `Search` is a GraphQL query. With a model
of JSON Schema files, search can be turned on and nothing can search.

### Keys that no file has

The saga log and the transaction log in PostgreSQL read these keys too. No built-in file has them, so each is first
written in `conf/application.properties` (see [A variable or a system property sets only a key that a file
has](#a-variable-or-a-system-property-sets-only-a-key-that-a-file-has)).

| Key | Default | Meaning |
|---|---|---|
| `sagalog.config.connection-pool.connection-timeout` | `30000` | The milliseconds the saga log waits for a free connection. |
| `sagalog.config.postgres.driver.sslmode` | `prefer` | The `sslmode` of the connection to PostgreSQL. With `require` and a PostgreSQL without TLS, LDS does not start: `Failed to initialize pool: The server does not support SSL.` |
| `sagalog.config.postgres.driver.sslrootcert` | none | The file with the root certificate for that. |
| `sagalog.config.postgres.driver.socket-timeout` | `0` | The milliseconds a read from PostgreSQL may take, counted up to whole seconds. `0` is no limit. |
| `sagalog.config.postgres.driver.tcp-keep-alive` | `false` | Whether the connection uses TCP keep-alive: `true` turns it on, and any other value is read as `false`. |
| `sagalog.config.postgres.statement-timeout` | `0` | The `statement_timeout` of PostgreSQL for the connections of the saga log, in milliseconds. `0` sets none. |
| `sagalog.config.postgres.lock-timeout` | `0` | The `lock_timeout` of PostgreSQL for the connections of the saga log, in milliseconds. `0` sets none. |
| `sagalog.config.postgres.driver.property.` and a name | none | A property of the PostgreSQL driver with that name, such as `sagalog.config.postgres.driver.property.ApplicationName=lds-saga`. A name the driver does not know stops the start: `Unknown PostgreSQL driver property in postgres.driver.property.nosuch: Unsupported property name: nosuch`. |
| `txlog.config.postgres.driver.max-pool-size` | `10` | The most connections of the transaction log to PostgreSQL. |
| `txlog.config.rawdata.postgres.consumer.prefetch-size` | `100` | How many entries a reader of the transaction log fetches at a time. At least 1. |
| `txlog.config.rawdata.postgres.consumer.prefetch-poll-interval-when-empty` | `250` | The milliseconds such a reader waits before it asks again when there was nothing. At least 1. |
| `txlog.config.postgres.schema` | `public` | The schema of PostgreSQL that holds the tables of the transaction log: 1 to 63 of `a` to `z`, `0` to `9` and `_`, not starting with a digit. It must be there. |

A value of one of these keys that can never work, such as a number that is not one or a driver property that the
driver does not know, stops the start at once. A value that PostgreSQL refuses, such as `sslmode` `require` with a
PostgreSQL without TLS, is tried again like an engine that is away, and stops the start when the wait is over (see
[A value that is wrong](#a-value-that-is-wrong)).

### What has no key

- The level of the log. It is `INFO`. [Operations](operations.md) tells how LDS is given another
  configuration of the log.
- Encryption (TLS) and users for the HTTP API; see [Operations](operations.md#what-lds-does-not-have).
- The documents in PostgreSQL: the number of connections (10) and any option of the connection, such as TLS.
- The documents in Neo4j: the name of the database, the number of connections and the timeouts.
- A user and a password for Solr.

[Operations](operations.md#connections-to-postgresql) counts the connections one LDS opens to PostgreSQL.

## When LDS does not start

LDS has started when the log says `Server started`. When the start fails, the JVM prints the cause on standard error as
`Exception in thread "main"` with a stack trace. It is not a line of the log. When the fault comes while LDS makes its
parts, the log says `LDS could not be made; what was made is stopped` at the level `ERROR` first. That line does not
come for a fault found before (a variable for no key, a reference that leads nowhere, a file that is not UTF-8, or
an `http.port` that is not a number), nor when the HTTP server cannot start (a host that is not known, a port that
is taken). Either way the connections LDS had opened are closed. The process then ends with exit code 1.

### A value that is wrong

| What is wrong | What LDS prints |
|---|---|
| A truth value that is not `true` or `false` (`LDS_TXLOG_SPLIT_SOURCES=yes`) | `io.descoped.config.ConfigurationException: Configuration key 'txlog.split.sources' from env LDS_TXLOG_SPLIT_SOURCES is not a valid boolean: 'yes' (expected true or false)` |
| A number that is not a number (`LDS_HTTP_PORT=abc`) | `io.descoped.config.ConfigurationException: Configuration key 'http.port' from env LDS_HTTP_PORT is not a valid int: 'abc' (For input string: "abc")` |
| `${nowhere}` in the value of `http.prefix` in a file, and no key `nowhere` | `io.descoped.config.ConfigurationException: Invalid configuration references: 'http.prefix' from file .../conf/application.properties references missing key 'nowhere'` |
| Two keys that refer to each other | `io.descoped.config.ConfigurationException: Invalid configuration references: reference cycle a.b -> c.d -> a.b (...)` |
| A properties file that is not UTF-8 | `io.descoped.config.ConfigurationException: Cannot read file .../conf/application.properties: not valid UTF-8` |
| The file of `graphql.schema` is not there (`LDS_GRAPHQL_SCHEMA=models/missing.graphql`) | `java.lang.RuntimeException: java.nio.file.NoSuchFileException: models/missing.graphql` |
| A variable `LDS_...` for a key that no file has (`LDS_NAMESPACE_DEFALT=x`) | `io.descoped.config.ConfigurationException: environment variable(s) LDS_NAMESPACE_DEFALT match no configuration key: a variable LDS_<KEY> overrides a key that a source defines, written as the key, with every non-alphanumeric character as _, or that in upper case (LDS_SERVER_PORT for server.port)` |
| `persistence.provider` is empty (`LDS_PERSISTENCE_PROVIDER=`) | `java.lang.IllegalStateException: persistence.provider is not set: name the persistence provider, such as mem, postgres or neo4j` |
| A `namespace.default` of more than 64 bytes | `java.lang.IllegalStateException: The namespace is at most 64 bytes in UTF-8: nnnn...` |
| `saga.threadpool.core` larger than `saga.threadpool.max` | `java.lang.IllegalArgumentException: maximumPoolSize must be greater than or equal to corePoolSize` |
| `saga.threadpool.queue.capacity=0` | `java.lang.IllegalArgumentException`, with no message |
| `saga.recovery.interval.seconds.min` larger than `saga.recovery.interval.seconds.max` | `java.lang.IllegalArgumentException: illegal configuration: intervalMaxSec < intervalMinSec` |
| `saga.recovery.interval.seconds.min` above 86400 | `java.lang.IllegalArgumentException: illegal configuration: intervalMinSec > 86400` |
| `saga.recovery.interval.seconds.max` above 86400 | `java.lang.IllegalArgumentException: illegal configuration: intervalMaxSec > 86400` |
| One of these two below 1 | `java.lang.IllegalArgumentException: illegal configuration: intervalMinSec < 1`, or `intervalMaxSec < 1` |
| `http.cors.allow.origin` is not a regular expression (`[`) | `java.util.regex.PatternSyntaxException: Unclosed character class near index 0` |
| `sagalog.config.connection-pool.max-size` smaller than `saga.number-of-logs` and 11 more | `java.lang.IllegalStateException: The saga log has 30 connections in its pool (sagalog.config.connection-pool.max-size) for 30 saga logs (saga.number-of-logs): ... Give the pool at least 41 connections, or use fewer saga logs.` |
| `search.index.commit-within` below 1, with search on | `java.lang.IllegalArgumentException: search.index.commit-within must be at least 1 ms: 0` |
| `search.index.commit-within` that is not a number (`abc`), with search on | `java.lang.IllegalArgumentException: search.index.commit-within must be a number of milliseconds: abc` |
| A file of `specification.schema` is not there | `java.lang.IllegalArgumentException: Unable to find resource: models/jsonschema/Missing.json` |
| A file of `specification.schema` has no `$ref` at its root | `java.lang.IllegalArgumentException: The JSON Schema file models/jsonschema/Book.json has no "$ref" at its root. It names the definition of the entity type Book: "$ref": "#/$defs/Book"` |
| The GraphQL schema has no type with `@domain` | `java.lang.IllegalStateException: The model models/library.graphql has no entity type: a GraphQL schema needs a type with @domain`, at once |
| `specification.schema` names no `.json` file | `java.lang.IllegalStateException: The model schemas has no entity type`, at once |
| Both `graphql.schema` and `specification.schema` are empty | `java.lang.IllegalStateException: No model is given: set graphql.schema or specification.schema`, at once |
| An unknown `persistence.provider` (`nope`) | `java.lang.IllegalStateException: No persistence providers found for providerId: nope` |
| An unknown `sagalog.provider` (`nope`) | `java.lang.IllegalStateException: No saga log provider nope (sagalog.provider); there are: [no.cantara.sagalog.memory.MemorySagaLogInitializer, no.cantara.sagalog.postgres.PostgresSagaLogInitializer]` |
| `sagalog.provider` is empty | `java.lang.IllegalStateException: sagalog.provider is not set: name the class of the saga log provider, one of [...]` |
| An unknown `txlog.rawdata.provider` (`nope`) | `io.descoped.service.provider.api.ProviderException: No provider named 'nope'; available: [discard, memory, postgres]`. With search on: `java.lang.IllegalStateException: No index queue provider for the transaction log provider nope: the queue is kept where the transaction log is` |
| An unknown `search.index.provider` (`nope`), with search on | `java.lang.IllegalStateException: No search index provider found for providerId: nope` |
| The transaction log in PostgreSQL without a password | `java.lang.IllegalArgumentException: Missing configuration 'postgres.driver.password'` |
| A `txlog.config.postgres.driver.ssl-mode` that is not a mode (`nope`) | `java.lang.IllegalArgumentException: Configuration 'postgres.driver.ssl-mode' must be one of [allow, disable, prefer, require, verify-ca, verify-full]: nope` |
| A `txlog.config.postgres.driver.ssl-root-cert` without `verify-ca` or `verify-full` | `java.lang.IllegalArgumentException: Configuration 'postgres.driver.ssl-root-cert' needs 'postgres.driver.ssl-mode' verify-ca or verify-full; in mode prefer (the default) it would be ignored` |
| A `txlog.config.postgres.migrate-3.1` that is not `true` or `false` (`yes`) | `java.lang.IllegalArgumentException: Configuration 'postgres.migrate-3.1' must be true or false: yes` |
| The saga log in PostgreSQL with a `sagalog.config.cluster.name` that has other characters (`my_cluster`) | `java.lang.IllegalArgumentException: namespace (cluster.name) must match [A-Za-z0-9-]+: 'my_cluster'` |
| A `postgres.driver.port` that is not a number (`abc`), with the documents in PostgreSQL | `java.lang.IllegalArgumentException: postgres.driver.port is not a number: abc` |
| A `persistence.fragment.capacity` that is not a whole number above 0 (`0`) | `java.lang.IllegalArgumentException: persistence.fragment.capacity must be above 0, it is 0` |
| `http.host` is a name that is not known (`no.such.host.invalid`) | `java.lang.IllegalStateException: Linked Data Store could not start`, caused by `HTTP server could not start`, caused by `java.lang.RuntimeException: java.net.UnknownHostException: no.such.host.invalid: Name or service not known` |
| The port is taken by another program | `java.lang.IllegalStateException: Linked Data Store could not start`, caused by `HTTP server could not start`, caused by `java.lang.RuntimeException: java.net.BindException: Address already in use` |

Each of these ends LDS at once.

In such a message the value of a key that looks like a secret is written `'****'`: a key whose last part
has `password`, `passwd`, `secret`, `token`, `credential`, `privatekey` or `apikey` in it.
`http.cors.allow.credentials` is one of them:
`Configuration key 'http.cors.allow.credentials' from env LDS_HTTP_CORS_ALLOW_CREDENTIALS is not a valid
boolean: '****' (java.lang.IllegalArgumentException)`.

### An engine that is away

The engines are PostgreSQL, Neo4j and Solr. At start LDS tries an engine that does not answer again, until the wait of
its part is over: `persistence.initialization.max-wait-seconds` for the documents,
`sagalog.provider.initialization.max-wait-seconds` for the saga log and
`txlog.rawdata.provider.initialization.max-wait-seconds` for the transaction log. Then LDS ends with exit code 1 and the
cause of the last try. With search on and the transaction log in PostgreSQL, the index queue is kept in the
database of the transaction log, is made first, and waits for that database as long as the transaction log does.
LDS does not ask Solr at start and starts without it.
[Operations](operations.md#how-long-lds-waits-for-an-engine) shows such a start, with its log, and says what LDS does
when an engine goes away while LDS runs.

A wrong password and a database that is not there are tried again in the same way. These are the causes LDS
ends with. For the transaction log the message starts with
`io.descoped.rawdata.api.RawdataException: PostgreSQL: Failed to initialize pool:` and goes on as below.

- PostgreSQL does not answer: `com.zaxxer.hikari.pool.HikariPool$PoolInitializationException: Failed to
  initialize pool: Connection to 127.0.0.1:5432 refused. Check that the hostname and port are correct and that
  the postmaster is accepting TCP/IP connections.`
- no password: `Failed to initialize pool: The server requested SCRAM-based authentication, but the password is
  an empty string.`
- a wrong password: `Failed to initialize pool: FATAL: password authentication failed for user "lds"`
- no such database: `Failed to initialize pool: FATAL: database "nosuch" does not exist`
- a name of the PostgreSQL host that is not known, such as a service of a compose file that is not started:
  `Failed to initialize pool: The connection attempt failed.`
- Neo4j does not answer: `org.neo4j.driver.exceptions.ServiceUnavailableException: Unable to connect to
  127.0.0.1:7687, ensure the database is running and that there is a working network connection to it.`
- a wrong Neo4j password: `org.neo4j.driver.exceptions.AuthenticationException: The client is unauthorized due to
  authentication failure.`, and after several tries `org.neo4j.driver.exceptions.SecurityException: The client has
  provided incorrect authentication details too many times in a row.`
