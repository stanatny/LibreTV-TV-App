package org.stanatny.libretvtv;

import android.content.Context;

/** Resolve at display time, using the selected Activity locale. Never echo exception text. */
final class UiErrors {
    private UiErrors() {}

    static boolean needsLogin(Throwable error) {
        return ApiClient.isUnauthorized(error);
    }

    static RuntimeException failure(int stringId) {
        return new LocalFailure(stringId);
    }

    static String message(Context context, Throwable error) {
        if (error instanceof LocalFailure) return context.getString(((LocalFailure) error).stringId);
        switch (ClientError.of(error)) {
            case SERVER_ADDRESS: return context.getString(R.string.err_server_address);
            case SERVER_SCHEME: return context.getString(R.string.err_server_scheme);
            case SERVER_ROOT: return context.getString(R.string.err_server_root);
            case SERVER_PATH: return context.getString(R.string.err_server_path);
            case SERVER_PORT: return context.getString(R.string.err_server_port);
            case SERVER_FORMAT: return context.getString(R.string.err_server_format);
            case PASSWORD: return context.getString(R.string.err_password);
            case SIGN_IN: return context.getString(R.string.err_sign_in);
            case SESSION: return context.getString(R.string.err_session);
            case QUERY: return context.getString(R.string.err_query);
            case SOURCES: return context.getString(R.string.err_sources);
            case MOVIE: return context.getString(R.string.err_movie);
            case MEDIA_MISSING: return context.getString(R.string.err_media_missing);
            case MEDIA_UNSUPPORTED: return context.getString(R.string.err_media_unsupported);
            case MEDIA_INVALID: return context.getString(R.string.err_media_invalid);
            case UNAUTHORIZED: return context.getString(R.string.err_unauthorized);
            case REDIRECT: return context.getString(R.string.err_redirect);
            case TIMEOUT: return context.getString(R.string.err_timeout);
            case BAD_RESPONSE: return context.getString(R.string.err_bad_response);
            case UNREACHABLE: return context.getString(R.string.err_unreachable);
            case RESPONSE_LARGE: return context.getString(R.string.err_response_large);
            case BAD_REQUEST: return context.getString(R.string.err_bad_request);
            case FORBIDDEN: return context.getString(R.string.err_forbidden);
            case NOT_FOUND: return context.getString(R.string.err_not_found);
            case RATE_LIMIT: return context.getString(R.string.err_rate_limit);
            case HTTP:
                if (error instanceof ClientError.Request) {
                    return context.getString(R.string.err_http, ((ClientError.Request) error).statusCode);
                }
                return context.getString(R.string.err_generic);
            case FAVORITE_ADD: return context.getString(R.string.err_favorite_add);
            case FAVORITE_REMOVE: return context.getString(R.string.err_favorite_remove);
            case FAVORITES_FULL: return context.getString(R.string.err_favorites_full, FavoriteStore.MAX_ENTRIES);
            case FAVORITES_CLEAR: return context.getString(R.string.err_favorites_clear);
            case FAVORITES_LARGE: return context.getString(R.string.err_favorites_large);
            case FAVORITES_SAVE: return context.getString(R.string.err_favorites_save);
            default: return context.getString(R.string.err_generic);
        }
    }

    private static final class LocalFailure extends RuntimeException {
        final int stringId;

        LocalFailure(int stringId) {
            this.stringId = stringId;
        }
    }
}
