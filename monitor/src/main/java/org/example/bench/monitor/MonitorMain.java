package org.example.bench.monitor;

/**
 * Starts the monitor server. Usage: {@code MonitorMain --listen <port> [--target <port>]}.
 * The target defaults to 18002, the tested server's port for the default basePort (18000).
 */
public final class MonitorMain {

    private MonitorMain() { }

    public static void main(String[] args) throws Exception {
        int listen = 0;
        int target = 18002;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--listen" -> listen = port(args, ++i, "--listen");
                case "--target" -> target = port(args, ++i, "--target");
                default -> usage("unknown argument " + args[i]);
            }
        }
        if (listen == 0) usage("--listen is required");
        if (listen == target) usage("--listen and --target must differ");

        MonitorServer server = new MonitorServer(listen, target);
        server.start();
        server.startConsoleReport(5);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("monitor stopped after "
                + server.count() + " requests, " + server.errors() + " errors")));
        System.out.println("monitor ready: listening on 127.0.0.1:" + listen + ", forwarding to 127.0.0.1:" + target
                + ", stats on " + MonitorServer.STATS_PATH);
        System.out.println("Set \"Monitor port\" = " + listen + " in the UI (monitorPort in the JSON). Ctrl-C stops it.");
        Thread.currentThread().join();
    }

    private static int port(String[] args, int index, String name) {
        if (index >= args.length) usage(name + " needs a port");
        try {
            int p = Integer.parseInt(args[index]);
            if (p < 1 || p > 65535) usage(name + " must be 1..65535");
            return p;
        } catch (NumberFormatException e) {
            usage(name + " must be a number: " + args[index]);
            return 0;
        }
    }

    private static void usage(String problem) {
        System.err.println(problem);
        System.err.println("Usage: run-monitor.sh --listen <port> [--target <port>]   (target default 18002)");
        System.exit(1);
    }
}
