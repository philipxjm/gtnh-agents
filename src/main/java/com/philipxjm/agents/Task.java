package com.philipxjm.agents;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Something an agent does over several ticks (a walk, a dig); the one who asked waits on {@link #done}. */
abstract class Task {

    final CompletableFuture<Map<String, Object>> done = new CompletableFuture<>();
    final String what;
    int age;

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
