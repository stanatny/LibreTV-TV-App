package org.stanatny.libretvtv;

/** Automatic checks are best effort. Manual checks still respect server rate limits. */
final class UpdatePolicy {
    static final long DAY = 24L * 60 * 60 * 1000;

    private UpdatePolicy() {}

    static long retryDelay(int failures) {
        return Math.min(DAY, (30L * 60 * 1000) << Math.max(0, Math.min(6, failures - 1)));
    }

    static boolean due(boolean automatic, long now, long next, long rateLimit) {
        return automatic && rateLimit <= now && (next <= now || next - now > DAY);
    }

    static boolean allowed(boolean alphaRelease, boolean optedIn, long installedCode, long offeredCode) {
        return (!alphaRelease || optedIn) && offeredCode > installedCode;
    }
}
