package org.stanatny.libretvtv;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;

/** One update operation. Only transport requests are retried, never verification. */
final class UpdateRoute {
    interface Request<T> { T load(boolean gitee) throws IOException; }
    interface Observer {
        boolean cancelled();
        void switchedToMirror();
        void limited(boolean gitee, long retryAt);
    }

    private final Observer observer;
    private final long mirrorLimit;
    private boolean gitee;

    UpdateRoute(boolean useMirror, long mirrorLimit, Observer observer) {
        this.gitee = useMirror;
        this.mirrorLimit = mirrorLimit;
        this.observer = observer;
    }

    boolean onMirror() { return gitee; }

    private void ensureActive() throws InterruptedIOException {
        if (observer.cancelled() || Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException();
        }
    }

    <T> T request(Request<T> operation) throws IOException {
        while (true) {
            ensureActive();
            if (gitee && mirrorLimit > System.currentTimeMillis()) {
                throw new ReleaseNetwork.RateLimited(mirrorLimit);
            }
            try {
                T result = operation.load(gitee);
                ensureActive();
                return result;
            } catch (IOException failure) {
                ensureActive();
                if (failure instanceof ReleaseNetwork.RateLimited) {
                    observer.limited(gitee, ((ReleaseNetwork.RateLimited) failure).retryAtMillis);
                }
                if (gitee || failure instanceof ReleaseCatalog.InvalidRelease
                        || failure instanceof UpdateManifest.Incompatible
                        || (failure instanceof InterruptedIOException
                            && !(failure instanceof SocketTimeoutException))) throw failure;
                gitee = true;
                observer.switchedToMirror();
            }
        }
    }

    /** A lagging mirror must not silently replace an already verified, newer offer. */
    static boolean behind(String known, ReleaseCatalog.Release candidate)
            throws ReleaseCatalog.InvalidRelease {
        return known != null && ReleaseCatalog.validVersion(known)
                && (candidate == null || ReleaseCatalog.compare(candidate.version, known) < 0);
    }
}
