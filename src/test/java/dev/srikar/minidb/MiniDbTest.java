package dev.srikar.minidb;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

public final class MiniDbTest {
    private static int passed;
    public static void main(String[] args) throws Exception {
        testBPlusTreeSplitAndRange();
        testBPlusTreeUpdates();
        testWalRecoveryAndOverwrite();
        testWalIgnoresCorruptTail();
        System.out.println("PASS: " + passed + " MiniDB tests");
    }

    private static void testBPlusTreeSplitAndRange() {
        BPlusTree tree = new BPlusTree(2);
        Random random = new Random(7);
        for (int i = 0; i < 500; i++) {
            int key = random.nextInt(1000);
            tree.put(key, "v" + key);
        }
        for (int key = 0; key < 1000; key++) {
            if (tree.get(key) != null) check(tree.get(key).equals("v" + key), "key lookup should preserve value");
        }
        var range = tree.range(100, 200);
        int previous = 99;
        for (var entry : range) {
            check(entry.getKey() > previous, "range results should be sorted");
            check(entry.getKey() >= 100 && entry.getKey() <= 200, "range should respect inclusive bounds");
            previous = entry.getKey();
        }
    }

    private static void testBPlusTreeUpdates() {
        BPlusTree tree = new BPlusTree(2);
        tree.put(5, "first");
        tree.put(5, "second");
        check(tree.size() == 1, "updating a key must not increase size");
        check("second".equals(tree.get(5)), "latest value should win");
    }

    private static void testWalRecoveryAndOverwrite() throws Exception {
        Path file = Files.createTempFile("minidb", ".wal");
        try {
            MiniDb db = new MiniDb(file);
            db.put(10, "ten");
            db.put(2, "two|with delimiter");
            db.put(10, "TEN");
            MiniDb recovered = new MiniDb(file);
            check("TEN".equals(recovered.get(10)), "recovery should apply latest value");
            check("two|with delimiter".equals(recovered.get(2)), "WAL should preserve arbitrary text");
            check(recovered.size() == 2, "recovered index should contain unique keys");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void testWalIgnoresCorruptTail() throws Exception {
        Path file = Files.createTempFile("minidb-corrupt", ".wal");
        try {
            MiniDb db = new MiniDb(file);
            db.put(1, "one");
            Files.writeString(file, "2|dHdv|bad-checksum\n", java.nio.file.StandardOpenOption.APPEND);
            MiniDb recovered = new MiniDb(file);
            check("one".equals(recovered.get(1)), "valid records before a corrupt tail should recover");
            check(recovered.get(2) == null, "corrupt tail should not be applied");
            recovered.put(2, "two");
            MiniDb afterAppend = new MiniDb(file);
            check("two".equals(afterAppend.get(2)), "recovery should truncate a bad tail before accepting new writes");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        passed++;
    }
}
