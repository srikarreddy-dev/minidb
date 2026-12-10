package dev.srikar.minidb;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.CRC32;

/** Offline inspection of the relational frame format without recovery or truncation. */
public final class StorageInspection {
    private StorageInspection() {}
    public record Report(long frames, long committedBytes, long payloadBytes, long trailingBytes) {}
    public record Policy(int schemaVersion, String profileId, int revision,
            long maxTrailingBytes, long minFrames, long maxCommittedBytes) {
        public Policy {
            if (schemaVersion != 1 || profileId == null || !profileId.matches("[A-Za-z0-9_-]{1,64}")
                    || revision < 1 || maxTrailingBytes < 0 || minFrames < 0
                    || maxCommittedBytes < 0) {
                throw new IllegalArgumentException("invalid inspection policy");
            }
        }
    }
    public record Review(Policy policy, Report report, java.util.List<String> findings,
            boolean passed) {}
    public static Review review(Path path, Policy policy) throws IOException {
        var report = inspect(path);
        var findings = new java.util.ArrayList<String>();
        if (report.trailingBytes() > policy.maxTrailingBytes()) findings.add("trailing_bytes");
        if (report.frames() < policy.minFrames()) findings.add("minimum_frames");
        if (report.committedBytes() > policy.maxCommittedBytes()) findings.add("committed_bytes");
        return new Review(policy, report, java.util.List.copyOf(findings), findings.isEmpty());
    }
    public record Evidence(Review review, String sha256) {}
    public static Evidence evidence(Path path, Policy policy) throws IOException {
        var review = review(path, policy);
        var r = review.report();
        return new Evidence(review, evidenceDigest("minidb-inspection-v1", policy.profileId(),
                Integer.toString(policy.revision()), Long.toString(policy.maxTrailingBytes()),
                Long.toString(policy.minFrames()), Long.toString(policy.maxCommittedBytes()),
                Long.toString(r.frames()), Long.toString(r.committedBytes()),
                Long.toString(r.payloadBytes()), Long.toString(r.trailingBytes()),
                Boolean.toString(review.passed()), String.join(",", review.findings())));
    }

    private static String evidenceDigest(String... fields) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            for (String field : fields) {
                byte[] raw = field.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(raw.length).array());
                digest.update(raw);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }

    public static Report inspect(Path path) throws IOException {
        try (var channel = FileChannel.open(path, StandardOpenOption.READ);
                var lock = channel.tryLock(0, Long.MAX_VALUE, true)) {
            if (lock == null) throw new IOException("database is busy");
            long size = channel.size(), offset = 0, frames = 0, payload = 0;
            if (size > 1024L * 1024 * 1024) throw new IOException("inspection size limit");
            int page = PageStore.PAGE_SIZE;
            while (size - offset >= page) {
                ByteBuffer header = read(channel, offset, page);
                int magic = header.getInt(), length = header.getInt();
                long generation = header.getLong();
                int checksum = header.getInt(), headerCrc = header.getInt();
                CRC32 prefix = new CRC32();
                prefix.update(header.array(), 0, 20);
                if (magic != 0x4d444231 || length < 1 || length > PageStore.MAX_IMAGE
                        || generation != frames + 1 || (int) prefix.getValue() != headerCrc) {
                    throw new IOException("invalid frame header at " + offset);
                }
                long frame = page + ((length + (long) page - 1) / page) * page;
                if (size - offset < frame) break;
                CRC32 crc = new CRC32();
                for (int i = 0; i < length; i += page) {
                    crc.update(read(channel, offset + page + i, Math.min(page, length - i)).array());
                }
                if ((int) crc.getValue() != checksum) throw new IOException("image checksum mismatch");
                frames++;
                payload += length;
                offset += frame;
            }
            return new Report(frames, offset, payload, size - offset);
        }
    }
    private static ByteBuffer read(FileChannel channel, long offset, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer, offset + buffer.position()) <= 0) {
                throw new IOException("short read");
            }
        }
        return buffer.flip();
    }
}
