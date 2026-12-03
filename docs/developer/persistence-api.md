---
title: "The persistence interface"
description: "What a persistence provider implements: fragments, documents, reactive streams, transactions."
order: 20
section: Persistence
---

# The persistence interface

This document describes the module `linked-data-store-persistence-provider-api`: the interface between LDS and
the store that keeps its documents. It is for developers who change this module, write a persistence provider, or
call a provider from the application.

## What this part is for

LDS keeps versioned JSON documents in a store that can be exchanged. This module is the contract between the two
sides:

- The application (`linked-data-store-core`) reads and writes documents through `RxJsonPersistence`.
- A provider (memory, PostgreSQL, Neo4j) implements `RxJsonPersistence`, either directly or by implementing the
  smaller `RxPersistence` and putting `RxJsonPersistenceBridge` in front of it.
- A provider is found at start through `PersistenceInitializer`.
- The model is given to a provider as a `Specification`.

The module has no code that talks to a database and no configuration of its own. Its JPMS name is
`io.descoped.lds.persistence.api`. It depends on RxJava 3 and Jackson 3 and on nothing else of LDS.

## Layout

| Package | What is in it |
|---|---|
| `io.descoped.lds.api.persistence` | `PersistenceInitializer` and `@ProviderName` (how a provider is found), `Transaction`, `TransactionFactory`, `TransactionStatistics`, `DocumentKey`, `PersistenceDeletePolicy`, `PersistenceException`, `Limits` (the longest names, ids and paths a provider keeps) and `IdOrder` (the order of ids). |
| `io.descoped.lds.api.persistence.reactivex` | `RxJsonPersistence` (documents), `RxPersistence` ([fragments](../glossary.md#fragment)), `RxJsonPersistenceBridge` (documents on top of fragments), `RxGroupByTools` (cuts an ordered stream into groups), `Range` (bounds and limit of a list), `LinkQuery` (what a read along a link starts from). |
| `io.descoped.lds.api.persistence.streaming` | `Fragment` and `FragmentType`: one stored piece of one value. |
| `io.descoped.lds.api.persistence.flattened` | `FlattenedDocument` (a document as leaves by path), `FlattenedDocumentLeafNode` (one leaf, cut into fragments), `PathComparator` (the order of paths). |
| `io.descoped.lds.api.persistence.json` | `JsonDocument` (a key and a Jackson tree), `JsonToFlattenedDocument` and `FlattenedDocumentToJson` (between a tree and leaves), `JsonTools` (the shared `ObjectMapper` and small conversions). |
| `io.descoped.lds.api.json` | `JsonNavigationPath`: a path into a document, as the application gives it to a provider. `FieldName`: the name of a field as a step of a path. |
| `io.descoped.lds.api.specification` | `Specification`, `SpecificationElement`, `SpecificationElementType`, `SpecificationTraversal`, `SpecificationValidator`: the model as a provider sees it. |

`module-info.java` exports all seven packages. It `requires transitive` RxJava and Jackson databind, because the
interfaces expose `Flowable`, `Maybe`, `Single`, `Completable` and `JsonNode`.

Who uses what:

- `linked-data-store-core` calls `RxJsonPersistence` and builds the `Specification`. It refuses what goes past
  `Limits` before a provider sees it, and orders ids with `IdOrder` where it orders them itself.
- The memory and PostgreSQL providers implement `RxPersistence` and return an `RxJsonPersistenceBridge`.
- The Neo4j provider implements `RxJsonPersistence` itself. It builds the tree of a document it reads from
  `FlattenedDocumentLeafNode` leaves (with their `FragmentType`), a `FlattenedDocument` and
  `FlattenedDocumentToJson` of this module, and uses `JsonNavigationPath`, `LinkQuery`, `Range`, and `IdOrder.key`
  for the order of its ids.
- `linked-data-store-search-provider-api` uses `DocumentKey` (in a search hit), and so does the Solr provider; neither
  flattens a document. Core takes the texts of a document for the search index from its `JsonDocument` tree, with
  the specification (`IndexEntries`).
- `EmptyPersistence` in `linked-data-store-core` (package `io.descoped.lds.graphql.schemas`) is an
  `RxJsonPersistence` that holds nothing. Only the test `GraphQLSchemaBuilderTest` uses it. It implements every
  method of the interface, so it changes when the interface does.

## The words of this level

- **Document key.**
  `DocumentKey`: namespace, [entity type](../glossary.md#entity-type), id and the
  [valid time](../glossary.md#valid-time) of the version (`timestamp()`, a `ZonedDateTime`). One key is one version
  of one document.

- **Document.**
  `JsonDocument`: a `DocumentKey` and the Jackson tree of that version.

- **Leaf.**
  One value of a document that has nothing below it: a text, a number, a boolean, a null, an object with no fields
  or an array with no elements. `FlattenedDocumentLeafNode`.

- **Path.**
  Where a leaf is in the document, written from the root `$`: `$.address.city`, `$.name[1].first`, `$.grid[0][2]`.

- **Fragment.**
  `Fragment`: one stored piece of one leaf. A text that is longer than the fragment capacity of the provider is cut
  into several fragments; every other leaf is one fragment. A fragment is made from the `DocumentKey` of its
  version, the path of the leaf, its `FragmentType`, the offset of the piece in the value and the bytes.

- **Flattened document.**
  `FlattenedDocument`: the leaves of one version, by path.

## RxJsonPersistence: documents

`RxJsonPersistence` is what the application calls. Every method takes the `Transaction` to work in. An
[as-of read](../glossary.md#as-of-read) takes a `snapshot`; the answer is the document as it is at that time (see
[Versions and time](#versions-and-time)).

| Method | What it promises |
|---|---|
| `readDocument(tx, snapshot, ns, entity, id)` gives `Maybe<JsonDocument>` | The version of the document that is valid at `snapshot`. Empty when the document has no version at or before `snapshot`, and when the version valid then is a tombstone. |
| `readDocuments(tx, snapshot, ns, entity, range)` gives `Flowable<JsonDocument>` | Every document of the entity type as it is at `snapshot`, one for each id, ordered by id in the order of code points (see [Limits and the order of ids](#limits-and-the-order-of-ids)). A document that is marked as deleted at `snapshot` is left out and takes no place in the page. `after` and `before` of the range are ids, both exclusive. The limit counts documents. A backward range gives descending ids. |
| `readDocumentVersions(tx, ns, entity, id, range)` gives `Flowable<JsonDocument>` | Every version of one document, oldest first, or newest first for a backward range. A tombstone is one of the versions and comes as a deleted document: its tree is null, so `deleted()` is true. `after` and `before` of the range are valid times, both exclusive. |
| `readAllDocumentVersions(tx, ns, entity)` gives `Flowable<JsonDocument>` | Every version of every document of the entity type, tombstones included, for a rebuild of what is made from the store (the search index). The documents come by id in the order of code points, the versions of one id together, in an order the provider chooses. A tombstone comes as a document whose tree is null, so `deleted()` is true. |
| `readTargetDocuments(tx, snapshot, query, range)`, with `query` a `LinkQuery(ns, sourceEntity, sourceId, relationPath, targetEntity)` | The documents of `targetEntity` that the source document, as it is at `snapshot`, links to at `relationPath`, each once, ordered by id as `readDocuments` orders them. `after` and `before` of the range are ids, both exclusive. Each target is read as it is at `snapshot`; a target that is not there then is left out and takes no place in the page: the limit counts the targets that are there. |
| `readSourceDocuments(tx, snapshot, query, range)`, with `query` a `LinkQuery(ns, targetEntity, targetId, relationPath, sourceEntity)` | The documents of `sourceEntity` that, as they are at `snapshot`, hold a link to the target at `relationPath`. The range is on the ids of the sources. The target does not have to exist. |
| `findDocument(tx, snapshot, ns, entity, path, value, range)` | The documents of the entity type that, as they are at `snapshot`, hold the text `value` at `path`. `[]` in the path means any element of an array. |
| `createOrOverwrite(tx, document, specification)` and the same with a `Flowable<JsonDocument>` | Writes versions. A version that is there with the same key is replaced as a whole, and so is a tombstone at the same valid time. Other versions are not touched. The documents of one call may be versions of one document in any order of time. |
| `markDocumentDeleted(tx, ns, entity, id, version, policy)` | Writes a tombstone at the valid time `version` (see [Deletion markers](#deletion-markers)). |
| `deleteDocument(tx, ns, entity, id, version, policy)` | Removes one version, or one tombstone, as if it was never written: the version before it is valid until the next one. |
| `deleteAllDocumentVersions(tx, ns, entity, id, policy)` | Removes every version of one document. |
| `deleteAllEntities(tx, ns, entity, specification)` | Removes every version of every document of one entity type in one namespace, also of an entity type that the specification does not have. |
| `hasPrevious(tx, snapshot, ns, entity, id)`, `hasNext(...)` give `Single<Boolean>` | Whether a document of the entity type with a smaller, or a greater, id is there at `snapshot`. |
| `createTransaction(readOnly)` | A new transaction (see [Transactions and their factory](#transactions-and-their-factory)). |
| `close()` | Releases what the provider holds. The application calls it when it stops. |

A provider stores a document as it is given and gives it back the same: also a field the model does not have, a
value of another kind than the model says, a null, an array inside an array. The shared suite
(`PersistenceIntegrationTest`) holds every provider to this and to the table above, also a field whose name holds
the syntax of a path, such as `a.b` or `x[0]` (see [From a tree to leaves](#from-a-tree-to-leaves)).

What the application uses today: `readDocument`, `readDocuments`, `readDocumentVersions`,
`readAllDocumentVersions` (the rebuild of the search index, `IndexRebuild`), `readTargetDocuments`,
`readSourceDocuments`, `hasPrevious`, `hasNext`, `createOrOverwrite`, `markDocumentDeleted`, `createTransaction`
and `close`. `findDocument`, `deleteDocument`, `deleteAllDocumentVersions` and `deleteAllEntities` are called by
tests only.

Not finished: `RxJsonPersistence` says of itself that it is a temporary interface. Its comments leave open how a
failure of the store is reported: the Javadoc of ten of its methods (`readDocument`, `readDocuments`,
`readDocumentVersions`, both `createOrOverwrite`, `deleteDocument`, `deleteAllDocumentVersions`,
`markDocumentDeleted`, `hasPrevious`, `hasNext`) says that `onError(PersistenceException)` is not settled.

### Range

`Range<T>` carries the bounds and the limit of a list: `after` and `before` (ids, or times for versions) and
either `first` or `last`. Giving both `first` and `last` throws `IllegalArgumentException`. It is made with the
static methods: `unbounded()`, `first(n)`, `last(n)`, `firstAfter(n, x)`, `lastBefore(n, x)`, `between(a, b)`,
`firstBetween(n, a, b)`, `lastBetween(n, a, b)`.

`isBackward()` is true when the range has `last`, or has `before` and no `after`. A backward range is read from
the end: `Range.last(2)` over the ids `p000` to `p099` gives `p099`, `p098`. The direction is settled when the
range is made and is kept by the two methods that make a range of another: `Range.unlimited(range)` is the same
bounds without the limit, read in the same direction (`Range.unlimited(Range.last(2))` is backward, as
`Range.last(2)` is), and `Range.copy(range, mapper)` is the same range over another type.

Measured with the bridge and the memory provider, over the ids `p000` to `p099`: `Range.between("p003", "p006")`
gives `p004`, `p005`; `Range.lastBefore(2, "p003")` gives `p002`, `p001`; `Range.firstAfter(2, "p097")` gives
`p098`, `p099`; `Range.lastBetween(2, "p003", "p008")` gives `p007`, `p006`.

## RxPersistence: fragments

`RxPersistence` is the smaller interface a provider can implement instead. It carries fragments, not documents.
`RxJsonPersistenceBridge` turns it into an `RxJsonPersistence`.

| Method | What the bridge expects |
|---|---|
| `createOrOverwrite(tx, fragments)` | Stores the fragments. When the first fragment of a document version arrives, what is stored for that version is removed first. |
| `read(tx, snapshot, ns, entity, id)` | The fragments of the version valid at `snapshot`. When that version is a tombstone: one fragment of type `DELETED`. |
| `readVersions(tx, ns, entity, id, range)` | The fragments of the versions in the range, tombstones included, oldest first, or newest first for a backward range. `after` is not a strict bound: the version that was valid at that time is the first one, and the bridge drops it. `before` is exclusive. The store may apply the limit, counting versions, or leave it to the bridge. |
| `readAllVersions(tx, ns, entity)` | The fragments of every version of every document of the entity type, tombstones included: by id, then by version in an order the store chooses, then by path. |
| `readAll(tx, snapshot, ns, entity, range)` | For every id inside the range, both bounds exclusive, the fragments of the version valid at `snapshot`, by ascending id in the order of code points, or descending for a backward range. A document whose version at `snapshot` is a tombstone is left out. The store may apply the limit, counting the documents it gives, or leave it to the bridge. |
| `find(tx, snapshot, ns, entity, path, value, range)` | The fragments of every document whose version valid at `snapshot` holds `value` at `path`, by ascending id, or descending for a backward range. The path has no array positions (`$.tags[]`). The value is the bytes of the first fragment of the text, as they are stored. The store may give a document that does not hold the value (a false match), and may apply the bounds of the range. The bridge gives it the range without its limit. The PostgreSQL provider applies the bounds in its statement; the memory provider reads the direction only. |
| `delete`, `deleteAllVersions`, `markDeleted` | As the methods of `RxJsonPersistence` with the same meaning. |
| `deleteAllEntities(tx, ns, entity)` | Removes every version of every document of the entity type, and whatever the store keeps to find them by, at whatever path they hold a value. It is not given the specification, so it does the same for an entity type the specification does not have. |
| `transactionFactory()`, `createTransaction(readOnly)`, `close()` | The transactions of the provider. |
| `hasPrevious`, `hasNext` | The bridge does not call them. It answers from its own `readDocuments`. |

A read that gives several documents or versions gives them in the order of its range, forward or backward, and
the fragments of each one together, by path and offset. The bridge cuts the documents from the stream as it comes
and never sorts it. The storage order is id, then valid time of the version, then path. The memory provider keys a
version by its date and time negated, so it keeps the versions of an id newest first, and its `readAllVersions`
gives them so.

Every read must give the fragments of one text in the order of their offsets, also a read from the end: the
pieces of a text are joined as they come.

## Fragments and flattened documents

### From a tree to leaves

`JsonToFlattenedDocument.toDocument()` walks the Jackson tree and makes one `FlattenedDocumentLeafNode` for every
leaf. The path of a leaf is built on the way down:

- The root is `$`.
- A field adds `.` and its name: `$.address.city`.
- An element of an array adds its place in brackets to the last part: `$.tags[0]`, `$.grid[1][0]`.
- An object with fields and an array with elements are not leaves. They exist through the paths of what is in
  them.
- A name is written as a step of the path by `FieldName.escape`: a `\` goes before each character of the name
  that is the syntax of a path (`.`, `[`, `]`) and before each `\`. Any other name is written as it is. So the
  field `a.b` is the path `$.a\.b`, the field `x[0]` is `$.x\[0\]`, and a document with `"a.b"` and
  `"a": {"b": ...}` has two leaves on two paths, `$.a\.b` and `$.a.b`. The way back (`FlattenedDocumentToJson`,
  below) reads the name without its escapes, so every field comes back as it was written, through the bridge and
  through the Neo4j provider, which writes and reads its paths with `FieldName` too. The shared suite holds every
  provider to it (`thatAFieldWhoseNameHoldsTheSyntaxOfAPathIsKept`). An escape is a byte of the path, counted in
  its limit (see [Limits](#limits)).

| `FragmentType` | Leaf | Value as stored |
|---|---|---|
| `NULL` (0) | a JSON null | no bytes |
| `DELETED` (1) | a tombstone, never made from a document | no bytes |
| `EMPTY_OBJECT` (2) | `{}` | no bytes |
| `EMPTY_ARRAY` (3) | `[]` | no bytes |
| `STRING` (4) | a text | its UTF-8 bytes, in one or more fragments |
| `NUMERIC` (5) | a number | the text of the number in UTF-8, one fragment |
| `BOOLEAN` (6) | true or false | one byte, 1 or 0 |

The number in brackets is the type code (`FragmentType.getTypeCode`), which the memory provider stores in the key
of a fragment. The PostgreSQL provider stores the ordinal of the type, which is the same number, and reads it
with `FragmentType.fromTypeCode`. `FlattenedDocumentLeafNode.valueByOffset` throws `IllegalStateException` for
`DELETED`.

`FlattenedDocument` keeps its leaves in a map ordered by `PathComparator`: a path of fewer parts comes first;
paths of as many parts are compared part by part; a part of digits comes before a part that is not; two parts of
digits are compared as numbers, so `$.a[9]` is before `$.a[10]`; other parts are compared as text. A dot or a
bracket of a name, after its escape, cuts a path into parts as well; that only places the path among the others.
Two paths are the same only when they are the same text.

`FlattenedDocument.fragmentIterator()` gives the fragments of the leaves in that order. A leaf makes its fragments
in `FlattenedDocumentLeafNode.valueByOffset`: a text is encoded to UTF-8 into a buffer of the fragment capacity,
and each full buffer is one fragment. The `offset` of a fragment is the number of bytes before it. A character is
not cut in two, so a fragment can be a few bytes shorter than the capacity: with a capacity of 8 bytes, the text
`abcdefgåååxyz` is cut into `abcdefg` (7 bytes), `åååxy` (8 bytes) and `z`. A text with no characters is one
fragment of no bytes.

Not finished: `valueByOffset` does not return when the capacity is smaller than the bytes of one character of the
text (a character is 1 to 4 bytes in UTF-8). Seen with a capacity of 1 and the text `å`, and with a capacity of 3
and a text with an emoji: the call was still running after 3 seconds. The memory provider refuses a capacity of 0
or less at start; nothing refuses a capacity of 1 to 3.

This document, flattened with a fragment capacity of 8 bytes:

```json
{
  "name": "Ola Nordmann",
  "born": 1998,
  "weight": 3.82,
  "human": true,
  "nothing": null,
  "address": {"city": "Oslo"},
  "tags": ["a", "b"],
  "grid": [
    [1, 2],
    [3]
  ],
  "empty": {},
  "none": [],
  "friends": ["/Person/kari"],
  "many": [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10]
}
```

```java
FlattenedDocument flat = new JsonToFlattenedDocument("ns", "Person", "ola", version, json, 8).toDocument();
Iterator<Fragment> fragments = flat.fragmentIterator();
```

gives these fragments (path, type, offset, value):

```
$.born         NUMERIC      offset=0 value="1998"
$.empty        EMPTY_OBJECT offset=0 value=0 bytes
$.human        BOOLEAN      offset=0 value=byte 1
$.name         STRING       offset=0 value="Ola Nord"
$.name         STRING       offset=8 value="mann"
$.none         EMPTY_ARRAY  offset=0 value=0 bytes
$.nothing      NULL         offset=0 value=0 bytes
$.weight       NUMERIC      offset=0 value="3.82"
$.address.city STRING       offset=0 value="Oslo"
$.friends[0]   STRING       offset=0 value="/Person/"
$.friends[0]   STRING       offset=8 value="kari"
$.many[0]      NUMERIC      offset=0 value="0"
...
$.many[9]      NUMERIC      offset=0 value="9"
$.many[10]     NUMERIC      offset=0 value="10"
$.tags[0]      STRING       offset=0 value="a"
$.tags[1]      STRING       offset=0 value="b"
$.grid[0][0]   NUMERIC      offset=0 value="1"
$.grid[0][1]   NUMERIC      offset=0 value="2"
$.grid[1][0]   NUMERIC      offset=0 value="3"
```

### From leaves to a tree

`FlattenedDocument.decodeDocument(key, fragmentsByPath, capacity)` makes the leaves from the fragments of each
path. The fragments of a text are decoded in the order they are given. A fragment of type `DELETED` makes the
document a deleted one (`deleted()` is true). In a store the tombstone is the only fragment of its version, so
the deleted document has no leaves. The type of a path is the type of its first fragment.

`FlattenedDocumentToJson.toJsonNode()` builds the tree. Each leaf is put where its path says, in whatever order
the leaves come. A path is read once from start to end: a part is what is between two dots that do not follow an
escape, a `[` with at most nine digits and a `]` at the end of a part is a place, and a character after an escape
is part of the name. The elements of an array are in the order of their places, and a place that no leaf names leaves
no gap. A leaf of type `EMPTY_OBJECT` or `EMPTY_ARRAY` at a place that other leaves put something into takes
nothing away: the Neo4j provider gives such a leaf for every object and array. A document without leaves is `{}`.

Two things are not the same after the round trip through the bridge:

- The fields of an object come back in the order of their paths, not in the order they were written. The document
  above comes back as:

  ```json
  {"born":1998,"empty":{},"human":true,"name":"Ola Nordmann","none":[],"nothing":null,"weight":3.82,
   "address":{"city":"Oslo"},"friends":["/Person/kari"],"many":[0,1,2,3,4,5,6,7,8,9,10],"tags":["a","b"],
   "grid":[[1,2],[3]]}
  ```
- A number is stored as its text and read as the smallest of `int`, `long` and `double` that holds it
  (`FlattenedDocumentToJson.number`). An integer that needs more than 64 bits comes back as a `double`:
  `12345678901234567890` is read as `1.2345678901234567E19`.

`Fragment` is `Comparable`: namespace, entity type, id, valid time, path (as text), type, offset, value. The
texts are compared in the order of their code points (`IdOrder.compare`). The bridge does not sort fragments.
`Fragment.equals` compares the same fields except the type. `Fragment.computeIndexUnawarePath` takes the places
out of a path (`$.a.b[3103].c.d[2].e` becomes `$.a.b[].c.d[].e` and the list 3103, 2), and
`computePathFromIndexUnawarePathAndIndices` puts them back. The memory and PostgreSQL providers store a path that
way. `Fragment.hashOf` is the SHA-1 of a value, which the memory provider uses in the keys of its index.

## The bridge: how one ordered fragment stream becomes documents

`RxJsonPersistenceBridge(RxPersistence persistence, int fragmentSize)` implements `RxJsonPersistence`.
`fragmentSize` is the fragment capacity in bytes.

### A write

`createOrOverwrite` flattens each document (`JsonToFlattenedDocument`) and gives the fragments of all documents,
one document after the other (`concatMap`), to `RxPersistence.createOrOverwrite`. The bridge does not read the
`specification` it is given, and it checks nothing in the document.

### A read of one document

`readDocument` asks `RxPersistence.read` for the fragments and gives them to `toDocuments`, then takes the first
document. Nothing is sorted and nothing more than the fragments of that version is read.

### toDocuments and RxGroupByTools.groupByOrdered

`RxJsonPersistenceBridge.toDocuments(fragments, fragmentSize, includeDeleted)` is the place where fragments become
documents:

1. The stream ends at the first streaming-control fragment (`takeWhile`).
2. `RxGroupByTools.groupByOrdered` cuts the stream into groups with the same `DocumentKey`.
3. Each group is collected into a map from path to fragments (`toMultimap`) and decoded
   (`FlattenedDocument.decodeDocument`). The groups are taken one after the other (`concatMap`).
4. A deleted document is dropped, unless `includeDeleted` is true (it is true only for the versions of a document);
   kept, it is a `JsonDocument` whose tree is null.
5. For every other document `FlattenedDocumentToJson` builds the tree, and the result is a `JsonDocument`.

Not finished: no provider makes a streaming-control fragment, so the `takeWhile` of step 1 never ends a stream.
It uses `Fragment.isStreamingControl` only. Only the test `FragmentOrderTest` makes a streaming-control fragment
(the second constructor of `Fragment`, which the first calls with `false`), and only it uses `isLimited`,
`isNotLimited`, the codes `LIMITED_CODE` and `NOT_LIMITED_CODE` and `Fragment.samePathAs`.

`groupByOrdered(upstream, groupKeyFunction)` assumes that the items of one group follow each other. It works like
this:

- The first item of a group passes on and becomes a `MyGroupedFlowable` (the key and a `Flowable` of the items).
  It is also put in a queue for that group.
- The following items of the same group are put in the queue and not passed on (`filter`), so the source is asked
  for the next item.
- The first item of the next group puts an end mark in the queue of the group before it. So does the end of the
  source. An error of the source after the first group is open is put in the queue of that group, which ends with
  it after its items, and the stream of groups then completes, so the error reaches the reader once. An error
  before the first group ends the stream of groups.
- The `Flowable` of a group reads its queue (`Flowable.generate`, `BlockingQueue.take`) on a thread of its own
  (`Schedulers.newThread()`), until the end mark.
- A group whose reader cancels it ends without a signal, which no one would receive: when the wait in
  `BlockingQueue.take` is interrupted by the cancel, and when it takes the cancel mark or an error after the
  cancel (`RxGroupByToolsTest`).

The result is a [reactive stream](../glossary.md#reactive-stream), and the demand of the reader (backpressure)
counts groups, so the source is asked for more only when a group is asked for. The items of a group are held in
memory until the group is read. `concatMap` asks for two groups at a time, so the source is
up to two groups ahead of the reader. Measured with a source of 1000 items in groups of 10, the groups read one
after the other with `concatMap` as the bridge reads them: taking 1 group makes the source give 11 items, taking
2 or 3 groups 31 items, taking 5 groups 51 items.

An error of the source ends the read with that error: with 25 items in groups of 10 and then an error, read with
`concatMap` and `toList`, the reader got the first two groups and then the error, once.

The state of `groupByOrdered` (the current key and the queues) is made once for each call and cleared when the
result is subscribed to. One result has one subscriber at a time; it can be subscribed to again after that
subscriber is done.

The items of a group must follow each other. When a key comes back after another key, the read does not end:
with the keys 1, 1, 2, 1, 1 from a source that gives all its items at once, no answer came in 10 of 10 runs. The
queue of a key is used again when the key comes back, and a group clears its queue when its `Flowable` ends.

Not finished: `groupByOrdered` starts a new thread for every group, which in the bridge is every document of a
list. It keeps an entry for every group in a map and does not remove it. A cancel can still fail: when the groups
are read with `group.flowable().toList().toFlowable()` or with `group.flowable().toMultimap(...).toFlowable()` and
the reader stops early with `take(1)`, the cancel handler is interrupted in `BlockingQueue.put`, and RxJava
reports an `UndeliverableException` caused by `InterruptedException`. Seen in 50 of 50 runs with each of the two,
over 1000 items in groups of 10. It was not seen with the chain as the bridge has it, where a `map` stands between
`toMultimap` and `toFlowable`, and not with the bridge and the memory provider (a list with `Range.first(1)`,
`readDocument`, `hasNext`). A change of that chain in `toDocuments` can bring the error in.

### A list

A list streams. The provider gives the documents in the order of the range, forward or backward, and the bridge
cuts them from the stream as they come (`toDocuments`) and never sorts. Then
`limit(documents, keyOf, range, order)` keeps the page: for a forward range `skipWhile` key is not after `after`,
`takeWhile` key is before `before`, `take(first)`; for a backward range the same from the other end with `last`.
The key is the id, compared in the order of code points (`IdOrder.CODE_POINTS`), or the instant of the version.
`take` cancels the stream when the page is full, so the read ends there and the provider is not read to its end
(it is asked for up to two documents ahead, see above).

| Method | Provider read | The range given to it | After `toDocuments` |
|---|---|---|---|
| `readDocuments` | `readAll` | as it is, with its limit: the provider leaves deleted documents out, so a limit it applies counts the documents of the page | `limit` |
| `readDocumentVersions` | `readVersions` | without its limit (`Range.unlimited`, which keeps the direction): the first version the provider gives is the one valid at `after`, which `limit` leaves out | `limit`, on the instants of the versions; tombstones are kept, as documents whose tree is null |
| `findDocument` | `find` | without its limit: a false match is left out before the limit, so it takes no place in the page | the documents that do not hold the value are dropped, then `limit` |
| `readSourceDocuments` | `find` | without its limit, as for `findDocument` | the documents that do not hold the link at the path are dropped, then `limit` |
| `readAllDocumentVersions` | `readAllVersions` | none | tombstones are kept, as documents whose tree is null |

`findDocument` and `readSourceDocuments` ask `find` for the first `fragmentSize` bytes of the UTF-8 text of the
value, and afterwards drop every document that does not hold exactly the value in a text at the path
(`JsonDocument.traverseField`). The fragment store may answer with a document that only looks like a match: a
number written the same way as the text, a text that begins with the same bytes, or a version that was written
again at the same time with another value. Only texts are found; a comment in the code says so.

`hasPrevious` and `hasNext` are `readDocuments` with `Range.lastBefore(1, id)` and `Range.firstAfter(1, id)`, and
the question whether anything came.

The shared suite holds the bridge and its providers to this: a page in either direction holds whole documents,
also a text longer than one fragment, and no deleted one
(`thatAPageInEitherDirectionHoldsWholeDocumentsAndNoDeletedOne`), and a false match takes no place in a page of a
find (`thatAFalseMatchTakesNoPlaceInAPageOfAFind`).

## Links at this level

A [link](../glossary.md#link) is a text of the form `/Entity/id` in a field of a document. In the store it is a
`STRING` leaf like any other text. Nothing in this module checks, when a document is written, that the target of a
link exists, so a link may be a dangling reference.

`RxJsonPersistenceBridge.readTargetDocuments` follows links:

1. It reads the source document at `snapshot`.
2. It visits the path in the document (`JsonDocument.traverseField`); `[]` in the path visits every element.
3. A value counts as a link when it is a text that matches `/(?<entity>[^/]*)/(?<id>[^/]*)` as a whole and its
   entity type is the target entity type asked for. Any other value is skipped. Neither part holds a `/`, so a
   text such as `/Person/a/b` is not a link here; core refuses an id with a `/` (`ResourceContext`).
4. The ids are sorted in the order of code points (descending for a backward range), each id once, and the bounds
   of the range are applied to them, `after` and `before` both exclusive (`limit`, with the range unlimited).
5. Each target is read in turn with `readDocument` at `snapshot`, and the limit of the range is applied to what
   is read. A target that is not there gives nothing and takes no place in the page. A link that is in the field
   twice gives its target once.

The shared suite holds the bridge, and the Neo4j provider, to this
(`thatThePagesOfLinkedDocumentsHoldTheDocumentsInsideTheirBoundsAndNoMissingOne`): with links to `page-c`, a
missing `page-0ghost`, `page-a`, a target written after the snapshot, `page-b`, `page-a` again and a missing
`page-zghost`, `Range.first(2)` gives `page-a`, `page-b`, `Range.firstAfter(1, "page-a")` gives `page-b` and
`Range.last(2)` gives `page-c`, `page-b`.

The path must name the elements of an array with `[]`. `traverseField` does not know a place: with the path
`$.friends[1]` nothing is visited and `readTargetDocuments` gives nothing.

`readSourceDocuments` is the find of `findDocument` for the text `/targetEntity/targetId` at the path in the
source entity type: `find` is asked with the first fragment of the text, every document that does not hold the
whole text at the path is dropped, and then the range is applied. So a link whose text is longer than the fragment
capacity is found, and a source whose link only begins the same, or was replaced by another link at the same
valid time, is not, and takes no place in a page (`MemoryReverseLinkTest` of the memory provider).

The bridge does not ask the specification whether the path is a link field. A text of the form `/Entity/id` in
any field is followed when that path is asked for. The Neo4j provider follows only the fields that the
specification calls links.

## Limits and the order of ids

### Limits

`Limits` holds one set of limits for every provider, counted in bytes of UTF-8, as the stores count them:

| Constant | Bytes | What it limits |
|---|---|---|
| `NAMESPACE_BYTES` | 64 | a namespace |
| `ENTITY_BYTES` | 128 | the name of an entity type |
| `ID_BYTES` | 1024 | the id of a document |
| `PATH_BYTES` | 1024 | the path of a value as it is stored: `$`, then `.` and the name of each field, with its escapes, and `[]` for each array (`$.address.street`, `$.tags[]`, `$.a\.b`) |
| `ARRAY_LEVELS` | 32 (arrays, not bytes) | the arrays on the path of a value, the arrays that hold arrays included |

The store with the least room sets them: PostgreSQL 18. One entry of its primary key holds the namespace, the entity
type, the id, the version, the path of a value and the positions of the arrays on that path, at most 2,704 bytes in
all. The limits use about 2,420 of them: 64 + 128 + 1,024 + 1,024, 4 bytes for each of at most 32 positions, and
about 50 for the version and the headers. A key of Neo4j 2026 holds about 8,150 bytes, and the memory provider has
no limit. A limit is raised only when every provider keeps the new one.

`Limits.utf8Length(text)` counts the bytes without encoding the text. `Limits.overLimit(document)` walks a
document and gives a text that names the first path that goes past `PATH_BYTES` or `ARRAY_LEVELS`, or null:
`The path of a value is at most 1024 bytes in UTF-8: $....` or `A value is in at most 32 arrays: $....`, with the
path cut after 80 characters.

A provider does not check the limits. Core refuses what goes past them before a provider sees it: an id over `ID_BYTES`
is answered 400 (`ResourceContext`), a document that `overLimit` names is answered 400 (`ManagedResourceHandler`, and
`EmbeddedResourceHandler` for a write of a part of a document), and a namespace or an entity type over its limit stops
the start (`UndertowApplication`). The shared suite keeps a document at every limit at once on every provider
(`thatADocumentAtEveryLimitIsKept`, see [the shared suite](persistence-tck.md)).

### The order of ids

`IdOrder` is the [order of ids](../glossary.md#order-of-ids): the order of their Unicode code points, which is
the order of their bytes in UTF-8. Every provider gives a list in it and bounds a range by it:

- The memory provider compares the packed bytes of its keys, and PostgreSQL compares the bytes of its columns
  (`COLLATE "POSIX"`).
- The bridge and core compare with `IdOrder.CODE_POINTS` (`IdOrder.compare`).
- Neo4j compares texts by UTF-16. Each document node has the property `idOrder`, the key `IdOrder.key(id)`, and
  Neo4j orders and bounds by it (see [the Neo4j provider](persistence-neo4j.md)).

Java's own order of strings (`String.compareTo`) is by UTF-16 code units and differs in one place: a character above
U+FFFF (two code units from U+D800, such as 😀) comes before one of U+E000 to U+FFFF (such as `ﬀ` or a full-width
`Ａ`) in Java, and after it in `IdOrder`. Code that orders ids does not use `String.compareTo`.

`IdOrder.key(text)` is a text whose order by UTF-16, by code points and by UTF-8 is the order of the code points of
the given text, for a store that compares by UTF-16: a character below U+D800 stands for itself, and each character
from U+E000 is two characters of U+E000 to U+EFFF. The key holds no surrogate and is at most twice as long as the
text. `IdOrder.isWellFormed(text)` is false for a text with half of a character above U+FFFF (an unpaired
surrogate); core refuses such an id.

## Versions and time

A version of a document is identified by its valid time, `DocumentKey.timestamp()`. The same time appears in
every fragment of the version (`Fragment.timestamp()`).

- An as-of read at `snapshot` gives the latest version whose valid time is not after `snapshot`. The bound is
  inclusive: a read at exactly the valid time of a version gives that version.
- A version is valid from its own valid time until the valid time of the next version. Versions may be written in
  any order of time.
- A write at the valid time of a version that is there replaces it.
- The precision of a valid time is the provider's. The memory provider (`MemoryRxPersistence.toTuple`) and the
  PostgreSQL provider (`PostgresPersistence.instantOf`) keep a version to the microsecond: a version comes back cut
  to whole microseconds, and two writes of one document within the same microsecond are one version, the later
  replacing the earlier. The Neo4j provider keeps the time as it is given. Core does not cut a time a request
  names; a write that names none gets the time of its turn, to the microsecond (`DocumentLocks.timeOfTurn`). The
  shared suite keeps two versions three microseconds apart, in one millisecond
  (`thatVersionsAMicrosecondApartAreEachKept`).

How times are compared in this module:

- `DocumentKey.equals` and `Fragment.equals` use `ZonedDateTime.equals`. Two times that are the same instant in
  different zones are not equal there: `2020-01-01T00:00Z[Etc/UTC]` is not equal to `2020-01-01T01:00+01:00`, and
  not to `2020-01-01T00:00Z` either. `groupByOrdered` groups by `DocumentKey`, so every fragment of a version must
  carry an equal time. The memory and PostgreSQL providers give every time back in the zone `Etc/UTC`.
- `Fragment.compareTo` uses `ZonedDateTime.compareTo`, which orders by instant first.
- The bridge compares instants when it applies the range of `readDocumentVersions`.

Core turns the time of a request into the zone `Etc/UTC` before a provider is called: the `timestamp` of a REST
request and the `snapshot` of a GraphQL request are both read with `RequestTime.parse` in
`linked-data-store-core`. With LDS in memory, a document that exists from `2021-01-01T00:00:00Z` is the target of
a link, and the GraphQL query with `snapshot=2021-01-01T00:30:00Z` and with `snapshot=2020-12-31T23:30:00-01:00`,
the same instant, gives the target both times.

Not finished: the interfaces take and give `ZonedDateTime`. An [invariant](architecture.md#the-invariants) of the
project is that versions are stored and compared as UTC instants, and a comment in the bridge says the same.
What a provider does with a time in another zone is up to the provider today. The PostgreSQL and Neo4j providers
turn every time they are given into its instant (`PostgresPersistence.instantOf`, `Neo4jPersistence.inUtc`). The
memory provider stores the date and time of day as they are given, without changing the zone
(`MemoryRxPersistence.toTuple`); see [the memory provider](persistence-memory.md). Seen through the bridge with
the memory provider: a version written with the time `2020-01-01T01:00+01:00` comes back with the key
`2020-01-01T01:00Z[Etc/UTC]`, an hour later than it was written, and a read at `2020-01-01T00:30Z` does not find
it. LDS itself gives a provider only times in UTC: in the zone `Etc/UTC`, or, in the readiness check, with the
offset `Z`, whose date and time are the same. So this is not seen through LDS.

## Deletion markers

A document is not removed when a user deletes it. `markDocumentDeleted` writes a deletion marker, a
[tombstone](../glossary.md#tombstone): a version that says the document is not there from that valid time on.

- In a fragment store the tombstone is one fragment of type `DELETED` with the empty path and no value, at the id
  and the valid time of the tombstone. Both `RxPersistence` implementations write it in `markDeleted` and remove
  what was stored for that time first. `Fragment.deleteMarker()` tells whether a fragment is one.
- `FlattenedDocument.decodeDocument` gives a `FlattenedDocument` with `deleted()` true and no leaves when it meets
  such a fragment.
- `toDocuments` drops a deleted document for `readDocument`, `readDocuments`, `findDocument` and
  `readSourceDocuments`. For `readDocumentVersions` it keeps it, and the tombstone comes out as a `JsonDocument`
  whose tree is null, as `readAllDocumentVersions` gives it. An empty document, `{}`, is a version of its own and
  is not a tombstone.
- A tombstone is valid like any version: until the valid time of the next version. A write at the valid time of
  the tombstone replaces it. `deleteDocument` at the valid time of the tombstone removes it, and the version before
  it is valid again.
- A tombstone may be written for a document that has no version yet.

`JsonDocument.deleted()` is true when the tree is null. `readDocumentVersions` and `readAllDocumentVersions` give
such a document, in the bridge and in the Neo4j provider (`Neo4jPersistence.versionOf`). The timeline of a
document over REST shows it as `"deleted": true` (`ManagedResourceHandler`), and the rebuild of the search index
reads `deleted()` to send a tombstone as a delete (`IndexRebuild`). Every other read leaves a tombstone out. The
application also checks `deleted()` after some of those reads (`ManagedResourceHandler`,
`ReferenceResourceHandler`); with the three providers that check is never true.

What a user sees of a tombstone through REST, its timeline and the reads around it, is in
[A delete in time](../user/concepts.md#a-delete-in-time).

`PersistenceDeletePolicy` has three values: `FAIL_IF_INCOMING_LINKS`, `DELETE_INCOMING_LINKS` and
`CASCADE_DELETE_ALL_INCOMING_LINKS_AND_NODES`. `markDocumentDeleted`, `deleteDocument` and
`deleteAllDocumentVersions` take one; `deleteAllEntities` does not.

Not finished: no provider reads the policy. The application always gives `FAIL_IF_INCOMING_LINKS`, and a document
that other documents link to is marked as deleted all the same. The links to it stay in the other documents as
texts and are dangling references from the valid time of the tombstone.

## Transactions and their factory

Every call of both interfaces takes a `Transaction`. A provider makes it in `createTransaction(readOnly)` and
casts it back to its own class when it is used, so a transaction works only with the provider that made it.
`readOnly` is `true` when the work only reads. The memory provider takes its read lock for it and its write lock
otherwise (`MemoryTransactionFactory`), and a read transaction of it refuses to write. The Neo4j provider opens its
session with the access mode `READ` or `WRITE` (`Neo4jTransactionFactory`). The PostgreSQL provider rolls a write
transaction back at its commit when a statement in it failed, and commits a read transaction as it is
(`PostgresTransaction`).

`Transaction` has two methods, each giving a `CompletableFuture<TransactionStatistics>`:

- `commit()` keeps what was written.
- `cancel()` undoes it.

`Transaction` is `AutoCloseable`. The default `close()` calls `commit().join()`. When the commit fails it calls
`cancel().join()`, and the failure of the commit is thrown on.

How the application ends its transactions:

- A write (`PersistenceCreateOrOverwriteSagaAdapter`, `PersistenceDeleteSagaAdapter`) runs in a transaction of its
  own that commits when the write completed and is cancelled when it failed (`WriteTransaction` in
  `linked-data-store-core`). So a write that fails leaves nothing in the store.
- A read opens a read-only transaction and ends it with `close()`, so a read ends with a commit. A read that is
  composed of several reads of the store runs on a thread of the store (`StoreReads`), which opens and closes its
  transaction; the memory provider holds a lock of the thread that opened a transaction. The readiness check
  (`/health/ready`) reads one document of an entity type in such a transaction.

`TransactionFactory` makes the transactions of a provider: `createTransaction(readOnly)` and `close()`, which
releases the pools and connections of the provider. `runAsyncInIsolatedTransaction(work, readOnly)` runs a
function in a new transaction on another thread and closes the transaction after it. Only the memory provider
calls it. `RxPersistence.transactionFactory()` gives the factory; `RxJsonPersistence` does not.

`TransactionStatistics` is a map of counters by name (`add`, `map`). The providers return one from `commit` and
`cancel`. No code of LDS adds a counter or reads one.

Not finished: the invariant of the repository is that a transaction commits only when asked and rolls back otherwise.
`Transaction.close()` commits. A block that ends with an exception therefore commits what it wrote before the exception.
`PostgresTransaction`, `Neo4jTransaction` and `MemoryTransaction` do not override `close()`. Seen with the memory
provider: a document written in a `try`-with-resources block that then throws is read afterwards; a document
written in a transaction that is ended with `cancel()` is not. The writes of the application do not end with
`close()` (`WriteTransaction`); its reads, and the tests, do.

## How a provider is found

A provider has one class that implements `PersistenceInitializer`:

```java
public interface PersistenceInitializer {
    String persistenceProviderId();
    Set<String> configurationKeys();
    RxJsonPersistence initialize(String defaultNamespace, Map<String, String> configuration,
                                 Set<String> managedDomains);
}
```

The class carries the annotation `@ProviderName` with the same name that `persistenceProviderId()` returns: `mem`,
`postgres`, `neo4j`. It is registered as a service of `PersistenceInitializer` in two places: `provides ... with`
in the `module-info.java` of the provider and the file
`META-INF/services/io.descoped.lds.api.persistence.PersistenceInitializer`. `linked-data-store-core` declares
`uses` for the interface.

`PersistenceConfigurator.configurePersistence` in `linked-data-store-core` does the finding, once, at start:

1. It reads the key `persistence.provider`. When the key is missing or blank, the start stops with
   `IllegalStateException`: `persistence.provider is not set: name the persistence provider, such as mem, postgres
   or neo4j`.
2. It loads the services of `PersistenceInitializer` (`ServiceLoader`) and keeps those whose `@ProviderName` is the
   value of the key. The annotation is read from the class, so no provider is created to be asked for its name. A
   registered class without the annotation is passed over.
3. None left: `IllegalStateException` with `No persistence providers found for providerId: <value>`. More than
   one: `More than one persistence provider found for providerId: <value>`.
4. It creates the initializer and checks that `persistenceProviderId()` is the same name.
5. It asks for `configurationKeys()`. A key that the configuration does not have stops the start:
   `IllegalArgumentException` with `Configuration missing for: [<keys>]`.
6. It calls `initialize` with the value of `namespace.default`, a map of exactly those keys and their values, and
   the names of the entity types (`Specification.getManagedDomains()`).
7. When `initialize` throws an `IllegalArgumentException` or a `ProviderException`, a fault of the configuration
   that no later attempt mends (a value that is not a number, a fragment capacity of 0), the start stops at once.
   Any other `RuntimeException` (an engine that is not up yet): it waits a random time from half a second to a
   second and a half, never past the end of the wait, and tries again, until
   `persistence.initialization.max-wait-seconds` have passed (`StartAttempts.until`; see
   [Trying again at start](core-application.md#trying-again-at-start)). Then the exception stops the start. Only
   step 7 is tried again: a fault of the steps before it stops the start at once.

A provider gets only the keys it names in `configurationKeys()`.

Of the three providers, none reads `defaultNamespace` (the namespace comes with every call), and only Neo4j reads
`managedDomains`.

To add a provider: implement `RxPersistence` and return `new RxJsonPersistenceBridge(yours, capacity)`, or
implement `RxJsonPersistence`; write the initializer with `@ProviderName`; register it in both places; extend
`PersistenceIntegrationTest` (see [the shared suite](persistence-tck.md)).

## The specification

`Specification` is the model as a provider is given it:

- `getRootElement()`: the root of a tree of `SpecificationElement`.
- `getManagedDomains()`: the names of the entity types.

A `SpecificationElement` has:

| Method | Meaning |
|---|---|
| `getName()` | The name of the entity type or the field. |
| `getDescription()` | The text that describes it in the model. |
| `getParent()` | The element above it; null for the root. |
| `getSpecificationElementType()` | `ROOT` for the root, `MANAGED` for an entity type, `REF` for a field that holds links, `EMBEDDED` for every other field. The element of `getItems()` is said below. |
| `getJsonTypes()` | The JSON types of the element. This module asks only whether `array` is among them. |
| `getRefTypes()` | For a `REF` element: the entity types the field may link to. |
| `getFormat()` | The format of a text as the JSON Schema of the model gives it (`date-time`, `date`, `time`, ...), or null. The search index of core reads it to leave dates and times out of its texts; no provider reads it. |
| `getProperties()` | The elements below it, by name. For the root: the entity types, and in the specification that the application builds also the other types of the model, as `EMBEDDED`. |
| `getItems()` | For an array: the element that describes what the array holds. |
| `getRequired()`, `isRequired()` | The names of the required fields below it; whether this element is one of the required fields of its parent. |
| `getValidators()` | A list of `SpecificationValidator`, an interface without methods that nothing implements. |

The application builds the specification from the model (`JsonSchemaBasedSpecification` and
`SpecificationElementBuilder` in `linked-data-store-core`). Seen in the specification it builds from the example
model (`schemas/schema.graphql`):

- The element that `getItems()` gives has no type: `getSpecificationElementType()` is null. Its name is the name
  of the type of the elements (`Text` for `Company.about`), or the empty text (for `Person.friends`).
- A field that holds links to many documents (`Person.friends`) is a `REF` element with the JSON type `array`.
  The element of its items is not a `REF`.
- A field whose type is another type of the model and not an array (`Person.address`) has no properties. The
  type is an element of its own below the root (`Address`, `EMBEDDED`). The items of an array of such a type
  (`Company.about`) do have the properties of the type.
- `getValidators()` is an empty list for every element.

`SpecificationTraversal.depthFirstPreOrderFullTraversal(element, visit)` visits an element and then, for each of
its properties, that property and what is below it. The visitor gets the ancestors and the element. It follows
`getProperties()` only, not `getItems()`.

`JsonNavigationPath` connects paths and elements:

- `from(SpecificationElement)` is the path from the entity type down to the element. An element whose parent is
  an array adds `[]` instead of its name.
- `toSpecificationElement(specification, entity)` walks the other way: from the element of the entity type along
  the path. At an array it takes `getItems()`. At a name the specification does not have it stops and gives the
  last element it found. With the example model and the entity type `Person`: `$.friends` gives the element
  `friends`, `$.friends[]` the element of its items, `$.nope` the element of `Person`, and `$.address.city` the
  element `address`, because `address` has no properties there.

The bridge does not read the specification it is given: a write and `deleteAllEntities` pass it by, and the
store deletes what it holds of the entity type. The model tells a provider one thing: which fields are links. The
Neo4j provider reads that.

## JsonNavigationPath, JsonDocument, JsonTools

`JsonNavigationPath` is a path as the application gives it to a provider: an array of parts, the first `$`, then
field names, and `[]` for the elements of an array. `from("$.name[].first")` parses the text form into the parts
`$`, `name`, `[]`, `first`, and `serialize()` writes it back. A name is written with its escapes, as a provider
stores the path (`FieldName`), and read without them: `from("$", "p.q").serialize()` is `$.p\.q`, and
`from("$.p\.q")` has the parts `$`, `p.q`. `popBack()` is the path without its last part and
`back()` the last part. A part with a place, `[3]`, is parsed and written back too, but `traverseField` does not
know it: it visits nothing for such a path.

`JsonDocument.traverseField(path, callback)` visits what the document holds at a path. `[]` visits every element
of an array, so the callback may be called many times; it gets the node and the path with the place of each
element (`$.name[1].first`), each name written with its escapes. Where the document does not have the path,
nothing is visited.

`JsonTools.mapper` is the one `ObjectMapper` (Jackson 3) of this module. `JsonTools.text(node)` is the text of a
node, or null when the node holds anything else. Use it where a text is taken out of a node that may be of another
kind, because Jackson 3 throws when a text is asked of such a node.

An element of a path that holds a square bracket without being an array element is refused with an
`IllegalArgumentException`: `from("$", "x[1]")` and `from("$", "a]")` give "json-path element at index 1 contain
square bracket symbol without being formatted as a proper array element".

Not finished: `JsonNavigationPath` does not refuse every malformed path. `from("$.x[aw]")` gives the path `$.x`.
`from("$name.x")` is accepted, because the first part only has to start with `$`.

## Rules to keep

The rules of the project hold here as everywhere, among them the order of ids, one set of limits, no spliced
identifiers, versions as UTC instants, transactions that commit only when asked and JPMS: see
[the invariants](architecture.md#the-invariants). These are particular to this module:

- **Streaming.**
  A read gives a `Flowable`, a reactive stream whose source is asked for more as the reader asks
  (backpressure). Do not replace a stream by a call that returns a complete list, and do not add a blocking call
  to an interface. `groupByOrdered` and `toDocuments` are the mechanism that gives documents one at a time; keep
  it when changing the bridge.

- **One contract.**
  Every provider answers the same. What a method promises is what `PersistenceIntegrationTest` checks, against the
  real engine. A change of a promise is a change of the suite and of every provider.

- **The store keeps what it is given.**
  A provider does not validate and does not drop anything. Whether a document may hold a field or a value is for
  the validation before a write to say.

- **Order.** A provider gives the documents of a read in the order of its range, forward or backward, and the
  fragments of one document version next to each other, by path and offset. Otherwise a read through
  `groupByOrdered` may not end (see [toDocuments and
  RxGroupByTools.groupByOrdered](#todocuments-and-rxgroupbytoolsgroupbyordered)). The bridge never sorts; do not
  add a sort. Paths are ordered by `PathComparator`, which keeps array elements in the order of their places.

- **JSON.**
  Jackson 3, as a tree. No classes are bound.

- **Lint and Javadoc.**
  The rule of the repository is `-Xlint:all -Werror` and doclint `all`. This module overrides both in its
  `pom.xml`: the lint categories `requires-automatic`, `exports`, `serial`, `missing-explicit-ctor`, `rawtypes` and
  `deprecation` are off, and doclint is `all,-missing`. The overrides are removed, not widened, when the module is
  revised.

## Configuration

The module reads no configuration. Two values reach it from outside:

- The fragment capacity is the second argument of `RxJsonPersistenceBridge`. The memory provider takes it from
  the key `persistence.fragment.capacity` (8192 in the defaults of the server). The PostgreSQL provider gives
  `Integer.MAX_VALUE`, so it never cuts a value. What a capacity of a few bytes does is said under
  `Not finished:` in [From a tree to leaves](#from-a-tree-to-leaves).
- The keys a provider needs are the ones it names in `PersistenceInitializer.configurationKeys()`.

The keys that select and start a provider are read by `PersistenceConfigurator` in `linked-data-store-core`:

| Key | Default of core | Default of the server |
|---|---|---|
| `persistence.provider` | blank, so the start stops (step 1 of [How a provider is found](#how-a-provider-is-found)) | `mem` |
| `persistence.initialization.max-wait-seconds` | `0`, one attempt | `60` |
| `namespace.default` | `ns` | `ns` (core's) |

## Tests

The tests are in `src/test/java` of the module, in the packages of the classes they test. They need no container.

| Class | Kind | What it holds |
|---|---|---|
| `FlattenedDocumentToJsonTest` | JUnit | A document is the same after it is taken apart and put together: 16 documents of every shape, leaves in any order, leaves that only say object or array, gaps in arrays, numbers, a deleted leaf, names that hold the syntax of a path, a character after an escape. |
| `FieldNameTest` | JUnit | A name without the syntax of a path is written as it is, the syntax is escaped, and a step is read back as the name it was written from. |
| `FlattenedDocumentDecodeTest` | JUnit | A document made of its fragments: a tombstone among them makes the document a deleted one; a path without fragments, a fragment without a type and bytes that are not UTF-8 are errors. |
| `JsonDocumentTest` | JUnit | What `traverseField` visits, and what it does not visit. |
| `FragmentOrderTest` | JUnit | The order and the equality of fragments, and the fragments that end a stream. |
| `IdOrderTest` | JUnit | The order of code points and of UTF-8 bytes, where Java's order differs, `IdOrder.key`, and a text with an unpaired surrogate. |
| `LimitsTest` | JUnit | The length in UTF-8, a path of the longest length and one byte longer, what an array adds, an escape counted as the path is stored, 32 and 33 arrays. |
| `RxGroupByToolsTest` | JUnit | A read cancelled while a group waits for its next item reports nothing to RxJava's error handler, and a group whose source fails ends with that failure, once. |
| `RxJsonPersistenceBridgeLinkTest` | JUnit | `readTargetDocuments` and `readSourceDocuments` over a store made in the test. |
| `PathComparatorTest` | TestNG | The order of paths: places as numbers, arrays in arrays, names of digits. |
| `FlattenedDocumentTest`, `FlattenedDocumentLeafNodeTest` | TestNG | A leaf as one or several fragments, and `decodeDocument`. |
| `FragmentTest` | TestNG | `computeIndexUnawarePath`. |
| `JsonNavigationPathTest` | TestNG | Parsing and writing a path, a dot in a name escaped, and the malformed paths that are refused. |
| `JsonToolsTest` | TestNG | Conversions between tree, map and list, and `JsonTools.text`. |
| `RxJsonPersistenceBridgeTest` | TestNG | `doReadDocument` and `doReadDocuments` with a range, from fragments made in the test. |

New and revised tests are JUnit 6 with AssertJ; the others are TestNG 7. Both run in one build on the JUnit
Platform, on the class path.

`Range` has no test of its own. Besides `RxJsonPersistenceBridgeLinkTest`, the links, find,
versions, tombstones and the delete methods of the bridge are tested through the shared suite,
`PersistenceIntegrationTest` in `linked-data-store-persistence-provider-tck`, which the memory and PostgreSQL providers
run with the bridge in front of their stores. A change of the bridge is therefore checked by building those two
providers as well.

The tests run in the Maven build (`./mvnw`, Surefire). This module and what it needs:

```sh
./mvnw verify -pl linked-data-store-persistence-provider-api -am
```
