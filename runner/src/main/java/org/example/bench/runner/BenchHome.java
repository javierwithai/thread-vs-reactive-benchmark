package org.example.bench.runner;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Locates the project root (the directory holding the module folders), the out directory and the built jars. */
public final class BenchHome {

    private final Path root;

    public BenchHome(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    /** From the {@code bench.home} system property, else searching upwards from the working directory. */
    public static BenchHome locate() {
        String prop = System.getProperty("bench.home");
        if (prop != null && !prop.isBlank() && !prop.startsWith("$")) return new BenchHome(Path.of(prop));
        Path dir = Path.of("").toAbsolutePath();
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.isDirectory(p.resolve("server-mvc")) && Files.isDirectory(p.resolve("mock"))) return new BenchHome(p);
        }
        throw new IllegalStateException("Cannot find the project root from " + dir + "; pass -Dbench.home=<dir>");
    }

    public Path root() { return root; }

    public Path out() { return root.resolve("out"); }

    public Path configs() { return root.resolve("configs"); }

    public Path serverJar(boolean webFlux) {
        return jar(root.resolve(webFlux ? "server-webflux" : "server-mvc").resolve("target"), webFlux ? "server-webflux-" : "server-mvc-");
    }

    /** Classpath of the mock launcher: its jar plus the copied dependencies. */
    public String mockClasspath() {
        Path target = root.resolve("mock").resolve("target");
        return jar(target, "mock-") + java.io.File.pathSeparator + target.resolve("lib").resolve("*");
    }

    private static Path jar(Path dir, String prefix) {
        if (!Files.isDirectory(dir)) throw new IllegalStateException("Not built: " + dir + " (run mvn package first)");
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> jars = s.filter(p -> p.getFileName().toString().startsWith(prefix)
                    && p.getFileName().toString().endsWith(".jar")
                    && !p.getFileName().toString().endsWith(".original")).toList();
            if (jars.isEmpty()) throw new IllegalStateException("No " + prefix + "*.jar in " + dir + " (run mvn package first)");
            return jars.get(0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
