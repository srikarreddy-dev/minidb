# MiniDB

[Product guide and edition roadmap](docs/product-guide.md) — usage, limits and planned commercial tiers.

[![CI](https://github.com/srikarreddy-dev/minidb/actions/workflows/ci.yml/badge.svg)](https://github.com/srikarreddy-dev/minidb/actions/workflows/ci.yml)

**An educational Java database engine: B+ tree indexing, fixed-size page snapshots, a typed SQL subset and transactional recovery.**

AI-assisted portfolio project. Version 1.0.0 is the first stable educational scope, not a production database or SQL standard implementation.

## Quick start

Java 17+, Make, no runtime dependencies.

    make test
    make sql

Use a new file for the included SQL example:

    java -cp build/classes dev.srikar.minidb.SqlCli build/inventory.db < examples/inventory.sql

The SQL CLI accepts one statement per line; exit with EXIT or EOF. Errors produce a nonzero exit status. The original ordered key/value demo is retained with make run and uses a different file format.

## SQL example

    CREATE TABLE inventory (id INT PRIMARY KEY, label TEXT, qty INT);
    BEGIN;
    INSERT INTO inventory VALUES (1, 'keyboard', 4);
    INSERT INTO inventory VALUES (2, 'mouse', 8);
    COMMIT;
    CREATE INDEX by_label ON inventory (label);
    EXPLAIN SELECT * FROM inventory WHERE label = 'keyboard';
    SELECT id, qty FROM inventory WHERE label = 'keyboard';

Supported: CREATE TABLE, CREATE INDEX, INSERT, SELECT with projection, equality WHERE, EXPLAIN SELECT, UPDATE of non-primary columns, DELETE, BEGIN, COMMIT, ROLLBACK. INT and TEXT only; first column is an integer primary key; no NULL. SELECT rows are in primary-key order. Index names in CREATE INDEX are syntactic labels; indexes are identified by table/column.

## Architecture

- Original linked-leaf in-memory B+ tree and legacy append-only PUT WAL.
- New relational engine uses separate 4 KiB header/data-page frames containing full committed catalog images, CRC32 checks and a bounded read-page LRU cache.
- Typed in-memory rows, TreeMap primary lookup and hash-based secondary equality indexes reconstructed during recovery.
- SQL lexer/parser completes validation before execution. EXPLAIN reports the selected access path.
- Single-writer transactions; other sessions see last committed state per statement. Auto-commit statements use copied state; explicit transactions publish one durable image on commit.
- File lock prevents concurrent opens of the relational store. Incomplete trailing frames are truncated during recovery; complete checksum failures fail closed.
- Reference-model tests, real subprocess halt/reopen, partial-frame recovery, query plan, rollback, isolation and cache tests.

## Benchmark

    make bench

The benchmark checks B+ tree results against a Java TreeMap, times a bounded synthetic relational transaction and 100 indexed queries, verifies reopen and reports file bytes and environment. CI runs the benchmark on Java 17 and 21 and uploads JSON evidence. Synthetic observations are not production performance guarantees.

See [architecture and limits](docs/architecture.md), [case study](docs/case-study.md) and [changelog](CHANGELOG.md).

## Limitations

Whole-image commits grow the file and copy the catalog, with a 16 MiB image limit. The page cache is for reads/recovery, not a dirty-page buffer manager. No disk-resident B+ tree, compaction, joins, ranges in SQL WHERE, multi-writer/MVCC, distributed transactions, encryption or full power-loss guarantee. The legacy WAL is an educational single-user implementation and does not share the relational format or locking guarantees. A complete frame may be recovered even if its caller did not receive an acknowledgement.

MIT license.
