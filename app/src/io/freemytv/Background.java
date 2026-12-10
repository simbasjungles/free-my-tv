package io.freemytv;

import android.os.Process;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Threads for work no frame waits on (lists, pictures, files, the network): a step below the screen's own threads, as
 * image loaders run theirs, so on a busy TV the next frame and the remote's key come first. Nice 9, not 10: from 10 up
 * Android can move a thread to its background group, where a slow TV's few cores can starve it.
 */
final class Background {
    private Background() {}

    static final int PRIORITY = Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE;

    /** One named thread (it shows in traces) that runs its tasks in order. */
    static ExecutorService single(String name) {
        return Executors.newSingleThreadExecutor(r -> new Thread(() -> {
            Process.setThreadPriority(PRIORITY);
            r.run();
        }, name));
    }
}
