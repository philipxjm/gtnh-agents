package com.philipxjm.agents;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Something an agent does over several ticks (a walk, a dig); the one who asked waits on {@link #done}. */
abstract class Task {

    final CompletableFuture<Map<String, Object>> done = new CompletableFuture<>();
    final String what;
    int age;
    /** Something the body does of itself when it has nothing to do (a step out of a doorway): any order takes its place, and no one is told of it. */
    boolean courtesy;
    /** A reflex that moves the body itself (a way to air swum): the keys it holds down are heeded, where a reflex's else are not. */
    boolean drives;

    Task(String what) {
        this.what = what;
    }

    /** One tick of it, before the agent's body moves; the result when it is over, null while it is not. */
    abstract Map<String, Object> tick(Agent a);

    /** What it is at just now, in words; or null. */
    String doing() {
        return null;
    }

    /** Cut short (another order, a death, the agent leaving): leave nothing held down. */
    void stop(Agent a) {}
}
