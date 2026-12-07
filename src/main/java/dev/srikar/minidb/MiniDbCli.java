package dev.srikar.minidb;

import java.nio.file.Path;
import java.util.Scanner;

public final class MiniDbCli {
    private MiniDbCli() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("Usage: minidb <wal-file>");
            System.exit(2);
        }
        MiniDb db = new MiniDb(Path.of(args[0]));
        System.out.println("MiniDB ready. Commands: PUT <int-key> <value>, GET <int-key>, SCAN <from> <to>, EXIT");
        try (Scanner scanner = new Scanner(System.in)) {
            while (scanner.hasNextLine()) {
                String line = scanner.nextLine().trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+", 3);
                try {
                    switch (parts[0].toUpperCase()) {
                        case "PUT" -> {
                            if (parts.length != 3) throw new IllegalArgumentException("usage: PUT <key> <value>");
                            db.put(Integer.parseInt(parts[1]), parts[2]);
                            System.out.println("OK");
                        }
                        case "GET" -> {
                            if (parts.length != 2) throw new IllegalArgumentException("usage: GET <key>");
                            String value = db.get(Integer.parseInt(parts[1]));
                            System.out.println(value == null ? "NOT_FOUND" : value);
                        }
                        case "SCAN" -> {
                            if (parts.length != 3) throw new IllegalArgumentException("usage: SCAN <from> <to>");
                            String[] bounds = parts[1].split(",", -1);
                            int from = Integer.parseInt(bounds[0]);
                            int to = Integer.parseInt(parts[2]);
                            db.scan(from, to).forEach(entry -> System.out.println(entry.getKey() + " = " + entry.getValue()));
                        }
                        case "EXIT" -> { return; }
                        default -> System.out.println("Unknown command");
                    }
                } catch (RuntimeException error) {
                    System.out.println("ERROR: " + error.getMessage());
                }
            }
        }
    }
}
