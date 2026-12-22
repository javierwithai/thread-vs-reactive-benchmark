package org.example.bench.runner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ManagedProcessTest {

    @TempDir
    Path dir;

    private String death(String script) throws Exception {
        try (ManagedProcess p = ManagedProcess.start("server-test", List.of("sh", "-c", script), dir.resolve("p.log"))) {
            for (int i = 0; i < 100 && p.isAlive(); i++) TimeUnit.MILLISECONDS.sleep(50);
            return p.explainDeath("1g", 512, 16384);
        }
    }

    @Test
    void explainsHeapOutOfMemory() throws Exception {
        String m = death("echo 'Exception in thread \"x\" java.lang.OutOfMemoryError: Java heap space'; exit 3");
        assertTrue(m.contains("exit code 3"), m);
        assertTrue(m.contains("ran out of Java heap (-Xmx1g)"), m);
        assertTrue(m.contains("server.heap"), m);
        assertTrue(m.contains("512 MB"), m);
        assertTrue(m.contains("16384 MB"), m);
        assertTrue(m.contains("OutOfMemoryError"), m);
    }

    @Test
    void explainsPortInUse() throws Exception {
        String m = death("echo 'Caused by: java.net.BindException: Address already in use'; exit 1");
        assertTrue(m.contains("port is already used"), m);
    }

    @Test
    void explainsSigkill() throws Exception {
        String m = death("kill -9 $$");
        assertTrue(m.contains("exit code 137"), m);
        assertTrue(m.contains("SIGKILL"), m);
    }
}
