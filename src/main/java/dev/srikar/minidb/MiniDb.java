package dev.srikar.minidb;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Durable ordered key/value store backed by a B+ tree index and append-only WAL. */
public final class MiniDb {
    private final BPlusTree index = new BPlusTree(8);
    private final WriteAheadLog wal;

    public MiniDb(Path walPath) throws IOException {
        wal = new WriteAheadLog(walPath);
        for (WriteAheadLog.Entry entry : wal.recover()) index.put(entry.key(), entry.value());
    }

    public synchronized void put(int key, String value) {
        wal.append(key, value); // write-ahead: durable log before the in-memory index changes
        index.put(key, value);
    }

    public synchronized String get(int key) { return index.get(key); }

    public synchronized List<Map.Entry<Integer, String>> scan(int fromInclusive, int toInclusive) {
        return index.range(fromInclusive, toInclusive);
    }

    public synchronized int size() { return index.size(); }
}
