package org.example.bench.runner;

import org.example.bench.model.Environment;
import org.example.bench.model.RunConfig;
import org.example.bench.model.ServerConfig;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Checks that a run can start, without starting any benchmark process: configuration, free ports, memory, open
 * files and (when used) the monitor server. Used by the runner before it starts and by "Create plan".
 * Binds ports only for an instant and releases them at once.
 */
public final class Preflight {

    public record Result(List<String> errors, List<String> warnings) { }

    private Preflight() { }

    public static Result check(RunConfig config) {
        List<String> errors = new ArrayList<>(config.validate());
        List<String> warnings = new ArrayList<>();
        if (!errors.isEmpty()) return new Result(errors, warnings);

        for (int port : List.of(config.mockPort(), config.serverPort(), config.statsPort(), config.mockCountPort())) {
            try (ServerSocket ignored = new ServerSocket(port, 1, InetAddress.getLoopbackAddress())) {
                // free
            } catch (IOException e) {
                errors.add("port " + port + " is already in use" + portOwner(port)
                        + ". A JVM from an earlier or cancelled run is probably still running. Stop it (kill the"
                        + " process shown) or change basePort in the configuration.");
            }
        }

        long machineMb = Environment.detect(-1).memoryMb();
        long serverMb = ServerConfig.toMb(config.server().heap());
        long mockMb = ServerConfig.toMb(config.server().mockHeap());
        if (machineMb > 0 && serverMb + mockMb > machineMb * 0.6) {
            warnings.add("server heap (" + config.server().heap() + ") + mock heap (" + config.server().mockHeap()
                    + ") = " + (serverMb + mockMb) + " MB is more than 60% of the machine memory (" + machineMb
                    + " MB); the OS may kill a JVM or start swapping. Lower server.heap / server.mockHeap.");
        }

        long pending = worstCasePending(config);
        long limit = openFilesLimit();
        if (limit > 0 && pending + 500 > limit) {
            warnings.add("if the server stops answering, about " + pending + " requests can be pending in the runner, but the open"
                    + " files limit (ulimit -n) is " + limit + ": the runner would report tool errors (INVALID). Run 'ulimit -n 65536'"
                    + " before starting, or lower the rate or the connection limits.");
        }
        long ports = localPortCount();
        if (pending > ports * 0.8) {
            warnings.add("if the server stops answering, about " + pending + " requests can be pending, close to the " + ports
                    + " local ports of this machine; the runner would report tool errors (INVALID).");
        }
        long runnerMb = ServerConfig.toMb(config.server().runnerHeap());
        if (pending * 8 / 1024 > runnerMb / 2) {
            warnings.add("about " + pending + " pending requests need roughly " + pending * 8 / 1024 + " MB; raise Runner heap (now "
                    + config.server().runnerHeap() + ").");
        }

        if (config.monitorEnabled()) {
            MonitorClient.Snapshot s = new MonitorClient(config.monitorPort()).snapshot();
            if (s == null) {
                errors.add("the monitor server does not answer on port " + config.monitorPort()
                        + ". Start it first: ./run-monitor.sh --listen " + config.monitorPort()
                        + " --target " + config.serverPort() + " (or clear the Monitor port field).");
            } else if (s.targetPort() != config.serverPort()) {
                errors.add("the monitor on port " + config.monitorPort() + " forwards to port " + s.targetPort()
                        + " but this run's server uses port " + config.serverPort()
                        + ". Restart it with --target " + config.serverPort() + " (or change basePort).");
            }
            warnings.add("verification run: the monitor server is in the request path, so latency and CPU are not"
                    + " comparable with runs without it");
        }
        return new Result(errors, warnings);
    }

    /**
     * Requests the runner may hold at once when the server stops answering: those the server takes (connection limit
     * plus backlog) and those still trying to connect (rate x connect timeout), never more than rate x request timeout.
     */
    static long worstCasePending(RunConfig config) {
        long rate = config.maxRate();
        var s = config.server();
        long bounded = (long) s.tomcatMaxConnections() + s.tomcatAcceptCount() + rate * s.connectTimeoutMs() / 1000;
        return Math.min(rate * s.requestTimeoutMs() / 1000, bounded);
    }

    /** Number of local (ephemeral) ports; macOS default 49152..65535. */
    static long localPortCount() {
        try {
            Process p = new ProcessBuilder("sysctl", "-n", "net.inet.ip.portrange.first", "net.inet.ip.portrange.last")
                    .redirectErrorStream(true).start();
            String[] v = new String(p.getInputStream().readAllBytes()).trim().split("\\s+");
            p.waitFor();
            return Long.parseLong(v[1]) - Long.parseLong(v[0]) + 1;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return 16_384;
        }
    }

    public static long openFilesLimit() {
        try {
            Process p = new ProcessBuilder("sh", "-c", "ulimit -n").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes()).trim();
            p.waitFor();
            return out.equals("unlimited") ? Long.MAX_VALUE : Long.parseLong(out);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return -1;
        }
    }

    static String portOwner(int port) {
        try {
            Process p = new ProcessBuilder("sh", "-c", "lsof -nP -iTCP:" + port + " -sTCP:LISTEN | tail -n +2 | head -1")
                    .redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes()).trim();
            p.waitFor(3, TimeUnit.SECONDS);
            return out.isEmpty() ? "" : " (held by: " + out.replaceAll("\\s+", " ") + ")";
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return "";
        }
    }
}
