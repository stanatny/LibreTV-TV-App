package org.stanatny.libretvtv;

import java.io.IOException;

/** Stable reasons for local or remote failures. No Android dependency or raw server text. */
enum ClientError {
    SERVER_ADDRESS, SERVER_SCHEME, SERVER_ROOT, SERVER_PATH, SERVER_PORT, SERVER_FORMAT,
    PASSWORD, SIGN_IN, SESSION, QUERY, SOURCES, MOVIE,
    MEDIA_MISSING, MEDIA_UNSUPPORTED, MEDIA_INVALID,
    UNAUTHORIZED, REDIRECT, TIMEOUT, BAD_RESPONSE, UNREACHABLE, RESPONSE_LARGE,
    BAD_REQUEST, FORBIDDEN, NOT_FOUND, RATE_LIMIT, HTTP,
    FAVORITE_ADD, FAVORITE_REMOVE, FAVORITES_FULL, FAVORITES_CLEAR, FAVORITES_LARGE,
    FAVORITES_SAVE, GENERIC;

    IllegalArgumentException input() { return new Input(this); }
    IllegalStateException storage() { return new Storage(this); }
    Request request() { return request(0); }
    Request request(int statusCode) { return new Request(this, statusCode); }

    static ClientError of(Throwable error) {
        if (error instanceof Input) return ((Input) error).reason;
        if (error instanceof Storage) return ((Storage) error).reason;
        if (error instanceof Request) return ((Request) error).reason;
        return GENERIC;
    }

    private static final class Input extends IllegalArgumentException {
        final ClientError reason;
        Input(ClientError reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    private static final class Storage extends IllegalStateException {
        final ClientError reason;
        Storage(ClientError reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    static final class Request extends IOException {
        final ClientError reason;
        final int statusCode;

        private Request(ClientError reason, int statusCode) {
            super(reason.name());
            this.reason = reason;
            this.statusCode = statusCode;
        }
    }
}
