# When LDS does not start

LDS has started when its log says `Server started in ...ms..` and `/ping` answers `200`. When the start fails, the
log says `LDS could not be made; what was made is stopped`, and the cause is the line after it that starts with
`Exception in thread "main"`, printed with a stack trace; the wait script prints it with its `Caused by` line. Find
the message below, tell the user the meaning in plain words, and fix it.

To read the cause by hand: `docker logs lds 2>&1 | grep -E 'Exception in thread|^Caused by'` (in a stack:
`docker compose logs lds`). The full table of messages:
https://lds.descoped.io/docs/user/configuration/#when-lds-does-not-start.

## Contents

- Docker refuses to start the container
- The container ends at once (exit code 1)
- The container ends after a wait: an engine
- The container runs, and nothing answers
- It answers, and something else is wrong

## Docker refuses to start the container

| Message | Meaning | Fix |
|---|---|---|
| `Bind for 127.0.0.1:9090 failed: port is already allocated` | Another container or program has the port on the machine. Docker leaves the new container behind as `Created`. | `docker rm lds`, then start on another port: `-p 127.0.0.1:9191:9090`. In a stack: `SERVER_PORT=9191 docker compose up -d --wait`. |
| `Conflict. The container name "/lds" is already in use` | A container of that name exists, running or stopped. | `docker ps -a --filter name=lds`; use it, or `docker rm -f lds` and start again. |
| `Cannot connect to the Docker daemon` | Docker is not running. | Start Docker Desktop, or the Docker service on Linux. |

## The container ends at once (exit code 1)

`docker ps -a` shows `Exited (1)`. These came within a second or two of the start: a value that can never work is
not tried again.

