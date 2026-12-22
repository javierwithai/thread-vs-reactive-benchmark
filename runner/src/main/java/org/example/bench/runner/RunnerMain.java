package org.example.bench.runner;

import org.example.bench.model.Json;
import org.example.bench.model.OutStore;
import org.example.bench.model.RunConfig;
import org.example.bench.model.RunInfo;

import java.nio.file.Path;

/**
 * Command line entry point (also what the UI starts as a child process).
 * Usage: RunnerMain &lt;config.json&gt; [--home &lt;projectRoot&gt;] [--out &lt;outDir&gt;] [--progress &lt;file&gt;]
 */
public final class RunnerMain {

    private RunnerMain() { }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: RunnerMain <config.json> [--home <projectRoot>] [--out <outDir>] [--progress <file>]");
            System.exit(1);
        }
        Path configFile = Path.of(args[0]);
        String homeArg = null;
        String outArg = null;
        String progressArg = null;
        for (int i = 1; i + 1 < args.length; i += 2) {
            if (args[i].equals("--home")) homeArg = args[i + 1];
            if (args[i].equals("--out")) outArg = args[i + 1];
            if (args[i].equals("--progress")) progressArg = args[i + 1];
        }
        try {
            RunConfig config = Json.readConfig(configFile);
            BenchHome home = homeArg != null ? new BenchHome(Path.of(homeArg)) : BenchHome.locate();
            OutStore store = new OutStore(outArg != null ? Path.of(outArg) : home.out());
            RunInfo result = new BenchmarkRunner(home, store)
                    .withProgressFile(progressArg == null ? null : Path.of(progressArg)).execute(config);
            System.out.println("RUN_ID=" + result.id());
            System.out.println("STATUS=" + result.status());
            System.exit(result.status() == RunInfo.Status.CANCELLED ? 130 : 0);
        } catch (RuntimeException e) {
            System.err.println("ERROR: " + e.getMessage());
            System.exit(1);
        }
    }
}
