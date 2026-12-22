package org.example.bench.ui;

import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;

/** Help texts of the Perform screen and the small "?" buttons that open them. */
final class Help {

    record Topic(String title, String text) { }

    static final Map<String, Topic> TOPICS = new LinkedHashMap<>();

    static {
        add("name", "Name",
                "A label for this test instance. It appears in the list on the results screen (date, time, name, status).\n"
                + "It does not change where the files go: each run gets its own folder named after its start time.");
        add("repetitions", "Repetitions",
                "How many times every scenario row is repeated for every option. Each repetition starts a fresh mock JVM and a fresh\n"
                + "server JVM, so repetitions are independent.\n\n"
                + "The results merge the repetitions (latency percentiles from merged histograms, throughput as mean with min/max) and\n"
                + "you can also look at each repetition alone. More repetitions give more reliable numbers but take proportionally longer.");
        add("warmup", "Warm-up (s)",
                "Seconds of load sent to each freshly started server before measuring begins, at the rate of the row's first step.\n"
                + "These requests are discarded from the results. They let the JVM compile hot code and fill pools and caches so the\n"
                + "measurement is not dominated by start-up effects. It is repeated for every row, repetition and option.");
        add("options", "Options",
                "Which of the six combinations (programming style x thread type) are tested.\n\n"
                + "This selection applies to ALL rows of the scenario table. It is not possible to give one row different options:\n"
                + "every row runs once per repetition for every checked option.\n"
                + "To test different option sets with different loads, do separate runs (change the checkboxes, run again).\n\n"
                + "Reactor options run on the WebFlux server, the others on the MVC server.");
        add("maxThreads", "Max threads",
                "Size of the platform thread pool of the MVC server (Tomcat's max threads) and of the CompletableFuture/platform executor.\n"
                + "It is written explicitly so framework defaults never decide the result silently.\n\n"
                + "EFFECT PER OPTION\n"
                + "Imperative / platform:        decisive. A Tomcat thread is blocked for the whole mock delay.\n"
                + "Imperative / virtual:         ignored (Spring Boot gives Tomcat a virtual thread per request).\n"
                + "CompletableFuture / platform: decisive, as the size of the fixed executor that runs the blocking call (its queue is\n"
                + "                              unbounded). Tomcat's own pool has this size too but only does short work.\n"
                + "CompletableFuture / virtual:  practically irrelevant (Tomcat threads are released at once; tasks run on virtual threads).\n"
                + "Reactor options:              not used (Netty event loops; see 'Reactor client max connections').\n\n"
                + "RULE OF THUMB\n"
                + "A platform-thread option serves at most about max threads / mock delay (in seconds) requests per second:\n"
                + "200 threads and a 1000 ms delay give about 200 req/s. Above that, requests queue: latency grows and request timeouts follow.\n"
                + "A larger value lets platform options keep up but costs memory for thread stacks and context switching. The same value\n"
                + "applies to every option of the run, so keep it identical when you compare runs.");
        add("clientConnections", "Reactor client max connections",
                "Maximum connections in the Reactor Netty client pool (server -> mock) used by the Reactor options.\n"
                + "With a slow downstream every in-flight request holds one connection, so this must be at least\n"
                + "rate x mock delay (in seconds) or the pool becomes the bottleneck.");
        add("timeout", "Request timeout (ms)",
                "Timeout of the server's call to the mock and of the load generator's requests. A request that takes longer counts as a\n"
                + "request timeout (an error). It also limits how long the generator waits for outstanding requests after the load ends.");
        add("connectTimeout", "Connect timeout (ms)",
                "How long the load generator waits to establish a connection (default 1000). This is separate from the request\n"
                + "timeout, which is how long it waits for the answer.\n\n"
                + "A server whose connection limit and accept queue are full does not answer new connection attempts. When this time\n"
                + "passes the request is counted as a connect timeout, and the generator carries on. A short value keeps\n"
                + "few requests pending in the runner's memory. It is strict: the system retries a lost attempt after about a second, so\n"
                + "with 1000 ms a short burst that would have got in on a retry counts as a connect timeout. Keep it below the request timeout. Healthy servers connect in\n"
                + "about a millisecond, however long they take to answer. It applies to the generator, not to the server's call to the mock.\n\n"
                + "TOOL ERRORS are different: the runner itself ran out of open files or local ports. They are counted separately and make\n"
                + "the repetition INVALID. Tomcat and Netty (Reactor options) have the same connection limit and accept queue.");
        add("heap", "Server heap",
                "Memory of the tested server JVM: used for both -Xms and -Xmx (for example 512m or 1g), so the heap does not resize\n"
                + "during the measurement.\n\n"
                + "If it is too small the JVM runs out of memory and exits (the run then fails with an explanation showing the heap limit,\n"
                + "the peak heap used and the machine memory). The same limit applies to every option so the comparison stays fair.");
        add("mockHeap", "Mock heap",
                "Maximum heap (-Xmx, for example 1g) of the mock JVM that plays the slow downstream service. The initial heap is half of it.\n"
                + "With a long mock delay and a high rate the mock holds many pending requests, so a small heap can make the mock die.");
        add("runnerHeap", "Runner heap",
                "Memory (-Xmx, for example 2g) of the runner process: the load generator that sends the requests. It is separate from\n"
                + "the server heap.\n\n"
                + "When the server cannot keep up, every request waits in the generator's memory until it is answered or reaches the request timeout, so up\n"
                + "to rate x request timeout requests are held at once (3000 req/s x 30 s = 90,000).\n\n"
                + "If the runner itself still runs out of memory the run is marked CRASHED in the results, with the cause and how to fix it.\n"
                + "The fix is more heap here, a lower rate or request timeout, or a server that rejects instead of holding requests (see the\n"
                + "scenario help: what happens to each request).");
        add("monitor", "Monitor port",
                "Leave empty for a normal run.\n\n"
                + "To verify the tooling, start the monitor yourself (./run-monitor.sh --listen 18100 --target 18002) and enter its listen\n"
                + "port here. The generator then sends to the monitor, which forwards to the server and back, and counts requests and\n"
                + "req/s. The runner checks the monitor before starting and compares its count with the generator's and the server's.\n\n"
                + "The monitor adds a hop, so such a run is flagged as a verification run and its latency/CPU are not comparable with\n"
                + "normal runs. The target port must equal basePort + 2 (18002 by default).");
        add("scenarios", "Scenario table and the flow of a run",
                "Each ROW is one load scenario: a load shape plus a mock delay. The checked Options apply to every row (they are not\n"
                + "per row).\n\n"
                + "FLOW OF A RUN\n"
                + "1. Calibration: for each different mock delay among the rows, the generator calls the mock directly at the highest rate\n"
                + "   of the rows with that delay. If tooling cannot sustain it the run is flagged INVALID (the tools are the limit, not\n"
                + "   the options). The generator first warms up the fresh mock (calibrationWarmupSeconds, default 15), then measures\n"
                + "   (calibrationSeconds, default 10). The configuration block of the results shows p50/p95/max, p99 second by second,\n"
                + "   CPU and garbage collection, and a likely cause when it fails.\n"
                + "2. Then, row by row from top to bottom, for each repetition, for each checked option (random but seeded order, the\n"
                + "   same on every run): start a fresh mock JVM and server JVM, warm up, run the load steps, sample CPU/heap/threads/GC,\n"
                + "   stop both JVMs.\n"
                + "   Between warm-up and measuring the runner waits until the server is idle (neither its request count nor the mock's\n"
                + "   changes for mock delay + 2 s), at most settleMaxSeconds (default 60, 0 = off). If it is still busy it measures\n"
                + "   anyway and adds a WARNING.\n"
                + "3. Results are kept per row: pick the row with \"Scenario\" on the results screen.\n\n"
                + "So 3 rows x 2 repetitions x 6 options = 36 fresh server runs, one after the other. Use \"Create plan\" to see them all\n"
                + "with the total time before starting.\n\n"
                + "SEVERAL ROWS WITH DIFFERENT OPTIONS\n"
                + "Not supported: every row runs with the same checked options. To compare different sets of options, make one run per\n"
                + "set (uncheck/check the options, run again); each is its own test instance.\n\n"
                + "COLUMNS\n"
                + "Name       Unique within the run; letters, digits, '.', '_' or '-'. Also the folder name of the row's results.\n"
                + "Type       STATIC = one constant rate. SWEEP = a staircase of rates.\n"
                + "Rate, Duration            STATIC only: requests per second and how many seconds to hold it.\n"
                + "Start rate, End rate, Step, Step duration   SWEEP only: runs start, start+step, ... up to end (inclusive), each for\n"
                + "           the step duration. Used to find the highest rate the option sustains. Columns the type does not use are ignored.\n"
                + "Mock delay The time (ms) the mock waits before answering; it simulates a slow downstream service.\n\n"
                + "TEST TIME (results screen, metrics table; warm-up is never included)\n"
                + "Step duration, configured: the time the selected step is held. Scenario test time: the sum of all steps of the row.\n"
                + "Test time measured, wall-clock: the stopwatch time of the real measured run of each repetition (mean in the merged\n"
                + "view), including the short wait at the end for requests still in flight, so it can be a little longer than configured.\n"
                + "The whole run, with calibration, JVM start-up and warm-up, is the difference between started and ended in the\n"
                + "configuration block.\n\n"
                + "WHAT HAPPENS TO EACH REQUEST (results screen, 'Request states')\n"
                + "The generator never queues, delays or drops requests: every request is sent on schedule and ends in exactly one row:\n"
                + "ok; connect timeout (not connected within the connect timeout, typically because the server's queue is full); request\n"
                + "timeout (connected, no answer within the request timeout); rejected (connection refused, or answered 503/429, and 502\n"
                + "with the monitor); HTTP error; other error; tool error (the runner ran out of open files or local ports).\n"
                + "The error rate is made of request timeouts, HTTP and other errors.\n\n"
                + "INVALID AND WARNINGS\n"
                + "INVALID means the results are useless: tool errors during measurement, a generator behind its schedule, counts (sent,\n"
                + "server, mock, monitor; warm-up included) that failed requests do not explain, or a failed calibration (the whole run).\n"
                + "Requests failing during warm-up only produce a WARNING in the problems list.\n\n"
                + "MAX SUSTAINABLE RATE (results screen)\n"
                + "The highest step with no connect timeouts, rejections or tool errors where the error rate stays below 0.1%, p99 is within the mock delay + 500 ms, and at least 95% of the\n"
                + "target rate is achieved. It is most meaningful for SWEEP rows.\n\n"
                + "BUTTONS\n"
                + "Add static / Add sweep add a row, Remove deletes the selected row. Edit cells directly in the table.");
    }