| Message (after `Exception in thread "main"`) | Meaning | Fix |
|---|---|---|
| `environment variable(s) LDS_NAMESPACE_DEFALT match no configuration key: a variable LDS_<KEY> overrides a key that a source defines, ...` | A variable that starts with `LDS_` sets no key of LDS: it is misspelled, or its key is in no file. | Correct the name; for a key that no file has, see [configuration.md](configuration.md#the-rules-that-bite). |
| `SchemaProblem{errors=[... tried to use an undeclared directive 'domain' ...]}`, `A schema MUST have a 'query' operation defined`, `The field type 'DateTime' is not present ...` | The GraphQL schema of the model cannot be read. The numbers in `[@4:3]` are line and column. | Fix the model; `lds:model` knows what the file must hold (the directive declarations, a `type Query`, `scalar DateTime`). |
| `The model schemas/schema.graphql has no entity type: a GraphQL schema needs a type with @domain` | No type of the model is marked `@domain`; JSON Schema files: no `.json` file in the folder. | Mark the entity types with `@domain`, or put the files in the folder; `lds:model`. |
| `ClassCastException`, `NullPointerException`, `type map already contains SearchResult`, `json-path must start with '$'` | A shape of the model LDS cannot build its GraphQL API from: a link to an interface, an entity type named `...Connection` or `<another entity type>Edge`, `SearchResult` with search on, a `@reverseLink` written in the model. | Fix the model with `lds:model`. |
| `The JSON Schema file schemas/Member.json has no "$ref" at its root. It names the definition of the entity type Member: "$ref": "#/$defs/Member"` | A JSON Schema file of the model has no `$ref` at its root to the definition of its entity type. | Add the `$ref` the message names; `lds:model`. |
| `NoSuchFileException: schemas/schema.graphql` | No `schema.graphql` in the mounted folder: the folder was missing (Docker then mounts an empty one), the file has another name, or the folder holds JSON Schema files. | Mount the right folder with an absolute path; name the file with `-e LDS_GRAPHQL_SCHEMA=schemas/<file>`; for JSON Schema files give `-e LDS_GRAPHQL_SCHEMA=` (empty). |
| `Unable to find resource: schemas/Missing.json` | A file named in `LDS_SPECIFICATION_SCHEMA` is not there. | Correct the path. Spaces after the commas of the list are allowed. |
| `Configuration key 'http.port' from env LDS_HTTP_PORT is not a valid int: 'abc'` | A number is not a whole number. | Correct the value. |
| `postgres.driver.port is not a number: abc` | The port of the PostgreSQL of the documents is not a number. | Correct `LDS_POSTGRES_DRIVER_PORT`. |
| `Configuration key '...' from env ... is not a valid boolean: 'yes' (expected true or false)` | A truth value is not `true` or `false`. For a key whose name looks like a secret the value is written `'****'`. | Correct the value. |
| `No persistence providers found for providerId: nope` | `persistence.provider` is not `mem`, `postgres` or `neo4j`. With `mem ` (a space at the end of the line in a file) the message ends with that space. | Correct the value; take away spaces at the end of lines. |
| `persistence.provider is not set: name the persistence provider, such as mem, postgres or neo4j` | `LDS_PERSISTENCE_PROVIDER=` (empty). | Name the store. |
| `persistence.fragment.capacity must be above 0, it is 0`, `persistence.fragment.capacity is not a whole number: 'abc'` | A wrong value of a key that is best left alone. | Take `LDS_PERSISTENCE_FRAGMENT_CAPACITY` away. |
| `No saga log provider nope (sagalog.provider); there are: [...]`, `sagalog.provider is not set: ...` | `LDS_SAGALOG_PROVIDER` is not one of the two saga logs, or empty. | `no.cantara.sagalog.memory.MemorySagaLogInitializer` or `no.cantara.sagalog.postgres.PostgresSagaLogInitializer`, or leave it out. |
| `The saga log has 30 connections in its pool (sagalog.config.connection-pool.max-size) for 30 saga logs (saga.number-of-logs): ... Give the pool at least 41 connections, or use fewer saga logs.` | The pool of the saga log in PostgreSQL is smaller than the number of saga logs and 11. | Leave the pool at its 50, or keep it at least `saga.number-of-logs` + 11. |
| `schema (cluster.owner) must match [A-Za-z0-9_-]+: 'my.org'` | The owner of the saga log in PostgreSQL has a character it does not take (here a `.`). The owner is the name of a schema in the database; its default, `lds`, is taken. | Letters, digits, `_` and `-` only, or leave `LDS_SAGALOG_CONFIG_CLUSTER_OWNER` out. |
| `namespace (cluster.name) must match [A-Za-z0-9-]+: 'my_cluster'` | The saga log's cluster name has a character it does not take. | Letters, digits and `-` only. |
| `No provider named 'nope'; available: [discard, memory, postgres]` | Wrong `txlog.rawdata.provider`. | One of the three. |
| `Missing configuration 'postgres.driver.password'` | The transaction log in PostgreSQL without a password. | Set `LDS_TXLOG_CONFIG_POSTGRES_DRIVER_PASSWORD`. |
| `Configuration 'postgres.driver.ssl-mode' must be one of [...]: nope`, `Configuration 'postgres.driver.ssl-root-cert' needs 'postgres.driver.ssl-mode' verify-ca or verify-full; ...` | A wrong TLS setting of the transaction log in PostgreSQL. | A mode of the list; a root certificate only with `verify-ca` or `verify-full`. |
| `Invalid configuration references: '...' references missing key 'my.hst'` | A `${key}` in a value names a key no source has. | Correct the name, or add the key to the file. |
| `No search index provider found for providerId: ...` | Search is on and `search.index.provider` is not `solr`. | Set it to `solr` or leave it out. |

## The container ends after a wait: an engine

LDS tries an engine that does not answer again, until the wait is over: 60 seconds for the store of the documents,
30 for the saga log and for the transaction log. Each try is a line `... initialization attempt # 2` (and higher),
and a try that failed is a line with its cause, such as `Persistence provider could not be made, tried again: ...`,
so the cause can be read in the log while LDS still waits. With search on, the index queue in PostgreSQL waits for
the database of the transaction log first, for 30 seconds, and logs no line until the wait is over. While LDS
waits, `/ping` gets no connection. When the wait is over, the container ends with exit code 1. For
the transaction log the message starts with `RawdataException: PostgreSQL: Failed to initialize pool:` and goes on
as below.

| Message | Meaning | Fix |
|---|---|---|
| `Failed to initialize pool: Connection to localhost:5432 refused` | PostgreSQL cannot be reached at that address. Inside a container `localhost` is the container itself. | Give the host as LDS sees it: the service name in a compose file, `host.docker.internal` for the user's machine; see [configuration.md](configuration.md). Is PostgreSQL running? |
| `Failed to initialize pool: FATAL: password authentication failed for user "lds"` | Wrong password. | Correct `..._PASSWORD`. |
| `The server requested SCRAM-based authentication, but the password is an empty string.` | No password given for the documents or the saga log; no password has a default. | Set the password of that part. |
| `Failed to initialize pool: FATAL: database "nosuch" does not exist` | LDS makes tables, never databases. | Make the database first (the compose files of this skill make `sagalog` and `txlog`). |
| `Failed to initialize pool: The server does not support SSL.` | The transaction log was given `LDS_TXLOG_CONFIG_POSTGRES_DRIVER_SSL_MODE=require` (or a `verify-` mode), and the PostgreSQL has no TLS. | Leave the mode out, or give PostgreSQL TLS. |
| `RawdataException: PostgreSQL schema 'public' holds topics written by 3.1 ("public".rawdata_message), which this version does not read; ...` | The database of the transaction log was written by LDS 3.0.1 or earlier. LDS from 3.0.2 on starts afresh and reads nothing an earlier LDS wrote. The end of the message, `postgres.migrate-3.1=true`, is advice for other programs that use the client of the transaction log: LDS has no such setting. | Give LDS an empty database for its transaction log; see `lds:operate` on moving up from 3.0.1. |
| `ServiceUnavailableException: Unable to connect to ...` | Neo4j cannot be reached. One try takes half a minute, so this came after 69 seconds, with over a thousand lines of log. | As for PostgreSQL: the address as the container sees it, and is Neo4j running? Neo4j can take a minute or more to start; in a compose file LDS waits for it to be healthy. |
| `PostgresSagaLogException: initialize failed on the connection pool: the database gave the pool 20 of its 50 connections (connection-pool.max-size) and refused more. ... FATAL: sorry, too many clients already` | The saga log takes its whole pool at start, and PostgreSQL has no room for it: another LDS, or other programs, hold its connections. | See [where-data-is-kept.md](where-data-is-kept.md#connections-to-postgresql): one PostgreSQL for each LDS, or a higher `max_connections`. |

Shorten the wait while fixing such a fault: `-e LDS_PERSISTENCE_INITIALIZATION_MAX_WAIT_SECONDS=5` gave the cause
after about 7 seconds with PostgreSQL away. For Neo4j the key does not cut a try short: with it the cause came
after 35 seconds.

Told to stop while it waits (`docker stop`), LDS stops what it has made at once, logs `LDS was asked to end while
it started`, and ends with exit code 143.

Solr is not needed to start: LDS starts without it, `/health/ready` says `DEGRADED`, and what happens to writes
and searches then is `lds:operate`'s.

## The container runs, and nothing answers

| Sign | Meaning | Fix |
|---|---|---|
| The log says `Server started`, the container runs, and `curl` from the machine gets no answer. | `http.host` was set to `127.0.0.1` inside the container, or the `-p` mapping points at another port than LDS listens on. | Leave `http.host` as it is; publish `-p 127.0.0.1:<machine port>:9090`. |
| `/ping` answers `404`; in a compose stack the container turns unhealthy. | `http.prefix` is set; `/ping` and `/health/ready` are then under the prefix (`/lds/ping`). | Leave `http.prefix` alone in the image, or ask under the prefix. |
| `/ns?schema` answers `Unsupported namespace: "ns"`. | `namespace.default` names another namespace. | Use that namespace in the addresses, or take the setting away. |

A wrong value of a key, and a model LDS cannot read, end the process: a container that runs and does not answer is
one of the rows above, or an LDS that still waits for an engine.

## It answers, and something else is wrong

- `/graphql` answers `400 Unsupported namespace: "graphql"`: the model is JSON Schema files, which give no GraphQL
  API. A GraphQL schema gives both; `lds:model`.
- `/ns?schema` answers `[]`: JSON Schema as the model and no `.json` file in the folder.
- `/health/ready` answers `503` (`DOWN`), or writes answer `500` while `/ping` answers `200`, or the container
  stops being healthy later: `lds:operate`.
- The container ended with exit code 143: it was told to stop (`docker stop`) and stopped in order. 137: it was
  ended by force, or the machine ran out of memory for it.
