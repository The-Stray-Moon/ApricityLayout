package com.sighs.apricitylayout.api.scroll;

/** A resumable transaction for hosts that budget the first layout across frames. */
public interface ScrollPass {
    interface Scope extends AutoCloseable {
        @Override void close();
    }

    /** Only code inside this scope sees provisional reservations. */
    Scope enter();
    /** Advance one container. Returns true once all reservations and extents agree. */
    boolean advance();
    boolean guttersChanged();
    /** Publish all results after the host has finished preparing geometry. */
    void publish();
    /** Discard an abandoned pass and invalidate provisional layout caches. Safe after publish. */
    void cancel();
}
