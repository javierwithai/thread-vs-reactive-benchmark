package org.example.bench.model;

/** One cell of the thread technology x programming technology matrix. */
public enum OptionId {
    IMPERATIVE_PLATFORM("Imperative / platform threads", ThreadTech.PLATFORM, Programming.IMPERATIVE),
    IMPERATIVE_VIRTUAL("Imperative / virtual threads", ThreadTech.VIRTUAL, Programming.IMPERATIVE),
    COMPLETABLEFUTURE_PLATFORM("CompletableFuture / platform threads", ThreadTech.PLATFORM, Programming.COMPLETABLE_FUTURE),
    COMPLETABLEFUTURE_VIRTUAL("CompletableFuture / virtual threads", ThreadTech.VIRTUAL, Programming.COMPLETABLE_FUTURE),
    REACTOR_PLATFORM("Reactor / platform threads", ThreadTech.PLATFORM, Programming.REACTOR),
    REACTOR_VIRTUAL("Reactor / virtual threads", ThreadTech.VIRTUAL, Programming.REACTOR);

    public enum ThreadTech { PLATFORM, VIRTUAL }

    public enum Programming { IMPERATIVE, COMPLETABLE_FUTURE, REACTOR }

    private final String label;
    private final ThreadTech threadTech;
    private final Programming programming;

    OptionId(String label, ThreadTech threadTech, Programming programming) {
        this.label = label;
        this.threadTech = threadTech;
        this.programming = programming;
    }

    public String label() { return label; }

    public ThreadTech threadTech() { return threadTech; }

    public Programming programming() { return programming; }

    /** Reactor options run on the WebFlux server, all the others on the MVC server. */
    public boolean isWebFlux() { return programming == Programming.REACTOR; }

    /** Value of the {@code bench.option} property understood by the server applications. */
    public String propertyValue() { return name().toLowerCase(java.util.Locale.ROOT); }

    @Override
    public String toString() { return label; }
}
