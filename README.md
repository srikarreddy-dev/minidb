# MiniDB

> This is an AI-assisted portfolio project. Implemented capabilities and planned work are identified separately below.

**An educational embedded database engine built around a B+ tree and a write-ahead log.**

MiniDB is a small Java project for exploring ordered indexes, durable writes, recovery, and range scans. The first milestone intentionally focuses on a compact key/value storage core rather than claiming to implement all of SQL.

> **Status:** Early alpha. The current engine supports integer keys and string values, a linked-leaf B+ tree index, and an append-only WAL. It is a learning/reference implementation, not a production database.

## Features

- B+ tree with configurable minimum degree, internal-node splits, leaf splits, and linked leaves.
- Point lookups and inclusive range scans.
- Write-ahead logging: append and force the log before mutating the in-memory index.
- Checksum validation and recovery that ignores an incomplete or corrupted tail.
- Deterministic tests for splits, updates, ordering, and recovery.
- Java 17+, no runtime dependencies.

## Build and test

```bash
git clone https://github.com/srikarreddy-dev/minidb.git
cd minidb
make test
```

## Run the REPL

```bash
make run
```

Commands:

```text
PUT 42 meaning-of-life
GET 42
SCAN 1 100
EXIT
```

The WAL file is persisted at `build/minidb.wal` by default. Pass a different path when using `MiniDb` directly.

## Write path

```text
PUT(key, value)
      |
      v
Append WAL record + checksum
      |
      v
Force journal to disk
      |
      v
Insert/update B+ tree leaf
```

On startup, valid WAL records are replayed in order. Repeated keys apply last-write-wins semantics.

## Index design

- Internal nodes store separator keys and child pointers.
- Leaf nodes store key/value pairs and a pointer to the next leaf.
- Point lookup descends through separators to one leaf.
- Range scans descend once, then walk the linked leaves in key order.

## Roadmap

- [x] B+ tree point lookup and insertion
- [x] Leaf split and linked-leaf range scans
- [x] Append-only WAL with checksums
- [x] Startup recovery and deterministic tests
- [ ] Page-oriented disk layout and buffer pool
- [ ] SQL tokenizer, parser, and execution plan
- [ ] Table schemas, typed rows, and secondary indexes
- [ ] Transaction boundaries and crash-recovery test matrix
- [ ] MVCC or lock-based concurrency control
- [ ] Benchmark suite against documented workloads

## Limitations

The B+ tree index is rebuilt from the WAL at startup and is held in memory. The current format is a simple append-only operation log, not a page-based storage engine. There is no SQL parser, deletion, transactions, concurrent writers, or compaction yet. Those are explicit future milestones.

## License

MIT. See [LICENSE](LICENSE).