    private Help() { }

    private static void add(String key, String title, String text) {
        TOPICS.put(key, new Topic(title, text));
    }

    /** A small "?" button that opens the help text of the topic. */
    static JButton button(String key) {
        Topic topic = TOPICS.get(key);
        if (topic == null) throw new IllegalArgumentException("no help topic " + key);
        JButton b = new JButton("?");
        b.setMargin(new Insets(0, 4, 0, 4));
        b.setFocusable(false);
        b.setToolTipText("Help: " + topic.title());
        b.addActionListener(e -> show(b, topic));
        return b;
    }

    static void show(Component parent, Topic topic) {
        JTextArea area = new JTextArea(topic.text());
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        area.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(area);
        scroll.setPreferredSize(new Dimension(720, Math.min(520, 120 + topic.text().split("\n").length * 17)));
        JOptionPane.showMessageDialog(parent, scroll, "Help: " + topic.title(), JOptionPane.INFORMATION_MESSAGE);
    }

    /** Tooltips of the scenario table columns, in column order. */
    static final String[] SCENARIO_COLUMN_TIPS = {
            "Unique name; letters, digits, '.', '_' or '-'. Also the folder name of this row's results.",
            "STATIC: one constant rate. SWEEP: a staircase of rates.",
            "STATIC only: requests per second.",
            "STATIC only: how many seconds to hold the rate.",
            "SWEEP only: first rate of the staircase.",
            "SWEEP only: last rate of the staircase (inclusive).",
            "SWEEP only: rate increase between steps.",
            "SWEEP only: seconds spent at each step.",
            "Time the mock waits before answering (simulates a slow downstream service)."};
}
