package com.philipxjm.agents;

/**
 * The time for finding ways, shared: all the agents together search for so long in a tick and no longer, and each that
 * wants to search gets the same part of it, so that none waits on the others' long searches and many at once do not
 * fill the tick. Alone, an agent has no more than it had.
 */
final class Turns {

    /** For one agent in a tick, however much is left over (nanoseconds). */
    private static final long ONE = 3_000_000L;
    /** For all of them together in a tick, in microseconds. */
    static int micros = 12_000;

    private static int want, wanted;
    private static long spent;

    private Turns() {}

    /** Before the agents' tick. */
    static void tick() {
        wanted = want;
        want = 0;
        spent = 0L;
    }

    /**
     * How long the one who asks may search in this tick; 0: not at all, its turn is in the next. (As many are reckoned
     * with as asked in the last tick, or in this one so far: when many begin at once, the last of them wait a tick.)
     */
    static long mine() {
        long all = micros * 1000L;
        want++;
        return Math.max(0L, Math.min(Math.min(ONE, all / Math.max(want, wanted)), all - spent));
    }

    /** What was made of it. */
    static void took(long nanos) {
        spent += nanos;
    }
}
