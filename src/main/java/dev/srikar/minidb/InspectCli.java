package dev.srikar.minidb;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/** Read-only JSON page-frame inspector for closed relational databases. */
public final class InspectCli {
    private InspectCli() {}
    public static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length < 1 || args.length > 2
                || (args.length == 2 && !args[1].equals("--require-clean"))) {
            err.println("usage: InspectCli DATABASE [--require-clean]");
            return 2;
        }
        try {
            var report = StorageInspection.inspect(Path.of(args[0]));
            out.println("{\"schema_version\":1,\"frames\":" + report.frames()
                    + ",\"committed_bytes\":" + report.committedBytes()
                    + ",\"payload_bytes\":" + report.payloadBytes()
                    + ",\"trailing_bytes\":" + report.trailingBytes() + "}");
            return args.length == 2 && report.trailingBytes() != 0 ? 3 : 0;
        } catch (IOException | OverlappingFileLockException | InvalidPathException error) {
            err.println("inspection failed: " + error.getClass().getSimpleName());
            return 2;
        }
    }
    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }
}
