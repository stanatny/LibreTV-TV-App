package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.junit.Test;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public final class UpdateRouteTest implements UpdateRoute.Observer {
    private boolean cancelled;
    private int switched;
    private final List<Boolean> limits = new ArrayList<>();
    private final List<Boolean> requests = new ArrayList<>();

    @Override public boolean cancelled() { return cancelled; }
    @Override public void switchedToMirror() { switched++; }
    @Override public void limited(boolean gitee, long retryAt) { limits.add(gitee); }

    private UpdateRoute route(boolean mirror) {
        return new UpdateRoute(mirror, 0, this);
    }

    @Test public void healthyPrimaryAndExplicitMirrorAreIndependent() throws Exception {
        assertFalse(route(false).request(gitee -> gitee));
        assertTrue(route(true).request(gitee -> gitee));
        assertFalse(route(false).onMirror());
        assertEquals(0, switched);
    }

    @Test public void timeoutSwitchesOnceAndUsesMirrorForRemainingFiles() throws Exception {
        UpdateRoute check = route(false);
        check.request(gitee -> {
            requests.add(gitee);
            if (!gitee) throw new SocketTimeoutException();
            return true;
        });
        check.request(gitee -> requests.add(gitee));
        assertEquals(Arrays.asList(false, true, true), requests);
        assertEquals(1, switched);
    }

    @Test public void rateLimitOnlyAppliesToTheSourceReturningIt() throws Exception {
        UpdateRoute check = route(false);
        assertTrue(check.request(gitee -> {
            if (!gitee) throw new ReleaseNetwork.RateLimited(1000);
            return true;
        }));
        assertEquals(Collections.singletonList(false), limits);
        assertThrows(ReleaseNetwork.RateLimited.class, () -> check.request(gitee -> {
            throw new ReleaseNetwork.RateLimited(2000);
        }));
        assertEquals(Arrays.asList(false, true), limits);
        UpdateRoute limited = new UpdateRoute(false, System.currentTimeMillis() + 60000, this);
        assertFalse(limited.request(gitee -> gitee));
        assertThrows(ReleaseNetwork.RateLimited.class, () -> limited.request(gitee -> {
            assertFalse(gitee);
            throw new IOException();
        }));
    }

    @Test public void bothFailuresStopWithoutLooping() {
        assertThrows(IOException.class, () -> route(false).request(gitee -> {
            requests.add(gitee);
            throw new IOException();
        }));
        assertEquals(Arrays.asList(false, true), requests);
        assertEquals(1, switched);
    }

    @Test public void cancellationAndInvalidReleasesDoNotStartAnotherRequest() {
        for (IOException failure : new IOException[]{new InterruptedIOException(),
                new ReleaseCatalog.InvalidRelease(), new UpdateManifest.Incompatible()}) {
            assertSame(failure, assertThrows(IOException.class, () -> route(false).request(gitee -> {
                assertFalse(gitee);
                throw failure;
            })));
        }
        assertThrows(InterruptedIOException.class, () -> route(false).request(gitee -> {
            cancelled = true;
            throw new IOException();
        }));
        assertEquals(0, switched);
    }

    @Test public void mirrorCannotReplaceKnownUpdateWithOlderOrMissingVersion() throws Exception {
        ReleaseCatalog.Release item = ReleaseCatalog.parse(new JSONArray()
                .put(ReleaseCatalogTest.release("0.2.0-alpha.4"))).get(0);
        assertTrue(UpdateRoute.behind("0.2.0-alpha.5", item));
        assertTrue(UpdateRoute.behind("0.2.0", item));
        assertTrue(UpdateRoute.behind("0.2.0-alpha.4", null));
        assertFalse(UpdateRoute.behind("0.2.0-alpha.4", item));
        assertFalse(UpdateRoute.behind("0.2.0-alpha.3", item));
        assertFalse(UpdateRoute.behind(null, item));
    }
}
