package com.roadprints.capture;

/** One instance per map request. Only the main thread consumes deadline windows. */
final class MapScanDeadline {
    static final long HARD_LIMIT_MS = 600_000;
    static final long WINDOW_MS = 60_000;
    private record Progress(int completed, long at, boolean finished) {}
    private volatile Progress latest = new Progress(0, 0, false);
    private int previous;

    // Single writer on the archive worker. A new request gets its own progress.
    void record(int completed, long now, boolean finished) {
        Progress old = latest;
        if (completed > 0 && !old.finished && (completed > old.completed
                || (finished && completed == old.completed))) {
            latest = new Progress(completed, now, finished);
        }
    }

    int completed() { return latest.completed; }
    boolean finished() { return latest.finished; }

    long nextDelay(long started, long now) {
        Progress p = latest;
        long remaining = HARD_LIMIT_MS - (now - started);
        long age = now - p.at;
        if (remaining <= 0 || now < started || age < 0 || p.completed == 0) return 0;
        // If the last record arrived just before the deadline, allow assembly
        // to use the remainder of one minute from that record, never renew it.
        if (p.finished) return Math.max(0L, Math.min(remaining, WINDOW_MS - age));
        if (p.completed <= previous || age > 15_000) return 0;
        previous = p.completed;
        return Math.min(remaining, WINDOW_MS);
    }
}
