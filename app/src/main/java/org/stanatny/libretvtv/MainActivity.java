package org.stanatny.libretvtv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ListView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A remote-first native client. No server passwords or content are bundled. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class MainActivity extends Activity {
    private static final int BG = Color.rgb(12, 20, 36);
    private static final int CARD = Color.rgb(24, 39, 60);
    private static final int ACCENT = Color.rgb(80, 219, 194);
    private static final int MUTED = Color.rgb(170, 185, 205);
    private static final int LOGIN = 0, HOME = 1, DETAIL = 2, PLAYING = 3, WATCH_HISTORY = 4, FAVORITES = 5;
    private static final String REMEMBER_CHOICE = "remember_password_default";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private static final ExecutorService HISTORY_IO = Executors.newSingleThreadExecutor();
    private SharedPreferences preferences;
    private CredentialStore credentials;
    private SearchHistory searchHistory;
    private WatchHistory watchHistory;
    private FavoriteStore favorites;
    private final Set<String> favoriteIds = new HashSet<>();
    private Button favoriteButton;
    private int detailParent = HOME, resultPosition, libraryPosition;
    private String librarySelection = "";
    private PlaybackPreferences playbackPreferences;
    private ApiClient client;
    private JSONArray sources = new JSONArray();
    private boolean[] selectedSources = new boolean[0];
    private final ArrayList<JSONObject> movies = new ArrayList<>();
    private JSONObject selectedMovie, detail;
    private JSONArray episodes = new JSONArray();
    private EditText addressInput, passwordInput, queryInput;
    private TextView statusText, resultCount;
    private Button loginButton, searchButton;
    private Button clearPasswordsButton, cancelLoginButton;
    private CheckBox rememberPassword;
    private boolean updatingLoginForm;
    private boolean loginFormReady, automaticLoginPending;
    private LoginAttempt loginAttempt;
    private String loginFormOrigin = "";
    private GridView resultGrid;
    private LinearLayout page;
    private LinearLayout recentSearches;
    private int state = LOGIN, generation = 0;
    private String query = "", serverVersion = "";
    private ExoPlayer player;
    private PlayerView playerView;
    private LinearLayout playbackHud;
    private TextView playbackTitle, playbackTime;
    private Button previousEpisodeButton, nextEpisodeButton, playPauseButton;
    private ProgressBar playbackProgress, playbackLoading;
    private boolean proxyPlayback = false, activityStopped = false, hasPlaybackError = false;
    private int episodeIndex = 0;
    private long resumePosition = 0;
    private boolean resumePlay = true;
    private boolean pausedAtEpisodeEnd;
    private long hudDeadline = 0;
    private long lastWatchSaveElapsed;
    private boolean watchSaveWarningShown;

    private interface Work<T> { T run() throws Exception; }
    private interface Done<T> { void accept(T result) throws Exception; }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        preferences = getSharedPreferences("settings", MODE_PRIVATE);
        credentials = new CredentialStore(getApplicationContext());
        searchHistory = new SearchHistory(getApplicationContext());
        watchHistory = new WatchHistory(getApplicationContext());
        favorites = new FavoriteStore(getApplicationContext());
        playbackPreferences = new PlaybackPreferences(getApplicationContext());
        immersive();
        showLogin(null, true);
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private int dp(float value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    private GradientDrawable shape(int color, int strokeColor, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(10));
        drawable.setStroke(dp(strokeWidth), strokeColor);
        return drawable;
    }

    private StateListDrawable focusBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, shape(Color.rgb(31, 78, 88), ACCENT, 3));
        states.addState(new int[]{android.R.attr.state_selected}, shape(Color.rgb(31, 78, 88), ACCENT, 3));
        states.addState(new int[]{android.R.attr.state_pressed}, shape(Color.rgb(31, 78, 88), ACCENT, 3));
        states.addState(new int[]{}, shape(CARD, Color.TRANSPARENT, 0));
        return states;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(0, dp(3), 0, dp(3));
        return view;
    }

    private Button button(String label, View.OnClickListener click) {
        Button view = new Button(this);
        view.setText(label);
        view.setTextSize(17);
        view.setTextColor(Color.WHITE);
        view.setAllCaps(false);
        view.setPadding(dp(18), dp(8), dp(18), dp(8));
        view.setMinHeight(dp(48));
        view.setBackground(focusBackground());
        view.setOnClickListener(click);
        return view;
    }

    private EditText input(String hint, int type) {
        EditText view = new EditText(this);
        view.setHint(hint);
        view.setTextSize(19);
        view.setTextColor(Color.WHITE);
        view.setHintTextColor(MUTED);
        view.setSingleLine(true);
        view.setInputType(type);
        view.setPadding(dp(16), dp(11), dp(16), dp(11));
        view.setBackground(focusBackground());
        view.setSelectAllOnFocus(false);
        return view;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        return layout;
    }

    private LinearLayout.LayoutParams full(int height) {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height < 0 ? height : dp(height));
    }

    private LinearLayout.LayoutParams spaced(int width, int height) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width < 0 ? width : dp(width), height < 0 ? height : dp(height));
        params.setMargins(0, dp(7), 0, dp(7));
        return params;
    }

    private void basePage() {
        page = vertical();
        page.setBackgroundColor(BG);
        page.setPadding(dp(42), dp(24), dp(42), dp(20));
        setContentView(page);
        immersive();
    }

    private void showLogin(String message) {
        showLogin(message, false);
    }

    private void showLogin(String message, boolean automaticOnRestore) {
        if (loginAttempt != null) { loginAttempt.cancel(); loginAttempt = null; }
        loginFormReady = false;
        automaticLoginPending = automaticOnRestore;
        generation++;
        state = LOGIN;
        releasePlayer();
        if (client != null) client.clearSession();
        client = null;
        favoriteIds.clear();
        resultPosition = 0;
        selectedMovie = detail = null;
        episodes = new JSONArray();
        movies.clear();
        basePage();
        TextView title = text("LibreTV  客厅版", 32, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        page.addView(title);
        page.addView(text("连接家里的 LibreTV，在电视上直接观看", 17, MUTED));
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = vertical();
        form.setPadding(dp(4), dp(8), dp(4), dp(8));
        scroll.setFillViewport(false);
        scroll.addView(form);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        form.addView(text("服务器地址", 17, ACCENT));
        addressInput = input("输入 LibreTV 地址，例如 http://服务器IP:8899", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressInput.setContentDescription("服务器地址");
        addressInput.setText(preferences.getString("server", ""));
        form.addView(addressInput, spaced(-1, 50));
        form.addView(text("访问密码", 17, ACCENT));
        passwordInput = input("输入 LibreTV 的访问密码", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setContentDescription("访问密码");
        passwordInput.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) passwordInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        passwordInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        passwordInput.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO) { connect(); return true; }
            return false;
        });
        passwordInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                if (!updatingLoginForm) { generation++; automaticLoginPending = false; }
            }
            public void afterTextChanged(Editable value) { }
        });
        form.addView(passwordInput, spaced(-1, 50));
        LinearLayout rememberRow = row();
        rememberPassword = new CheckBox(this);
        rememberPassword.setText("记住密码（仅保存在本机）");
        rememberPassword.setContentDescription("记住密码");
        rememberPassword.setChecked(preferences.getBoolean(REMEMBER_CHOICE, true));
        rememberPassword.setTextSize(17);
        rememberPassword.setTextColor(Color.WHITE);
        rememberPassword.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        rememberPassword.setBackground(focusBackground());
        rememberPassword.setPadding(dp(12), dp(6), dp(12), dp(6));
        rememberPassword.setMinHeight(dp(48));
        rememberRow.addView(rememberPassword, new LinearLayout.LayoutParams(0, dp(48), 1));
        clearPasswordsButton = button("清除记住的密码", v -> confirmClearPasswords());
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(-2, dp(48));
        clearParams.leftMargin = dp(12);
        rememberRow.addView(clearPasswordsButton, clearParams);
        form.addView(rememberRow, spaced(-1, -2));
        loginButton = button("连接并登录", v -> connect());
        form.addView(loginButton, spaced(-1, 48));
        cancelLoginButton = button("取消连接", v -> cancelLogin());
        cancelLoginButton.setContentDescription("取消连接");
        cancelLoginButton.setVisibility(View.GONE);
        form.addView(cancelLoginButton, spaced(-1, 48));
        statusText = text(message == null ? "默认记住密码；成功连接后，下次打开将自动登录。" : message, 15, message == null ? MUTED : Color.rgb(255, 160, 140));
        form.addView(statusText, full(-2));
        loginFormOrigin = normalizedFormOrigin();
        addressInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                String origin = normalizedFormOrigin();
                if (!origin.equals(loginFormOrigin)) {
                    generation++;
                    automaticLoginPending = false;
                    loginFormOrigin = origin;
                    updatingLoginForm = true;
                    passwordInput.setText("");
                    rememberPassword.setChecked(preferences.getBoolean(REMEMBER_CHOICE, true));
                    updatingLoginForm = false;
                }
            }
            public void afterTextChanged(Editable value) { }
        });
        addressInput.setOnFocusChangeListener((view, focused) -> {
            if (!focused && loginFormReady) loadRememberedPassword();
        });
        rememberPassword.setOnCheckedChangeListener((view, checked) -> {
            if (updatingLoginForm) return;
            generation++;
            automaticLoginPending = false;
            String origin = normalizedFormOrigin();
            if (!checked && !origin.isEmpty()) {
                try { credentials.remove(origin); setStatus("已不再记住此服务器的密码。"); }
                catch (Exception error) {
                    updatingLoginForm = true;
                    rememberPassword.setChecked(true);
                    updatingLoginForm = false;
                    setStatus("未能清除密码记录，请重试。");
                    return;
                }
            }
            preferences.edit().putBoolean(REMEMBER_CHOICE, checked).commit();
            if (checked && passwordInput.length() == 0) loadRememberedPassword();
        });
        if (addressInput.getText().toString().trim().isEmpty()) addressInput.requestFocus();
        else passwordInput.requestFocus();
        loginFormReady = true;
        if (!normalizedFormOrigin().isEmpty()) loadRememberedPassword();
        else automaticLoginPending = false;
    }

    private String normalizedFormOrigin() {
        try { return ApiClient.normalizeBaseUrl(addressInput.getText().toString()); }
        catch (Exception ignored) { return ""; }
    }

    private void loadRememberedPassword() {
        if (!preferences.getBoolean(REMEMBER_CHOICE, true)) {
            automaticLoginPending = false;
            return;
        }
        final String origin = normalizedFormOrigin();
        if (origin.isEmpty() || passwordInput.length() != 0) return;
        final int ticket = generation;
        executor.execute(() -> {
            String value = null;
            boolean failed = false;
            try { value = credentials.load(origin); }
            catch (Exception error) {
                failed = true;
            }
            final String remembered = value;
            final boolean readFailed = failed;
            handler.post(() -> {
                if (ticket != generation || state != LOGIN || isFinishing() || isDestroyed()
                    || !origin.equals(normalizedFormOrigin()) || passwordInput.length() != 0) return;
                boolean shouldConnectAutomatically = automaticLoginPending;
                automaticLoginPending = false;
                if (remembered != null) {
                    updatingLoginForm = true;
                    passwordInput.setText(remembered);
                    rememberPassword.setChecked(true);
                    updatingLoginForm = false;
                    if (shouldConnectAutomatically) connect(true);
                    else {
                        setStatus("已填入此服务器的密码，可修改连接设置或确认登录。");
                        loginButton.requestFocusFromTouch();
                        hideKeyboard();
                    }
                } else if (readFailed) {
                    try { credentials.remove(origin); } catch (Exception ignored) { }
                    setStatus("已保存的密码无法读取，请重新输入并勾选记住密码。");
                }
            });
        });
    }

    private void confirmClearPasswords() {
        new AlertDialog.Builder(this).setTitle("清除记住的密码？")
            .setMessage("删除这台电视保存的所有 LibreTV 密码，保留上次成功连接的地址。")
            .setPositiveButton("清除", (dialog, which) -> {
                try {
                    credentials.clearAll();
                    generation++;
                    automaticLoginPending = false;
                    preferences.edit().putBoolean(REMEMBER_CHOICE, false).commit();
                    updatingLoginForm = true;
                    passwordInput.setText("");
                    rememberPassword.setChecked(false);
                    updatingLoginForm = false;
                    setStatus("已清除记住的密码，服务器地址已保留。");
                    passwordInput.requestFocus();
                } catch (Exception error) { setStatus("未能清除密码记录，请重试。"); }
            }).setNegativeButton("取消", null).show();
    }

    private void setLoginBusy(boolean busy) {
        loginButton.setEnabled(!busy);
        addressInput.setEnabled(!busy);
        passwordInput.setEnabled(!busy);
        rememberPassword.setEnabled(!busy);
        clearPasswordsButton.setEnabled(!busy);
        cancelLoginButton.setVisibility(busy ? View.VISIBLE : View.GONE);
        loginButton.setText(busy ? "正在连接…" : "连接并登录");
        if (busy) cancelLoginButton.requestFocusFromTouch();
    }

    /** The same short lock guards cancellation and credential persistence, never HTTP. */
    private static final class LoginAttempt {
        final ApiClient client;
        final String address;
        final boolean automatic;
        private boolean cancelled;
        LoginAttempt(ApiClient client, String address, boolean automatic) {
            this.client = client; this.address = address; this.automatic = automatic;
        }
        synchronized void cancel() { cancelled = true; client.clearSession(); }
        synchronized boolean isCancelled() { return cancelled; }
        synchronized void check() {
            if (cancelled) throw new java.util.concurrent.CancellationException();
        }
        synchronized boolean persist(CredentialStore store, boolean remember, String password) {
            check();
            if (automatic) return false;
            try {
                if (remember) store.save(address, password); else store.remove(address);
                return false;
            } catch (Exception error) { return true; }
        }
    }

    private void cancelLogin() {
        LoginAttempt attempt = loginAttempt;
        if (attempt == null) return;
        attempt.cancel();
        loginAttempt = null;
        generation++;
        automaticLoginPending = false;
        setLoginBusy(false);
        setStatus("已取消连接，可修改地址或重新登录。");
        addressInput.requestFocusFromTouch();
        hideKeyboard();
    }

    private static final class LoginResult {
        final JSONObject status;
        final boolean passwordSaveFailed;
        final List<JSONObject> favorites;
        LoginResult(JSONObject status, boolean failed, List<JSONObject> favorites) {
            this.status = status;
            this.passwordSaveFailed = failed;
            this.favorites = favorites;
        }
    }

    private void connect() {
        connect(false);
    }

    private void connect(boolean automatic) {
        if (!loginButton.isEnabled()) return;
        automaticLoginPending = false;
        final String address;
        try { address = ApiClient.normalizeBaseUrl(addressInput.getText().toString()); }
        catch (Exception e) { setStatus(e.getMessage()); addressInput.requestFocus(); return; }
        final String password = passwordInput.getText().toString();
        if (password.isEmpty()) { setStatus("请输入访问密码"); passwordInput.requestFocus(); return; }
        final boolean remember = rememberPassword.isChecked();
        hideKeyboard();
        setLoginBusy(true);
        setStatus(automatic ? "正在使用上次成功连接的地址和密码自动登录…" : "正在连接服务器并登录…");
        final ApiClient candidate = new ApiClient(address);
        final LoginAttempt attempt = new LoginAttempt(candidate, address, automatic);
        loginAttempt = attempt;
        async(() -> {
            attempt.check();
            JSONObject initial = candidate.status();
            attempt.check();
            if (!initial.optBoolean("passwordRequired", true)) throw new Exception("服务器尚未设置访问密码，请检查 LibreTV 配置");
            candidate.login(password);
            attempt.check();
            JSONObject status = candidate.status();
            attempt.check();
            if (!status.optBoolean("verified")) throw new Exception("服务器未确认登录，请核对地址和密码");
            boolean saveFailed = attempt.persist(credentials, remember, password);
            return new LoginResult(status, saveFailed, favorites.list(address));
        }, result -> {
            if (loginAttempt != attempt || attempt.isCancelled() || state != LOGIN) return;
            loginAttempt = null;
            JSONObject status = result.status;
            client = candidate;
            updateFavoriteIds(result.favorites);
            serverVersion = status.optString("version", "未知版本");
            sources = status.optJSONArray("defaultSources");
            if (sources == null) sources = new JSONArray();
            selectedSources = new boolean[sources.length()];
            for (int i = 0; i < selectedSources.length; i++) selectedSources[i] = true;
            preferences.edit().putString("server", address).apply();
            passwordInput.setText("");
            hideKeyboard();
            query = "";
            showHome(favoriteIds.isEmpty() ? HOME : FAVORITES);
            if (result.passwordSaveFailed) toast("登录成功，但密码记录未能更新，请在连接设置中重试。");
        });
    }

    private void setStatus(String message) {
        if (statusText != null) statusText.setText(message == null ? "请求失败，请稍后重试" : message);
    }

    private <T> void async(Work<T> work, Done<T> done) {
        final int ticket = ++generation;
        executor.execute(() -> {
            try {
                final T result = work.run();
                handler.post(() -> {
                    if (ticket != generation || isFinishing() || isDestroyed()) return;
                    try { done.accept(result); }
                    catch (Exception error) { requestError(error); }
                });
            } catch (Exception error) {
                handler.post(() -> {
                    if (ticket == generation && !isFinishing() && !isDestroyed()) requestError(error);
                });
            }
        });
    }

    private void requestError(Exception error) {
        LoginAttempt failedAttempt = state == LOGIN ? loginAttempt : null;
        boolean automatic = failedAttempt != null && failedAttempt.automatic;
        setStatus((automatic ? "自动登录未成功：" : "") + error.getMessage());
        if (state == LOGIN && loginButton != null) {
            if (failedAttempt != null && !failedAttempt.isCancelled() && ApiClient.isUnauthorized(error)) {
                try { credentials.remove(failedAttempt.address); } catch (Exception ignored) { }
            }
            if (failedAttempt != null) failedAttempt.cancel();
            loginAttempt = null;
            automaticLoginPending = false;
            setLoginBusy(false);
            if (ApiClient.isUnauthorized(error)) {
                updatingLoginForm = true;
                passwordInput.setText("");
                rememberPassword.setChecked(preferences.getBoolean(REMEMBER_CHOICE, true));
                updatingLoginForm = false;
                passwordInput.requestFocus();
            }
        }
        if (searchButton != null) searchButton.setEnabled(true);
        if (state != LOGIN && error.getMessage() != null && error.getMessage().contains("重新登录")) {
            new AlertDialog.Builder(this).setTitle("需要重新登录").setMessage("登录会话已失效，请重新输入访问密码。")
                .setPositiveButton("重新登录", (dialog, which) -> showLogin(null)).setNegativeButton("取消", null).show();
        }
    }

    private void showHome() { showHome(HOME); }

    private void showHome(int focus) {
        generation++;
        state = HOME;
        releasePlayer();
        basePage();
        LinearLayout header = row();
        TextView title = text("LibreTV  客厅版", 28, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button saved = button("我的收藏", v -> enterLibrary(FAVORITES));
        Button recent = button("最近观看", v -> enterLibrary(WATCH_HISTORY));
        Button[] actions = {saved, recent, button("播放设置", v -> showPlaybackSettings()),
                button("片源", v -> showSources()), button("连接设置", v -> confirmDisconnect())};
        for (Button action : actions) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.leftMargin = dp(8);
            header.addView(action, params);
        }
        page.addView(header);
        page.addView(text(client.getBaseUrl() + "  ·  服务端 " + serverVersion, 14, MUTED));
        LinearLayout searchRow = row();
        queryInput = input("输入片名，用遥控器确认搜索", InputType.TYPE_CLASS_TEXT);
        queryInput.setContentDescription("搜索片名");
        queryInput.setText(query);
        queryInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        queryInput.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) { search(); return true; }
            return false;
        });
        LinearLayout.LayoutParams queryParams = new LinearLayout.LayoutParams(0, dp(50), 1);
        queryParams.rightMargin = dp(12);
        searchRow.addView(queryInput, queryParams);
        searchButton = button("搜索", v -> search());
        searchRow.addView(searchButton, new LinearLayout.LayoutParams(dp(110), dp(50)));
        page.addView(searchRow, spaced(-1, -2));
        recentSearches = row();
        page.addView(recentSearches, spaced(-1, 48));
        renderSearchHistory();
        resultCount = text(movies.isEmpty() ? "搜索你想看的内容" : movies.size() + " 条结果 · 确认选集 · 长按确认收藏或取消", 17, ACCENT);
        page.addView(resultCount);
        resultGrid = new GridView(this);
        resultGrid.setNumColumns(3);
        resultGrid.setHorizontalSpacing(dp(14));
        resultGrid.setVerticalSpacing(dp(12));
        resultGrid.setClipToPadding(false);
        resultGrid.setPadding(dp(4), dp(4), dp(4), dp(4));
        resultGrid.setSelector(android.R.color.transparent);
        resultGrid.setAdapter(new MovieAdapter());
        resultGrid.setOnItemClickListener((parent, view, position, id) -> {
            resultPosition = position;
            openMovie(movies.get(position), null);
        });
        resultGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            resultPosition = position;
            toggleFavorite(movies.get(position));
            return true;
        });
        page.addView(resultGrid, new LinearLayout.LayoutParams(-1, 0, 1));
        statusText = text(sources.length() == 0 ? "服务器未配置默认片源，请先在 LibreTV 服务端设置。" : "方向键移动 · 确认键选择 · 返回键退出", 14, MUTED);
        page.addView(statusText);
        if (!movies.isEmpty()) resultGrid.setSelection(Math.min(resultPosition, movies.size() - 1));
        if (focus == FAVORITES || focus == WATCH_HISTORY) {
            Button target = focus == FAVORITES ? saved : recent;
            target.requestFocus();
            target.post(() -> {
                if (target.isAttachedToWindow()) target.requestFocusFromTouch();
            });
        } else if (movies.isEmpty()) queryInput.requestFocus();
        else focusItem(resultGrid, Math.min(resultPosition, movies.size() - 1));
    }

    private void search() {
        if (!searchButton.isEnabled()) return;
        query = queryInput.getText().toString().trim();
        if (query.isEmpty()) { setStatus("请输入片名"); queryInput.requestFocus(); return; }
        JSONArray enabled = new JSONArray();
        for (int i = 0; i < selectedSources.length; i++) if (selectedSources[i]) enabled.put(sources.optJSONObject(i));
        if (enabled.length() == 0) { showSources(); return; }
        try { searchHistory.add(client.getBaseUrl(), query); renderSearchHistory(); }
        catch (Exception error) { toast("本次搜索仍会继续，但最近搜索暂时无法保存。"); }
        hideKeyboard();
        searchButton.setEnabled(false);
        setStatus("正在搜索，请稍候…");
        final String keyword = query;
        final ApiClient requestClient = client;
        async(() -> requestClient.search(keyword, enabled), result -> {
            movies.clear();
            resultPosition = 0;
            JSONArray list = result.optJSONArray("list");
            if (list != null) for (int i = 0; i < Math.min(list.length(), 1500); i++) {
                JSONObject movie = list.optJSONObject(i);
                if (movie != null) movies.add(movie);
            }
            ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
            String countLabel = movies.size() + " 条结果 · 确认选集 · 长按确认收藏或取消";
            resultCount.setText(countLabel);
            JSONArray failures = result.optJSONArray("failures");
            setStatus(failures != null && failures.length() > 0 ? failures.length() + " 个片源未能返回；其他结果仍可选择。" : movies.isEmpty() ? "没有找到结果，换个关键词或片源试试。" : "方向键选择内容，确认键进入选集");
            searchButton.setEnabled(true);
            if (!movies.isEmpty()) focusItem(resultGrid, 0);
        });
    }

    private void showSources() {
        String[] names = new String[sources.length()];
        final boolean[] updated = selectedSources.clone();
        for (int i = 0; i < names.length; i++) names[i] = sources.optJSONObject(i).optString("name", "片源 " + (i + 1));
        new AlertDialog.Builder(this).setTitle("参与搜索的片源")
            .setMultiChoiceItems(names, updated, (dialog, which, checked) -> updated[which] = checked)
            .setPositiveButton("保存", (dialog, which) -> {
                boolean any = false;
                for (boolean selected : updated) any |= selected;
                if (any) selectedSources = updated; else toast("至少保留一个片源");
            }).setNegativeButton("取消", null).show();
    }

    private void searchKeyword(String keyword) {
        if (state != HOME || searchButton == null || !searchButton.isEnabled()) return;
        queryInput.setText(keyword);
        search();
    }

    private void renderSearchHistory() {
        if (recentSearches == null || client == null) return;
        recentSearches.removeAllViews();
        List<String> words = searchHistory.list(client.getBaseUrl());
        recentSearches.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        if (words.isEmpty()) return;
        recentSearches.addView(text("最近搜索", 15, MUTED), new LinearLayout.LayoutParams(dp(78), -2));
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = row();
        for (int i = 0; i < Math.min(4, words.size()); i++) {
            final String word = words.get(i);
            Button chip = button(word, v -> searchKeyword(word));
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(155), dp(46));
            params.rightMargin = dp(8);
            chips.addView(chip, params);
        }
        scroll.addView(chips);
        recentSearches.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));
        recentSearches.addView(button("全部记录", v -> showAllSearchHistory()));
        recentSearches.addView(button("清空历史", v -> confirmClearSearchHistory()));
    }

    private void showAllSearchHistory() {
        final List<String> words = searchHistory.list(client.getBaseUrl());
        new AlertDialog.Builder(this).setTitle("最近搜索")
            .setItems(words.toArray(new String[0]), (dialog, which) -> {
                final String word = words.get(which);
                new AlertDialog.Builder(this).setTitle(word)
                    .setItems(new String[]{"搜索该片名", "删除这条记录"}, (action, selected) -> {
                        if (selected == 0) searchKeyword(word);
                        else {
                            try { searchHistory.remove(client.getBaseUrl(), word); renderSearchHistory(); }
                            catch (Exception error) { toast("最近搜索暂时无法删除，请重试。"); }
                        }
                    }).setNegativeButton("取消", null).show();
            }).setNegativeButton("关闭", null).show();
    }

    private void confirmClearSearchHistory() {
        final String origin = client.getBaseUrl();
        new AlertDialog.Builder(this).setTitle("清空最近搜索？")
            .setMessage("删除此服务器的最近搜索关键词，不影响观看记录。")
            .setPositiveButton("清空", (dialog, which) -> {
                try { searchHistory.clear(origin); renderSearchHistory(); }
                catch (Exception error) { toast("最近搜索暂时无法清空，请重试。"); }
            }).setNegativeButton("取消", null).show();
    }

    private void updateFavoriteIds(List<JSONObject> saved) {
        favoriteIds.clear();
        for (JSONObject movie : saved) favoriteIds.add(WatchHistory.identity(movie));
    }

    private boolean isFavorite(JSONObject movie) {
        return favoriteIds.contains(WatchHistory.identity(movie));
    }

    private String favoriteLabel(JSONObject movie) {
        return isFavorite(movie) ? "取消收藏" : "加入收藏";
    }

    private boolean active(ApiClient session) {
        return session == client && !isFinishing() && !isDestroyed();
    }

    private void toggleFavorite(JSONObject movie) {
        final ApiClient session = client;
        final String origin = session.getBaseUrl();
        final boolean add = !isFavorite(movie);
        HISTORY_IO.execute(() -> {
            try {
                if (add) favorites.add(origin, movie);
                else favorites.remove(origin, movie);
                final List<JSONObject> updated = favorites.list(origin);
                handler.post(() -> {
                    if (!active(session)) return;
                    updateFavoriteIds(updated);
                    if (state == DETAIL && favoriteButton != null) favoriteButton.setText(favoriteLabel(selectedMovie));
                    if (state == HOME) ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
                    if (state == WATCH_HISTORY || state == FAVORITES) showLibrary(state);
                    toast(add ? "已加入我的收藏" : "已取消收藏");
                });
            } catch (RuntimeException error) {
                handler.post(() -> { if (active(session)) toast(error.getMessage()); });
            }
        });
    }

    private void enterLibrary(int screen) {
        libraryPosition = 0;
        librarySelection = "";
        hideKeyboard();
        showLibrary(screen);
    }

    private void showLibrary(int screen) {
        final int ticket = ++generation;
        state = screen;
        releasePlayer();
        basePage();
        final ApiClient session = client;
        final String origin = session.getBaseUrl();
        page.addView(text(screen == FAVORITES ? "正在读取收藏…" : "正在读取观看记录…", 23, MUTED));
        HISTORY_IO.execute(() -> {
            List<JSONObject> saved = favorites.list(origin);
            List<LibraryEntry> entries = screen == FAVORITES
                    ? LibraryEntry.fromFavorites(saved, watchHistory.listWithFavorites(origin))
                    : LibraryEntry.fromHistory(watchHistory.list(origin));
            handler.post(() -> {
                if (ticket != generation || !active(session)) return;
                updateFavoriteIds(saved);
                renderLibrary(screen, entries);
            });
        });
    }

    private void renderLibrary(int screen, List<LibraryEntry> entries) {
        boolean saved = screen == FAVORITES;
        basePage();
        LinearLayout header = row();
        TextView title = text(saved ? "我的收藏" : "最近观看", 29, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button clear = button(saved ? "清空收藏" : "清空观看记录", v -> confirmClearLibrary(screen));
        clear.setEnabled(!entries.isEmpty());
        clear.setAlpha(entries.isEmpty() ? 0.45f : 1f);
        header.addView(clear);
        Button back = button("返回首页", v -> showHome(screen));
        LinearLayout.LayoutParams margin = new LinearLayout.LayoutParams(-2, -2);
        margin.leftMargin = dp(10);
        header.addView(back, margin);
        page.addView(header);
        if (entries.isEmpty()) {
            page.addView(text(saved ? "暂无收藏" : "暂无观看记录", 23, MUTED), spaced(-1, 80));
            statusText = text(saved ? "在选集页选择「加入收藏」，或在搜索结果上长按确认键。" : "开始播放后会自动保存集数和位置。", 16, MUTED);
            page.addView(statusText);
            back.requestFocus();
            return;
        }
        page.addView(text(saved ? entries.size() + " 部 · 按收藏时间排列 · 确认续播或选集"
                : entries.size() + " 部 · 选择记录继续观看 · 长按确认键可收藏", 16, MUTED));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(12));
        list.setPadding(dp(4), dp(10), dp(4), dp(10));
        list.setClipToPadding(false);
        list.setSelector(android.R.color.transparent);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return entries.size(); }
            public Object getItem(int position) { return entries.get(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View recycled, ViewGroup parent) {
                LibraryEntry entry = entries.get(position);
                JSONObject record = entry.progress, movie = entry.movie;
                LinearLayout cell = row();
                cell.setPadding(dp(18), dp(10), dp(18), dp(10));
                LinearLayout info = vertical();
                cell.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
                cell.setBackground(focusBackground());
                String episode = record == null ? "" : " · 第 " + (record.optInt("episodeIndex") + 1) + " 集";
                TextView heading = text(movie.optString("name") + episode, 22, Color.WHITE);
                heading.setSingleLine(true);
                heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(heading);
                String progress = movie.optString("remarks");
                if (progress.isEmpty()) progress = "尚未观看";
                if (record != null) {
                    if (record.optBoolean("finished")) progress = saved ? "本集已看完 · 有下一集时继续" : "已看完 · 可从头播放";
                    else progress = "上次看到 " + formatTime(record.optLong("positionMs")) + " / "
                            + (record.optLong("durationMs") > 0 ? formatTime(record.optLong("durationMs")) : "--:--");
                }
                String badge = !saved && isFavorite(movie) ? "已收藏 · " : "";
                TextView summary = text(badge + movie.optString("sourceName") + " · " + progress, 16, ACCENT);
                summary.setSingleLine(true);
                info.addView(summary);
                boolean finished = record != null && record.optBoolean("finished");
                String action = record == null ? "选择集数" : finished ? (saved ? "查看后续" : "重新播放") : "继续观看";
                LinearLayout cue = vertical();
                TextView hint = text(action + "  ›", 17, Color.WHITE);
                hint.setGravity(Gravity.END);
                cue.addView(hint, full(-2));
                if (record != null && !finished && record.optLong("durationMs") > 0) {
                    ProgressBar bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(1000);
                    bar.setProgress((int) Math.min(1000, 1000.0 * record.optLong("positionMs") / record.optLong("durationMs")));
                    bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
                    cue.addView(bar, full(10));
                }
                cell.addView(cue, new LinearLayout.LayoutParams(dp(128), -2));
                return cell;
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            LibraryEntry entry = entries.get(position);
            rememberRow(position, entry);
            openMovie(entry.movie, entry.progress);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            LibraryEntry entry = entries.get(position);
            rememberRow(position, entry);
            libraryActions(entry);
            return true;
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        statusText = text("长按确认键可管理收藏、选集或重新搜索 · 返回键回首页", 14, MUTED);
        page.addView(statusText);
        int target = Math.min(libraryPosition, entries.size() - 1);
        for (int i = 0; i < entries.size(); i++) {
            if (librarySelection.equals(WatchHistory.identity(entries.get(i).movie))) { target = i; break; }
        }
        focusItem(list, target);
    }

    // A pointer click leaves ListView in touch mode even when it owns focus.
    // Select the row after attachment so the first remote OK opens that item.
    private void focusItem(android.widget.AbsListView list, int position) {
        list.post(() -> {
            if (!list.isAttachedToWindow()) return;
            list.requestFocusFromTouch();
            list.setSelection(position);
        });
    }

    private void rememberRow(int position, LibraryEntry entry) {
        libraryPosition = position;
        librarySelection = WatchHistory.identity(entry.movie);
    }

    private void libraryActions(LibraryEntry entry) {
        JSONObject movie = entry.movie;
        List<String> actions = new ArrayList<>();
        actions.add(favoriteLabel(movie));
        actions.add("选择集数");
        actions.add("重新搜索");
        if (entry.progress != null) actions.add("删除观看记录");
        new AlertDialog.Builder(this).setTitle(movie.optString("name"))
            .setItems(actions.toArray(new String[0]), (dialog, which) -> {
                if (which == 0) toggleFavorite(movie);
                else if (which == 1) openMovie(movie, null);
                else if (which == 2) searchAgain(movie);
                else new AlertDialog.Builder(this).setTitle("删除这条观看记录？")
                    .setMessage("将清除这部影片的续播位置，保留收藏。")
                    .setPositiveButton("删除", (d, n) -> deleteFromLibrary(WATCH_HISTORY, movie))
                    .setNegativeButton("取消", null).show();
            }).setNegativeButton("取消", null).show();
    }

    private void searchAgain(JSONObject movie) {
        showHome();
        searchKeyword(movie.optString("name"));
    }

    private void confirmClearLibrary(int screen) {
        boolean saved = screen == FAVORITES;
        new AlertDialog.Builder(this).setTitle(saved ? "清空收藏？" : "清空观看记录？")
            .setMessage(saved ? "移除此服务器的全部收藏，保留最近观看列表中的记录和位置。"
                    : "删除此服务器的全部观看记录和续播位置，保留收藏和最近搜索。")
            .setPositiveButton("清空", (dialog, which) -> deleteFromLibrary(screen, null))
            .setNegativeButton("取消", null).show();
    }

    private void deleteFromLibrary(int screen, JSONObject movie) {
        final ApiClient session = client;
        final String origin = session.getBaseUrl();
        HISTORY_IO.execute(() -> {
            try {
                if (screen == FAVORITES) favorites.clear(origin);
                else if (movie == null) watchHistory.clear(origin);
                else watchHistory.remove(origin, movie.optString("sourceKey"), movie.optString("vodId"));
                handler.post(() -> {
                    if (!active(session)) return;
                    if (screen == FAVORITES) favoriteIds.clear();
                    if (state == WATCH_HISTORY || state == FAVORITES) showLibrary(state);
                    else if (state == HOME) ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
                });
            } catch (RuntimeException error) {
                handler.post(() -> { if (active(session)) toast("暂时无法删除，请重试。"); });
            }
        });
    }

    private JSONObject sourceForMovie(JSONObject movie) {
        JSONObject matchingName = null;
        for (int i = 0; i < sources.length(); i++) {
            JSONObject source = sources.optJSONObject(i);
            if (source == null) continue;
            boolean nameMatches = source.optString("name").equals(movie.optString("sourceName"));
            if (source.optString("key").equals(movie.optString("sourceKey")) && nameMatches) return source;
            // Fall back by name only on legacy servers that supply no source keys.
            if (nameMatches && source.optString("key").isEmpty()) matchingName = source;
        }
        return matchingName;
    }

    private void validateEpisodes() throws Exception {
        if (episodes == null || episodes.length() == 0) throw new Exception("此来源没有可播放的集数，请换一个来源");
        for (int i = 0; i < episodes.length(); i++) {
            java.net.URI uri = new java.net.URI(episodes.optString(i));
            if (uri.getHost() == null || uri.getRawUserInfo() != null
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) throw new Exception("此来源返回了不支持的播放地址，请更换来源");
        }
    }

    private String qualityLabel() {
        String mode = playbackPreferences.qualityMode();
        return "smooth".equals(mode) ? "流畅优先" : "quality".equals(mode) ? "画质优先" : "原片源 / 自动";
    }

    private void applyPlaybackPreferences() {
        if (player != null) {
            player.setTrackSelectionParameters(playbackPreferences.parameters());
            player.setPlaybackSpeed(playbackPreferences.playbackSpeed());
            player.setPauseAtEndOfMediaItems(!playbackPreferences.autoNextEnabled());
        }
    }

    private void showPlaybackSettings() {
        LinearLayout settings = vertical();
        settings.setPadding(dp(24), dp(8), dp(24), dp(12));
        CheckBox autoNext = new CheckBox(this);
        autoNext.setText("播完自动下一集");
        autoNext.setTextSize(20);
        autoNext.setTextColor(Color.WHITE);
        autoNext.setBackground(focusBackground());
        autoNext.setChecked(playbackPreferences.autoNextEnabled());
        autoNext.setPadding(dp(12), dp(12), dp(12), dp(12));
        autoNext.setOnCheckedChangeListener((view, enabled) -> {
            try { playbackPreferences.setAutoNextEnabled(enabled); applyPlaybackPreferences(); }
            catch (Exception error) { toast("联播设置暂时无法保存，请重试。"); }
        });
        settings.addView(autoNext, spaced(-1, 54));
        CheckBox subtitles = new CheckBox(this);
        subtitles.setText("开启片源字幕");
        subtitles.setTextSize(20);
        subtitles.setTextColor(Color.WHITE);
        subtitles.setBackground(focusBackground());
        subtitles.setChecked(playbackPreferences.subtitlesEnabled());
        subtitles.setPadding(dp(12), dp(12), dp(12), dp(12));
        subtitles.setOnCheckedChangeListener((view, enabled) -> {
            try { playbackPreferences.setSubtitlesEnabled(enabled); applyPlaybackPreferences(); }
            catch (Exception error) { toast("字幕设置暂时无法保存，请重试。"); }
        });
        settings.addView(subtitles, spaced(-1, 54));
        Button quality = button("画质策略：" + qualityLabel(), null);
        quality.setOnClickListener(view -> {
            String[] labels = {"原片源 / 自动", "流畅优先（最高 720p / 约 2.5 Mbps）", "画质优先（最高可用画质）"};
            String[] modes = {"auto", "smooth", "quality"};
            int selected = "smooth".equals(playbackPreferences.qualityMode()) ? 1 : "quality".equals(playbackPreferences.qualityMode()) ? 2 : 0;
            new AlertDialog.Builder(this).setTitle("画质策略").setSingleChoiceItems(labels, selected, (dialog, which) -> {
                try {
                    playbackPreferences.setQualityMode(modes[which]);
                    applyPlaybackPreferences();
                    String label = "画质策略：" + qualityLabel();
                    quality.setText(label);
                } catch (Exception error) { toast("画质设置暂时无法保存，请重试。"); }
                dialog.dismiss();
            }).setNegativeButton("取消", null).show();
        });
        settings.addView(quality, spaced(-1, 48));
        Button speed = button("播放倍速：" + playbackPreferences.playbackSpeed() + "×", null);
        speed.setOnClickListener(view -> {
            float[] rates = PlaybackPreferences.playbackSpeeds();
            String[] labels = new String[rates.length];
            int selected = 0;
            for (int i = 0; i < rates.length; i++) {
                labels[i] = rates[i] + "×";
                if (rates[i] == playbackPreferences.playbackSpeed()) selected = i;
            }
            new AlertDialog.Builder(this).setTitle("播放倍速").setSingleChoiceItems(labels, selected, (dialog, which) -> {
                try {
                    playbackPreferences.setPlaybackSpeed(rates[which]);
                    applyPlaybackPreferences();
                    String label = "播放倍速：" + labels[which];
                    speed.setText(label);
                } catch (RuntimeException error) { toast("倍速设置暂时无法保存，请重试。"); }
                dialog.dismiss();
            }).setNegativeButton("取消", null).show();
        });
        settings.addView(speed, spaced(-1, 48));
        if (player != null) {
            boolean hasText = false;
            for (androidx.media3.common.Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() == C.TRACK_TYPE_TEXT) hasText = true;
            }
            settings.addView(text(hasText ? "当前片源检测到字幕轨。" : "当前片源暂未检测到可切换的字幕轨。", 14, ACCENT));
            androidx.media3.common.Format video = player.getVideoFormat();
            if (video != null && video.width > 0 && video.height > 0) settings.addView(text("当前播放：" + video.width + " × " + video.height, 14, ACCENT));
        }
        settings.addView(text("字幕和画质取决于片源。硬字幕无法关闭。", 15, MUTED));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(settings);
        new AlertDialog.Builder(this).setTitle("播放设置").setView(scroll).setPositiveButton("完成", null).show();
    }

    private void confirmDisconnect() {
        new AlertDialog.Builder(this).setTitle("连接设置")
            .setMessage("返回登录页可修改服务器地址、管理记住的密码；已记住的密码会自动填入。")
            .setPositiveButton("修改地址 / 重新登录", (dialog, which) -> showLogin(null))
            .setNeutralButton("关于", (dialog, which) -> new AlertDialog.Builder(this)
                .setTitle("LibreTV 客厅版 " + BuildConfig.VERSION_NAME)
                .setMessage("独立电视客户端，通过你的 LibreTV 服务搜索与选集。\n\n原生播放器：AndroidX Media3 1.8.1（Apache 2.0）。\n\n遥控器：左右快退/快进，确认暂停/播放，上键或菜单键选集及切换线路。\n\n不附带内容或账号；兼容性取决于电视系统和视频格式。")
                .setPositiveButton("知道了", null).show())
            .setNegativeButton("取消", null).show();
    }

    private void openMovie(JSONObject movie, JSONObject progress) {
        JSONObject source = sourceForMovie(movie);
        if (source == null) {
            new AlertDialog.Builder(this).setTitle("原片源已不可用").setMessage(movie.optString("name"))
                    .setPositiveButton("重新搜索", (d, n) -> searchAgain(movie))
                    .setNegativeButton("取消", null).show();
            return;
        }
        final int parent = state;
        final ApiClient session = client;
        final LibraryEntry entry = new LibraryEntry(movie, progress);
        setStatus(progress == null ? "正在读取选集…" : "正在读取续播信息…");
        async(() -> session.detail(source, movie.optString("vodId")), value -> {
            detail = value;
            episodes = value.optJSONArray("episodes");
            validateEpisodes();
            detailParent = parent;
            selectedMovie = movie;
            int index = entry.resumeIndex(episodes.length(), parent == FAVORITES);
            if (index < 0) {
                if (progress != null && entry.resumeIndex(episodes.length(), false) < 0) {
                    toast("原集数已不可用，请重新选集");
                }
                showDetail();
            } else {
                playFromEntry(entry, index);
            }
        });
    }

    private void playFromEntry(LibraryEntry entry, int index) {
        episodeIndex = index;
        resumePosition = entry.positionFor(index);
        resumePlay = true;
        proxyPlayback = false;
        showPlayback();
    }

    private void returnFromDetail() {
        if (detailParent == HOME) showHome();
        else showLibrary(detailParent);
    }

    private void showDetail() {
        final int ticket = ++generation;
        state = DETAIL;
        releasePlayer();
        basePage();
        page.addView(text("正在读取选集与续播位置…", 23, MUTED));
        final String origin = client.getBaseUrl();
        final JSONObject movie = selectedMovie;
        final String sourceKey = movie.optString("sourceKey"), vodId = movie.optString("vodId");
        HISTORY_IO.execute(() -> {
            final JSONObject previous = WatchHistory.sanitizeMovie(movie) == null ? null
                    : watchHistory.find(origin, sourceKey, vodId);
            handler.post(() -> {
                if (ticket == generation && state == DETAIL && client != null && origin.equals(client.getBaseUrl()) && !isFinishing() && !isDestroyed()) renderDetail(previous);
            });
        });
    }

    private void renderDetail(JSONObject previous) {
        basePage();
        LinearLayout header = row();
        JSONObject info = detail == null ? null : detail.optJSONObject("videoInfo");
        String title = selectedMovie.optString("name", info == null ? "选集" : info.optString("title", "选集"));
        TextView heading = text(title, 29, Color.WHITE);
        heading.setMaxLines(2);
        heading.setTypeface(null, Typeface.BOLD);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        favoriteButton = button(favoriteLabel(selectedMovie), v -> toggleFavorite(selectedMovie));
        header.addView(favoriteButton);
        String backLabel = detailParent == FAVORITES ? "返回收藏" : detailParent == WATCH_HISTORY ? "返回观看记录" : "返回结果";
        LinearLayout.LayoutParams margin = new LinearLayout.LayoutParams(-2, -2);
        margin.leftMargin = dp(10);
        header.addView(button(backLabel, v -> returnFromDetail()), margin);
        page.addView(header);
        page.addView(text(selectedMovie.optString("sourceName") + "  ·  " + episodes.length() + " 集  ·  "
            + selectedMovie.optString("year") + " " + selectedMovie.optString("area"), 17, ACCENT));
        if (info != null && !info.optString("desc").isEmpty()) {
            TextView description = text(info.optString("desc").replaceAll("<[^>]*>", "").replace("&nbsp;", " "), 16, MUTED);
            description.setMaxLines(2);
            page.addView(description);
        }
        page.addView(text("选择集数即可全屏播放", 19, Color.WHITE), spaced(-1, -2));
        LibraryEntry entry = new LibraryEntry(selectedMovie, previous);
        int savedIndex = entry.resumeIndex(episodes.length(), false);
        if (savedIndex >= 0 && entry.positionFor(savedIndex) > 0) {
            page.addView(button("继续观看 第 " + (savedIndex + 1) + " 集（" + formatTime(entry.positionFor(savedIndex)) + "）",
                view -> playFromEntry(entry, savedIndex)), spaced(-1, 46));
        }
        GridView grid = new GridView(this);
        grid.setNumColumns(6);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(12));
        grid.setPadding(dp(4), dp(4), dp(4), dp(4));
        grid.setClipToPadding(false);
        grid.setSelector(android.R.color.transparent);
        grid.setAdapter(new BaseAdapter() {
            public int getCount() { return episodes.length(); }
            public Object getItem(int position) { return episodes.optString(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View convert, ViewGroup parent) {
                TextView cell = text("第 " + (position + 1) + " 集", 20, Color.WHITE);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(8), dp(15), dp(8), dp(15));
                cell.setBackground(focusBackground());
                cell.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp(62)));
                return cell;
            }
        });
        grid.setOnItemClickListener((parent, view, position, id) -> playFromEntry(entry, position));
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        statusText = text("方向键选择集数 · 确认播放 · " + backLabel, 14, MUTED);
        page.addView(statusText);
        focusItem(grid, Math.max(0, savedIndex));
    }

    private class MovieAdapter extends BaseAdapter {
        public int getCount() { return movies.size(); }
        public Object getItem(int position) { return movies.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convert, ViewGroup parent) {
            JSONObject movie = movies.get(position);
            LinearLayout cell = vertical();
            cell.setPadding(dp(16), dp(12), dp(16), dp(12));
            cell.setBackground(focusBackground());
            cell.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp(126)));
            TextView title = text(movie.optString("name", "未命名"), 21, Color.WHITE);
            title.setTypeface(null, Typeface.BOLD);
            title.setMaxLines(2);
            cell.addView(title, new LinearLayout.LayoutParams(-1, 0, 1));
            TextView source = text((isFavorite(movie) ? "已收藏  ·  " : "")
                    + movie.optString("sourceName") + "  ·  " + movie.optString("year"), 14, ACCENT);
            source.setSingleLine(true);
            cell.addView(source);
            TextView remarks = text(movie.optString("remarks", movie.optString("typeName")), 13, MUTED);
            remarks.setSingleLine(true);
            cell.addView(remarks);
            return cell;
        }
    }

    private void showPlayback() {
        generation++;
        state = PLAYING;
        pausedAtEpisodeEnd = false;
        hasPlaybackError = false;
        lastWatchSaveElapsed = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setFocusable(true);
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));
        playbackHud = vertical();
        playbackHud.setPadding(dp(38), dp(16), dp(38), dp(18));
        playbackHud.setBackgroundColor(0xD9101828);
        playbackTitle = text("", 23, Color.WHITE);
        playbackHud.addView(playbackTitle);
        playbackTime = text("正在准备…", 16, ACCENT);
        playbackHud.addView(playbackTime);
        playbackProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        playbackProgress.setMax(1000);
        playbackHud.addView(playbackProgress, full(7));
        LinearLayout controls = row();
        previousEpisodeButton = button("上一集", view -> playEpisode(episodeIndex - 1));
        playPauseButton = button("暂停", view -> togglePlayback());
        nextEpisodeButton = button("下一集", view -> playEpisode(episodeIndex + 1));
        Button settingsButton = button("播放设置", view -> showPlaybackSettings());
        Button[] playbackButtons = {previousEpisodeButton, playPauseButton, nextEpisodeButton, settingsButton};
        for (Button control : playbackButtons) {
            control.setId(View.generateViewId());
            control.setOnFocusChangeListener((view, focused) -> { if (focused) showHud(); });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1);
            params.setMargins(dp(4), dp(6), dp(4), dp(4));
            controls.addView(control, params);
        }
        playbackHud.addView(controls);
        playbackHud.addView(text("确认：暂停 / 播放    左右：快退 / 快进 10 秒    下键：播放按钮    上键 / 菜单：选集和线路    返回：退出播放", 14, MUTED));
        FrameLayout.LayoutParams hudParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(playbackHud, hudParams);
        playbackLoading = new ProgressBar(this);
        FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER);
        root.addView(playbackLoading, loadingParams);
        setContentView(root);
        immersive();
        playerView.requestFocusFromTouch();
        if (!activityStopped) createPlayer();
        showHud();
    }

    private MediaItem mediaItem(int index) {
        String original = episodes.optString(index);
        String url = proxyPlayback ? client.proxyUrl(original) : original;
        MediaItem.Builder item = new MediaItem.Builder().setUri(url).setMediaId(Integer.toString(index));
        String path = android.net.Uri.parse(original).getPath();
        boolean nativeVideo = path != null && path.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mov|webm|mkv|ts|flv)$");
        if (!nativeVideo) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        return item.build();
    }

    private void createPlayer() {
        if (client == null || state != PLAYING || player != null) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final ApiClient playbackClient = client;
        DefaultDataSource.Factory dataSource = new DefaultDataSource.Factory(this, () -> new ScopedHttpDataSource(playbackClient));
        player = new ExoPlayer.Builder(this).setMediaSourceFactory(new DefaultMediaSourceFactory(dataSource))
            .setSeekBackIncrementMs(10000).setSeekForwardIncrementMs(10000)
            .setPauseAtEndOfMediaItems(!playbackPreferences.autoNextEnabled()).build();
        playerView.setPlayer(player);
        player.setRepeatMode(Player.REPEAT_MODE_OFF);
        applyPlaybackPreferences();
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int value) {
                if (playbackLoading != null) playbackLoading.setVisibility(value == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
                if (value == Player.STATE_ENDED) showHud();
                updatePlaybackControls();
                if (value == Player.STATE_READY || value == Player.STATE_ENDED) saveWatchProgress(true);
            }
            @Override public void onMediaItemTransition(MediaItem item, int reason) {
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) pausedAtEpisodeEnd = false;
                if (player != null) episodeIndex = player.getCurrentMediaItemIndex();
                updatePlaybackControls();
                saveWatchProgress(true);
                showHud();
            }
            @Override public void onIsPlayingChanged(boolean playing) { showHud(); if (!playing) saveWatchProgress(true); }
            @Override public void onPlayWhenReadyChanged(boolean ready, int reason) {
                updatePlaybackControls();
                if (!ready && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    pausedAtEpisodeEnd = true;
                    updatePlaybackControls();
                    showHud();
                    saveWatchProgress(true);
                }
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (activityStopped || state != PLAYING || hasPlaybackError) return;
                if (!proxyPlayback) {
                    resumePosition = player == null ? 0 : player.getCurrentPosition();
                    proxyPlayback = true;
                    resumePlay = true;
                    toast("直连失败，正在尝试通过服务器代理");
                    releasePlayer();
                    createPlayer();
                } else {
                    hasPlaybackError = true;
                    playbackLoading.setVisibility(View.GONE);
                    new AlertDialog.Builder(MainActivity.this).setTitle("此来源暂时无法播放")
                        .setMessage("可能是片源不可用、网络受限，或电视不支持该视频编码。请重试或返回更换来源。\n\n错误代码：" + error.errorCode)
                        .setPositiveButton("重试", (dialog, which) -> {
                            if (player != null) {
                                episodeIndex = Math.max(0, player.getCurrentMediaItemIndex());
                                resumePosition = Math.max(0, player.getCurrentPosition());
                                resumePlay = player.getPlayWhenReady();
                            }
                            hasPlaybackError = false;
                            releasePlayer();
                            createPlayer();
                        })
                        .setNegativeButton("返回选集", (dialog, which) -> showDetail()).show();
                }
            }
        });
        List<MediaItem> playlist = new ArrayList<>();
        for (int i = 0; i < episodes.length(); i++) playlist.add(mediaItem(i));
        player.setMediaItems(playlist, episodeIndex, resumePosition);
        player.prepare();
        player.setPlayWhenReady(resumePlay);
        handler.removeCallbacks(playbackTick);
        handler.post(playbackTick);
    }

    private final Runnable playbackTick = new Runnable() {
        @Override public void run() {
            if (state != PLAYING || player == null) return;
            long duration = player.getDuration();
            long position = player.getCurrentPosition();
            String title = selectedMovie.optString("name") + "  ·  第 " + (episodeIndex + 1) + " 集  ·  " + (proxyPlayback ? "服务器代理" : "直连");
            float speed = player.getPlaybackParameters().speed;
            if (speed != 1f) title += "  ·  " + speed + "×";
            String time = (player.isPlaying() ? "" : "已暂停  ") + formatTime(position) + " / " + (duration > 0 ? formatTime(duration) : "--:--");
            if (!playbackTitle.getText().toString().equals(title)) playbackTitle.setText(title);
            if (!playbackTime.getText().toString().equals(time)) playbackTime.setText(time);
            int progress = duration > 0 ? (int) Math.min(1000, position * 1000 / duration) : 0;
            if (playbackProgress.getProgress() != progress) playbackProgress.setProgress(progress);
            updatePlaybackControls();
            if (System.currentTimeMillis() > hudDeadline && player.isPlaying() && !playbackHud.hasFocus()) playbackHud.setVisibility(View.GONE);
            saveWatchProgress(false);
            handler.postDelayed(this, 500);
        }
    };

    private String formatTime(long milliseconds) {
        long seconds = Math.max(0, milliseconds) / 1000;
        return seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            : String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private void showHud() {
        hudDeadline = System.currentTimeMillis() + 4500;
        if (playbackHud != null) playbackHud.setVisibility(View.VISIBLE);
    }

    private void updatePlaybackControls() {
        if (player == null || previousEpisodeButton == null || nextEpisodeButton == null || playPauseButton == null) return;
        boolean hasPrevious = episodeIndex > 0;
        boolean hasNext = episodeIndex + 1 < episodes.length();
        boolean restoreFocus = (previousEpisodeButton.hasFocus() && !hasPrevious) || (nextEpisodeButton.hasFocus() && !hasNext);
        previousEpisodeButton.setEnabled(hasPrevious);
        previousEpisodeButton.setAlpha(hasPrevious ? 1f : 0.4f);
        nextEpisodeButton.setEnabled(hasNext);
        nextEpisodeButton.setAlpha(hasNext ? 1f : 0.4f);
        String label = pausedAtEpisodeEnd || player.getPlaybackState() == Player.STATE_ENDED ? "重新播放" : player.getPlayWhenReady() ? "暂停" : "播放";
        if (!playPauseButton.getText().toString().equals(label)) playPauseButton.setText(label);
        if (restoreFocus) playPauseButton.requestFocus();
    }

    private void togglePlayback() {
        if (player == null) return;
        if (pausedAtEpisodeEnd || player.getPlaybackState() == Player.STATE_ENDED || !player.getPlayWhenReady()) startPlayback();
        else player.pause();
        updatePlaybackControls();
        showHud();
    }

    private void startPlayback() {
        if (player == null) return;
        boolean atEnd = pausedAtEpisodeEnd || player.getPlaybackState() == Player.STATE_ENDED
            || (!playbackPreferences.autoNextEnabled() && player.getDuration() > 0 && player.getCurrentPosition() >= player.getDuration());
        if (atEnd) {
            pausedAtEpisodeEnd = false;
            player.seekTo(player.getCurrentMediaItemIndex(), 0);
        }
        player.play();
    }

    private void playEpisode(int index) {
        if (player == null) return;
        if (index < 0) { toast("已经是第一集"); return; }
        if (index >= episodes.length()) { toast("已经是最后一集"); return; }
        saveWatchProgress(true);
        pausedAtEpisodeEnd = false;
        player.seekTo(index, 0);
        episodeIndex = index;
        player.play();
        saveWatchProgress(true);
        updatePlaybackControls();
        showHud();
    }

    private void playbackMenu() {
        if (player == null) return;
        showHud();
        String[] options = {"上一集", "下一集", "选择集数", proxyPlayback ? "切换为直接播放" : "切换为服务器代理", "播放设置", "从头播放本集", favoriteLabel(selectedMovie), "返回选集"};
        new AlertDialog.Builder(this).setTitle("播放选项").setItems(options, (dialog, which) -> {
            if (player == null) return;
            if (which == 0) {
                playEpisode(episodeIndex - 1);
            } else if (which == 1) {
                playEpisode(episodeIndex + 1);
            } else if (which == 2) {
                String[] labels = new String[episodes.length()];
                for (int i = 0; i < labels.length; i++) labels[i] = "第 " + (i + 1) + " 集";
                new AlertDialog.Builder(this).setTitle("选择集数").setSingleChoiceItems(labels, episodeIndex, (choice, index) -> {
                    playEpisode(index);
                    choice.dismiss();
                }).setNegativeButton("取消", null).show();
            } else if (which == 3) {
                resumePosition = player.getCurrentPosition();
                resumePlay = player.getPlayWhenReady();
                proxyPlayback = !proxyPlayback;
                hasPlaybackError = false;
                releasePlayer();
                createPlayer();
            } else if (which == 4) showPlaybackSettings();
            else if (which == 5) { pausedAtEpisodeEnd = false; player.seekTo(0); player.play(); }
            else if (which == 6) toggleFavorite(selectedMovie);
            else showDetail();
        }).setNegativeButton("取消", null).show();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (state == PLAYING && player != null && event.getAction() == KeyEvent.ACTION_DOWN) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    if (playbackHud != null && playbackHud.hasFocus()) return super.dispatchKeyEvent(event);
                    togglePlayback(); return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    togglePlayback(); return true;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (playbackHud != null && playbackHud.hasFocus()) return super.dispatchKeyEvent(event);
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    pausedAtEpisodeEnd = false;
                    player.seekTo(Math.max(0, player.getCurrentPosition() - 10000)); showHud(); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (playbackHud != null && playbackHud.hasFocus()) return super.dispatchKeyEvent(event);
                    // Continue with the same seek action as the dedicated media key.
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    pausedAtEpisodeEnd = false;
                    long target = player.getCurrentPosition() + 10000;
                    if (player.getDuration() > 0) target = Math.min(target, player.getDuration());
                    player.seekTo(target); showHud(); return true;
                case KeyEvent.KEYCODE_MENU:
                    if (event.getRepeatCount() == 0) playbackMenu(); return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (playbackHud != null && playbackHud.hasFocus()) {
                        playerView.requestFocusFromTouch(); showHud(); return true;
                    }
                    if (event.getRepeatCount() == 0) playbackMenu(); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    showHud();
                    if (playPauseButton != null) playPauseButton.requestFocus();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    if (event.getRepeatCount() == 0) playEpisode(episodeIndex - 1); return true;
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    if (event.getRepeatCount() == 0) playEpisode(episodeIndex + 1); return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    startPlayback(); return true;
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    player.pause(); return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void releasePlayer() {
        handler.removeCallbacks(playbackTick);
        if (player != null) {
            saveWatchProgress(true);
            if (playerView != null) playerView.setPlayer(null);
            player.release();
            player = null;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void saveWatchProgress(boolean force) {
        if (player == null || client == null || selectedMovie == null) return;
        long position = Math.max(0, player.getCurrentPosition());
        long duration = player.getDuration() > 0 ? player.getDuration() : 0;
        int playbackState = player.getPlaybackState();
        if (playbackState != Player.STATE_READY && playbackState != Player.STATE_ENDED && position == 0) return;
        long elapsed = android.os.SystemClock.elapsedRealtime();
        if (!force && elapsed - lastWatchSaveElapsed < 5000) return;
        lastWatchSaveElapsed = elapsed;
        final String origin = client.getBaseUrl();
        final int index = Math.max(0, player.getCurrentMediaItemIndex());
        final JSONObject movie;
        try { movie = new JSONObject(selectedMovie.toString()); }
        catch (Exception ignored) { return; }
        HISTORY_IO.execute(() -> {
            try { watchHistory.save(origin, movie, index, position, duration); }
            catch (Exception error) {
                handler.post(() -> {
                    if (!watchSaveWarningShown && !isFinishing() && !isDestroyed()) {
                        watchSaveWarningShown = true;
                        toast("观看进度暂时无法保存，本次播放仍可继续。");
                    }
                });
            }
        });
    }

    @Override protected void onStop() {
        activityStopped = true;
        if (player != null) {
            episodeIndex = player.getCurrentMediaItemIndex();
            resumePosition = player.getCurrentPosition();
            resumePlay = player.getPlayWhenReady();
        }
        releasePlayer();
        super.onStop();
    }

    @Override protected void onStart() {
        super.onStart();
        activityStopped = false;
        if (state == PLAYING) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            createPlayer();
        }
    }

    @Override protected void onDestroy() {
        generation++;
        if (loginAttempt != null) { loginAttempt.cancel(); loginAttempt = null; }
        releasePlayer();
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (state == LOGIN && loginAttempt != null) cancelLogin();
        else if (state == PLAYING) showDetail();
        else if (state == DETAIL) returnFromDetail();
        else if (state == WATCH_HISTORY || state == FAVORITES) showHome(state);
        else new AlertDialog.Builder(this).setTitle("退出 LibreTV 客厅版？")
            .setPositiveButton("退出", (dialog, which) -> finish()).setNegativeButton("继续使用", null).show();
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View focus = getCurrentFocus();
        if (manager != null && focus != null) manager.hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
