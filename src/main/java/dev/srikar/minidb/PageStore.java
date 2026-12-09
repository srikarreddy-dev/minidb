package dev.srikar.minidb;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;

/** Append-only committed images. Each frame has a header page and padded data pages. */
public final class PageStore implements AutoCloseable {
    public static final int PAGE_SIZE = 4096;
    public static final int MAX_IMAGE = 16 * 1024 * 1024;
    private static final int MAGIC = 0x4d444231;
    private final FileChannel channel;
    private final FileLock lock;
    private final Map<Long, byte[]> cache;
    private long end, generation, hits, misses;
    private byte[] latest = new byte[0];
    private boolean failed;

    public PageStore(Path file, int cachePages) throws IOException {
        if (cachePages < 1 || cachePages > 4096) throw new IllegalArgumentException("cache pages: 1..4096");
        Path path = file.toAbsolutePath();
        Files.createDirectories(path.getParent());
        channel = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        FileLock acquired = null;
        try {
            acquired = channel.tryLock();
            if (acquired == null) throw new IOException("database already open");
            lock = acquired;
            cache = new LinkedHashMap<>(16, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<Long, byte[]> entry) {
                    return size() > cachePages;
                }
            };
            recover();
        } catch (IOException | RuntimeException error) {
            try { channel.close(); } catch (IOException closeError) { error.addSuppressed(closeError); }
            throw error;
        }
    }
    private byte[] page(long offset) throws IOException {
        byte[] data = cache.get(offset);
        if (data != null) { hits++; return data; }
        misses++;
        ByteBuffer buffer = ByteBuffer.allocate(PAGE_SIZE);
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, offset + buffer.position());
            if (read < 0) throw new IOException("short page");
        }
        data = buffer.array();
        cache.put(offset, data);
        return data;
    }
    private static long frameBytes(int length) {
        return PAGE_SIZE + ((length + (long) PAGE_SIZE - 1) / PAGE_SIZE) * PAGE_SIZE;
    }
    private static int crc(byte[] data) {
        CRC32 crc = new CRC32(); crc.update(data); return (int) crc.getValue();
    }
    private void recover() throws IOException {
        long size = channel.size();
        while (size - end >= PAGE_SIZE) {
            ByteBuffer header = ByteBuffer.wrap(page(end));
            if (header.getInt() != MAGIC) throw new IOException("invalid page frame magic at " + end);
            int length = header.getInt();
            long nextGeneration = header.getLong();
            int checksum = header.getInt();
            int headerChecksum = header.getInt();
            byte[] prefix = java.util.Arrays.copyOf(header.array(), 20);
            if (headerChecksum != crc(prefix) || length < 1 || length > MAX_IMAGE
                    || nextGeneration != generation + 1) throw new IOException("invalid frame header");
            long frame = frameBytes(length);
            if (size - end < frame) break;
            byte[] image = new byte[length];
            for (int i = 0; i < length; i += PAGE_SIZE) {
                System.arraycopy(page(end + PAGE_SIZE + i), 0, image, i, Math.min(PAGE_SIZE, length - i));
            }
            if (crc(image) != checksum) throw new IOException("committed image checksum mismatch");
            latest = image; generation = nextGeneration; end += frame;
        }
        if (end != size) { channel.truncate(end); channel.force(true); cache.clear(); }
    }
    private void write(ByteBuffer buffer, long offset) throws IOException {
        while (buffer.hasRemaining()) channel.write(buffer, offset + buffer.position());
    }
    public synchronized void commit(byte[] source) throws IOException {
        if (failed || !channel.isOpen()) throw new IOException("store unavailable; reopen after write failure");
        if (source.length < 1 || source.length > MAX_IMAGE) throw new IllegalArgumentException("image size out of range");
        byte[] image = source.clone();
        ByteBuffer header = ByteBuffer.allocate(PAGE_SIZE);
        header.putInt(MAGIC).putInt(image.length).putLong(generation + 1).putInt(crc(image));
        header.putInt(crc(java.util.Arrays.copyOf(header.array(), 20)));
        header.position(0);
        try {
            write(header, end);
            for (int i = 0; i < image.length; i += PAGE_SIZE) {
                ByteBuffer payload = ByteBuffer.allocate(PAGE_SIZE);
                payload.put(image, i, Math.min(PAGE_SIZE, image.length - i)); payload.position(0);
                write(payload, end + PAGE_SIZE + i);
            }
            channel.force(true);
        } catch (IOException error) { failed = true; throw error; }
        end += frameBytes(image.length); generation++; latest = image;
    }
    public synchronized byte[] latest() { return latest.clone(); }
    public synchronized long generation() { return generation; }
    public synchronized long cacheHits() { return hits; }
    public synchronized long cacheMisses() { return misses; }
    /** Read the latest committed image from disk through the bounded page cache. */
    public synchronized byte[] readLatest() throws IOException {
        if (generation == 0) return new byte[0];
        byte[] image = new byte[latest.length];
        long start = end - frameBytes(image.length);
        for (int i = 0; i < image.length; i += PAGE_SIZE)
            System.arraycopy(page(start + PAGE_SIZE + i), 0, image, i, Math.min(PAGE_SIZE, image.length - i));
        if (crc(image) != crc(latest)) throw new IOException("image changed");
        return image;
    }
    @Override public synchronized void close() throws IOException {
        try { if (lock.isValid()) lock.release(); } finally { channel.close(); }
    }
}
