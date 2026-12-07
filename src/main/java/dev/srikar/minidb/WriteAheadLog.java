package dev.srikar.minidb;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.CRC32;

/** Append-only WAL for PUT operations; recovery ignores an incomplete/corrupt tail. */
public final class WriteAheadLog {
    public record Entry(int key, String value) { }
    private final Path path;

    public WriteAheadLog(Path path) throws IOException {
        this.path = path.toAbsolutePath();
        if (this.path.getParent() != null) Files.createDirectories(this.path.getParent());
        if (!Files.exists(this.path)) Files.createFile(this.path);
    }

    public synchronized void append(int key, String value) {
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
        String body = key + "|" + encoded;
        String line = body + "|" + checksum(body) + "\n";
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
            var buffer = StandardCharsets.UTF_8.encode(line);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        } catch (IOException error) {
            throw new IllegalStateException("could not append WAL record", error);
        }
    }

    public List<Entry> recover() throws IOException {
        List<Entry> entries = new ArrayList<>();
        byte[] bytes = Files.readAllBytes(path);
        int cursor = 0;
        int validEnd = 0;
        while (cursor < bytes.length) {
            int newline = cursor;
            while (newline < bytes.length && bytes[newline] != '\n') newline++;
            if (newline == bytes.length) break; // incomplete final record
            String line = new String(bytes, cursor, newline - cursor, StandardCharsets.UTF_8);
            if (!line.isBlank()) {
                int last = line.lastIndexOf('|');
                if (last < 0) break;
                String body = line.substring(0, last);
                if (!checksum(body).equals(line.substring(last + 1))) break;
                String[] fields = body.split("\\|", -1);
                if (fields.length != 2) break;
                try {
                    int key = Integer.parseInt(fields[0]);
                    String value = new String(Base64.getUrlDecoder().decode(fields[1]), StandardCharsets.UTF_8);
                    entries.add(new Entry(key, value));
                } catch (RuntimeException malformed) {
                    break;
                }
            }
            validEnd = newline + 1;
            cursor = newline + 1;
        }
        if (validEnd < bytes.length) {
            try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
                channel.truncate(validEnd);
                channel.force(true);
            }
        }
        return entries;
    }

    private static String checksum(String value) {
        CRC32 crc = new CRC32();
        crc.update(value.getBytes(StandardCharsets.UTF_8));
        return Long.toHexString(crc.getValue());
    }
}
