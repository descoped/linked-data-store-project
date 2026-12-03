---
title: "What's new"
description: "What each release gives you: what you can do now, and what was fixed."
order: 1
---

# What's new

What each release gives you, told from your side: what you can do, what was fixed, and what to do when you move up
from the release before. The full notes of each release are on
[GitHub](https://github.com/descoped/linked-data-store-project/releases).

## 3.0.2

Documents come back as they were written, the model is checked in full, and LDS says at once what is wrong with
its configuration.

### Documents

- **Versions to the microsecond** with the documents in memory or in PostgreSQL, so two writes in one millisecond
  are two versions.
- **Every field name comes back as written**, also one with `.`, `[`, `]` or `\` in it, such as `a.b` or `x[3]`, in
  every store. Each such character counts one byte more toward the limit of a path.
- **A deletion in `?timeline`** is `{"version": "...", "deleted": true}`, with no document, so it is not mistaken
  for an empty document.
- **Removing a part the document does not have** leaves the document as it is: no empty objects are made on the way.
- **`/source/{source}` answers under a prefix** (`http.prefix`).

[The REST API](user/rest-api.md#read-every-version-timeline) shows the timeline.

### The model

- **A single embedded object is checked** with a model that is a GraphQL schema: `address: Address` must be an
  `Address`, the links in it are checked, and a path reaches its fields, such as `/ns/Person/ola/address/city`.
- **More of a GraphQL schema is read as it is written:** a list of an enum is checked item by item, `[Book!] @link`
  is a list of links, and a list of a union of entity types is a list of links to them.
- **A JSON Schema file without a `$ref` at its root stops the start**, with a message that names the `$ref` to add.
  Such a file used to check nothing.
- **Spaces after the commas** of `specification.schema` are allowed.

[The model](user/model.md#files-that-lds-refuses-at-start) lists what stops the start.

### GraphQL

- **Pages of a list of links** follow `after` and `before` in every store. A link to a document that is not there
  takes no place in a page, and a link listed twice is one edge.
- **Pages of links to a union** are in the order of the ids, the same every time.
- **Backward pages** (`last`, or `before`) answer `hasNextPage` and `hasPreviousPage` rightly.
- **Links in an embedded object** are followed, and a list of them comes in pages.
- **With the documents in memory**, a query that follows links backward can no longer stop every read and write,
  and a link replaced at the same time is not followed.

[The GraphQL API](user/graphql-api.md#a-list-of-links) tells how links are paged.

### Search

- **A version that storage no longer holds**, as after a restore from an earlier backup, is not indexed with the
  text of an older version.
- **The index queue in PostgreSQL waits for its database** at start, as long as the transaction log does.

### Running it

- **Configuration that can never work stops the start at once** and names the key: a provider that is not there, a
  port that is no number, a transaction log in PostgreSQL without a password, a `persistence.fragment.capacity`
  that is not a whole number above 0. An engine that is not up yet is tried again, and each try logs why it failed.
- **Spaces are left out** around the entries of the CORS lists and around `postgres.driver.port`.
- **A stop keeps to its time:** each part of LDS gets the time of the stop and is then interrupted.
- **Asked to stop while it waits for an engine at start,** LDS stops what it has made and ends with 143.
- **The transaction log in PostgreSQL has new settings:** TCP keep-alive, the SSL mode and its root certificate, and
  how long a write waits for its log. [Configuration](user/configuration.md#the-transaction-log-1) lists them.
- **No `sun.misc.Unsafe` warnings** in the log of the images.

### Moving up from 3.0.1

- **A transaction log in PostgreSQL** written by 3.0.1 is refused at start: LDS tries for
  `txlog.rawdata.provider.initialization.max-wait-seconds` (30 seconds in the images) and ends. Stop every LDS that
  writes it, start one LDS once with `LDS_TXLOG_CONFIG_POSTGRES_MIGRATE_3_1=true`, and then start the others.
  [Running LDS](user/operations.md#a-transaction-log-written-by-an-earlier-lds) tells what the move does.
- **Documents in PostgreSQL:** a table made by 3.0.1 keeps versions to the millisecond, and PostgreSQL rounds the
  time of a new version to it, so a read at the time a version was written can miss it. Run once, in the database of
  the documents: `ALTER TABLE fragment ALTER COLUMN version TYPE timestamp(6) with time zone`.
- **JSON Schema files:** give each file a `$ref` at its root to the definition of its entity type,
  `"$ref": "#/$defs/Person"` in `Person.json`.
- **Clients:** a single embedded object and a list of an enum are checked, so a document written before can be
  refused when it is written again; a deletion in `?timeline` is `"deleted": true`.
- **Memory and Neo4j** need nothing.

### Not finished in 3.0.2

- LDS answers for one namespace, and lists over REST are not paged.
- A failed write is answered 500 without saying whether it will be finished later.

## 3.0.1

Search that finds what you wrote, writes that never lose a change, and an LDS that says how it is.

### Search

- **Turned on** with `graphql.search.enabled=true` and a Solr core, and asked through GraphQL, so for a model
  written as a GraphQL schema. It is off unless you turn it on.
- **Every text is searched**, also in embedded objects, in lists and in fields the model does not have. Before, only
  fields named `languageText` were. Links, dates and times are not texts, and an entity type marked
  `@domain(searchable: false)` is not searched.
- **By language.** Write a text as `{"languageCode": "nb", "languageText": "..."}` and *luftskip* finds
  *luftskipene*: words match by their stem in Norwegian bokmål and nynorsk, Swedish, English, German and French.
- **Without the special letters.** *boker* finds *bøker*, *Aase* finds *Åse*; the word as written ranks first.
- **At a moment.** A search with a `snapshot` sees each document as it was then; `history: true` gives every version
  that matched.
- **Within a second.** `?searchable=true` on a write waits, at most 10 seconds, until a search finds it, and the answer
  says whether it does: `LDS-Searchable: true` or `false`. It waits for the write also with `sync=false`. When many
  writes already wait for search, it is answered when it is written, with `false`.
- **No update is lost** when Solr is slow or away: it waits in a queue until Solr takes it. The queue is kept with the
  transaction log in PostgreSQL. With no transaction log (the default) or one in memory, the queue is in memory, and
  what Solr has not taken when LDS stops is found again only by a rebuild.
- **Rebuild** the index from storage with `search.index.rebuild=true`, while search keeps answering. It runs at every
  start while it is set, for the default namespace, and then removes what it did not send again.

[The GraphQL API](user/graphql-api.md#search) tells how to search.

### Writes

- **Writes to one document take turns**, so a part and a link written at the same moment are both kept. They take
  turns within one LDS: several LDS that write the same document do not wait for each other.
- **A write that waits more than 30 seconds for its turn** is answered 503: `The document is being written by another
  request. Try again.`
- **A write that names no time is never put before the write before it**, also when the clock of the machine is set
  back.
- **Parts and links are answered when they are written**, as whole documents are, unless `sync=false`.
- **A failed write leaves nothing in the store.** A field written as `null` is kept as absent.
- **Clear refusals:** a body that is not JSON gets 400 with the line and column; the wrong content type 415; an id
  or a path over its limit 400 that says which.

### Reads

- **A missing document is `null` in GraphQL**, not an error, and the rest of the answer is kept.
- **New `Long`** for 64-bit numbers; `Int`, `Float`, `Date` and `Time` are checked when written.
- **The same order of ids in every store.**
- **GraphQL refuses what it cannot read:** a request it cannot read is answered 400 (415 for the wrong content type)
  with a JSON error that says why, and a `snapshot` that is not a time is answered as an error instead of being read
  as now.

### Running it

- **`/health/ready`** says whether LDS can take writes, and which part is down when it cannot: `UP`, `DEGRADED` or
  `DOWN`. `/health/alive` answers while the process runs.
- **A stop in order:** requests being handled finish, new ones get 503, and nothing is left running.
- **A misspelled `LDS_...` variable stops the start** and names it, instead of being passed over.
- **A saga log in PostgreSQL with too few connections stops the start** and says why: its pool
  (`sagalog.config.connection-pool.max-size`) needs at least `saga.number-of-logs` + 11.

### Moving up from 3.0.0

- **Solr:** start once with `search.index.rebuild=true`, so search finds the documents written under 3.0.0.
- **Neo4j:** a document written by 3.0.0 is left out of GraphQL pages that follow a cursor (`after` or `before`), and
  is out of the order of ids in other lists, until it is written again. Reads by id find it.
- **Clients:** `XById` can now be `null`; a field written as `null` is read back absent; a part or a link written
  without `sync` is answered when it is written, not at once.
- **Health checks:** the images declare none. Ask `/health/ready`, as the compose file does.

### Not finished in 3.0.1

- LDS answers for one namespace, and lists over REST are not paged.
- A failed write is answered 500 without saying whether it will be finished later.

## 3.0.0

The first release of LDS 3: a time machine for JSON documents and the links between them. You describe your data
once, and LDS keeps every version of every document and gives it back as it was at any moment.

### Keep every version

- **Every write adds a version**, valid from its own time: the time you give, in the past, the present or the
  future, or else now. A write at the time of a version that is there replaces that version; nothing else is
  overwritten.
- **Read any moment.** Add `?timestamp=` to a read and get the document as it was then, or 404 before it existed.
- **Follow links in time.** A link is followed to the version of the other document that was valid at the same
  moment, so a whole namespace can be read as one snapshot.
- **A delete is a version too:** the document is gone from that time until it is written again, and is still there
  in reads of earlier moments.
- **See the history** of a document with `?timeline`: every version and the time it holds from.

[Concepts](user/concepts.md#snapshots-the-time-machine) explains the time machine.

### Describe your data once

- **A model** as a GraphQL schema, or as JSON Schema 2020-12 files, read when LDS starts.
- **A REST API**, and a **GraphQL API** when the model is a GraphQL schema, made from it with nothing to code.
- **Every document is checked** against the model before it is written, and a refusal says what is wrong and where:
  `$.tags[1]: integer found, string expected`.
- **Links** are fields that name the entity types they may point at; GraphQL follows them both ways.
- `?schema` gives the JSON Schema LDS checks with.

[The model](user/model.md) tells how to write one.

### The REST API

- **Whole documents** at `/{namespace}/{Entity}/{id}`: write with `PUT`, read with `GET`, delete with `DELETE`, and
  list every document of an entity type.
- **Parts of a document** by their path, such as `/ns/Person/ola/address`, read and written on their own.
- **Links** added and removed one at a time: `PUT /ns/Person/ola/employer/Company/acme`.
- **Answered when written:** a whole document unless `sync=false`, a part or a link with `sync=true`; otherwise at
  once.
- **Safe to send again:** a write sent twice with the same time gives the same version.
- **A prefix and CORS** for running behind a proxy and for calls from a browser.

[The REST API](user/rest-api.md) has every address and answer.

### The GraphQL API

- **Queries made from the model:** one document by id, every document of an entity type, in pages.
- **Links followed** in one query, also backwards: who links to this document.
- **Read at a time:** a `snapshot` makes the whole query read as of that moment.
- **Search** by words, with Solr.
- **A page for trying queries** in the browser, at `/graphiql`.

[The GraphQL API](user/graphql-api.md) shows every kind of query.

### Writes you can trust

- **Every write is logged before it is done**, in the transaction log when one is kept (in PostgreSQL), and is then
  written to the store and the search index.
- **A write that was cut off is finished**: by the next write, and, with the saga log in PostgreSQL, after a restart
  or by another LDS on the same saga log.

[Running LDS](user/operations.md#writes-that-fail-crashes-and-recovery) tells what happens when a write fails.

### Your choice of store

- **In memory**, to try LDS and for tests.
- **PostgreSQL 18**, in one table.
- **Neo4j 2026**, as a graph, with every link a relationship.

The same requests and the same answers whichever you pick.
[Configuration](user/configuration.md#choosing-where-lds-keeps-its-data) tells how to choose.

### Run it anywhere

- **Images on Docker Hub**, `descoped/lds`, for Intel and ARM, signed: start LDS with one `docker run`.
- **Three variants:** the regular image `descoped/lds` with a small shell, `descoped/lds:distroless` with nothing but
  Java for production, and `descoped/lds:debug` with the JDK's tools for diagnostics.
- **Configured by environment variables**, `LDS_...`, one setting each.
- **A compose file** that starts LDS with Neo4j, PostgreSQL and Solr, for development.

[Getting started](user/getting-started.md) goes from nothing to a first document.

### Not finished in 3.0.0

- Two writes to parts or links of one document at the same moment can lose a change (fixed in 3.0.1).
- Search finds only texts in fields named `languageText` (fixed in 3.0.1).
- LDS answers for one namespace, and lists over REST are not paged.
- A failed write is answered 500 without saying whether it will be finished later.
