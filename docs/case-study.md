# Engineering case study

MiniDB is an AI-assisted educational systems project. It explores why an ordered index, a durable representation, a query parser and transaction isolation are distinct components.

Demonstrate the original B+ tree, then run the SQL example on a fresh file. Explain the access path before and after CREATE INDEX, the rollback of a pending update, and recovery after restarting. Run make test and make bench. Compare the reported in-memory tree timings with full-image SQL transaction timings only as different workloads. The latter deliberately copies images rather than implementing a production page-level WAL.

Interview preparation: explain separator keys and linked leaves, checksums versus cryptographic integrity, file-force and acknowledgement ambiguity, transaction isolation versus durability, index maintenance on update/delete, why full-image commits amplify writes, and why the design is limited to local single-writer use. Reproduce the tests yourself and discuss the compromises rather than claiming production database experience.
