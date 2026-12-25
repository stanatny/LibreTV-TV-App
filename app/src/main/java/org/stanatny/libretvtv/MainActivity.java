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
import java.util.List;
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
    private static final int LOGIN = 0, HOME = 1, DETAIL = 2, PLAYING = 3, WATCH_HISTORY = 4;
    private static final String REMEMBER_CHOICE = "remember_password_default";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private static final ExecutorService HISTORY_IO = Executors.newSingleThreadExecutor();
    private SharedPreferences preferences;
    private CredentialStore credentials;
    private SearchHistory searchHistory;
    private WatchHistory watchHistory;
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
        LoginResult(JSONObject status, boolean failed) { this.status = status; this.passwordSaveFailed = failed; }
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
            return new LoginResult(status, saveFailed);
        }, result -> {
            if (loginAttempt != attempt || attempt.isCancelled() || state != LOGIN) return;
            loginAttempt = null;
            JSONObject status = result.status;
            client = candidate;
            serverVersion = status.optString("version", "未知版本");
            sources = status.optJSONArray("defaultSources");
            if (sources == null) sources = new JSONArray();
            selectedSources = new boolean[sources.length()];
            for (int i = 0; i < selectedSources.length; i++) selectedSources[i] = true;
            preferences.edit().putString("server", address).apply();
            passwordInput.setText("");
            hideKeyboard();
            query = "";
            showHome();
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

    private void showHome() {
        generation++;
        state = HOME;
        releasePlayer();
        basePage();
        LinearLayout header = row();
        TextView title = text("LibreTV  客厅版", 28, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("最近观看", v -> showWatchHistory()));
        Button playbackSettings = button("播放设置", v -> showPlaybackSettings());
        LinearLayout.LayoutParams playbackSettingsParams = new LinearLayout.LayoutParams(-2, -2);
        playbackSettingsParams.leftMargin = dp(10);
        header.addView(playbackSettings, playbackSettingsParams);
        header.addView(button("片源", v -> showSources()));
        Button settings = button("连接设置", v -> confirmDisconnect());
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(-2, -2);
        settingsParams.leftMargin = dp(12);
        header.addView(settings, settingsParams);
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
        resultCount = text(movies.isEmpty() ? "搜索你想看的内容" : movies.size() + " 条结果 · 选择来源后进入选集", 17, ACCENT);
        page.addView(resultCount);
        resultGrid = new GridView(this);
        resultGrid.setNumColumns(3);
        resultGrid.setHorizontalSpacing(dp(14));
        resultGrid.setVerticalSpacing(dp(12));
        resultGrid.setClipToPadding(false);
        resultGrid.setPadding(dp(4), dp(4), dp(4), dp(4));
        resultGrid.setSelector(android.R.color.transparent);
        resultGrid.setAdapter(new MovieAdapter());
        resultGrid.setOnItemClickListener((parent, view, position, id) -> openMovie(movies.get(position)));
        page.addView(resultGrid, new LinearLayout.LayoutParams(-1, 0, 1));
        statusText = text(sources.length() == 0 ? "服务器未配置默认片源，请先在 LibreTV 服务端设置。" : "方向键移动 · 确认键选择 · 返回键退出", 14, MUTED);
        page.addView(statusText);
        if (movies.isEmpty()) queryInput.requestFocus(); else resultGrid.requestFocus();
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
            JSONArray list = result.optJSONArray("list");
            if (list != null) for (int i = 0; i < Math.min(list.length(), 1500); i++) {
                JSONObject movie = list.optJSONObject(i);
                if (movie != null) movies.add(movie);
            }
            ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
            resultCount.setText(movies.size() + " 条结果 · 选择来源后进入选集");
            JSONArray failures = result.optJSONArray("failures");
            setStatus(failures != null && failures.length() > 0 ? failures.length() + " 个片源未能返回；其他结果仍可选择。" : movies.isEmpty() ? "没有找到结果，换个关键词或片源试试。" : "方向键选择内容，确认键进入选集");
            searchButton.setEnabled(true);
            if (!movies.isEmpty()) { resultGrid.setSelection(0); resultGrid.requestFocus(); }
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

    private void showWatchHistory() {
        final int ticket = ++generation;
        state = WATCH_HISTORY;
        releasePlayer();
        basePage();
        final String origin = client.getBaseUrl();
        page.addView(text("正在读取观看记录…", 23, MUTED));
        HISTORY_IO.execute(() -> {
            final List<JSONObject> records = watchHistory.list(origin);
            handler.post(() -> {
                if (ticket == generation && state == WATCH_HISTORY && client != null && origin.equals(client.getBaseUrl()) && !isFinishing() && !isDestroyed()) renderWatchHistory(origin, records);
            });
        });
    }

    private void renderWatchHistory(String origin, List<JSONObject> records) {
        basePage();
        LinearLayout header = row();
        TextView title = text("最近观看", 29, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("清空观看记录", v -> confirmClearWatchHistory()));
        header.addView(button("返回首页", v -> showHome()));
        page.addView(header);
        page.addView(text("选择记录继续观看；长按确认键可删除单条记录", 16, MUTED));
        if (records.isEmpty()) {
            page.addView(text("暂无观看记录", 23, MUTED), spaced(-1, 80));
            statusText = text("开始播放后会自动保存集数和位置。", 16, MUTED);
            page.addView(statusText);
            return;
        }
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(12));
        list.setPadding(dp(4), dp(10), dp(4), dp(10));
        list.setClipToPadding(false);
        list.setSelector(android.R.color.transparent);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return records.size(); }
            public Object getItem(int position) { return records.get(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View recycled, ViewGroup parent) {
                JSONObject record = records.get(position), movie = record.optJSONObject("movie");
                LinearLayout cell = vertical();
                cell.setPadding(dp(18), dp(10), dp(18), dp(10));
                cell.setBackground(focusBackground());
                String name = movie.optString("name") + " · 第 " + (record.optInt("episodeIndex") + 1) + " 集";
                TextView heading = text(name, 22, Color.WHITE);
                heading.setSingleLine(true);
                cell.addView(heading);
                String progress = record.optBoolean("finished") ? "已看完 · 可从头播放"
                    : "上次看到 " + formatTime(record.optLong("positionMs")) + " / " + (record.optLong("durationMs") > 0 ? formatTime(record.optLong("durationMs")) : "--:--");
                cell.addView(text(movie.optString("sourceName") + " · " + progress, 16, ACCENT));
                return cell;
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> resumeWatchRecord(records.get(position)));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            JSONObject movie = records.get(position).optJSONObject("movie");
            new AlertDialog.Builder(this).setTitle("删除这条观看记录？").setMessage(movie.optString("name"))
                .setPositiveButton("删除", (dialog, which) -> mutateWatchHistory(origin, movie))
                .setNegativeButton("取消", null).show();
            return true;
        });
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        statusText = text("确认继续观看 · 长按确认删除 · 返回首页", 14, MUTED);
        page.addView(statusText);
        list.requestFocus();
    }

    private void confirmClearWatchHistory() {
        final String origin = client.getBaseUrl();
        new AlertDialog.Builder(this).setTitle("清空观看记录？")
            .setMessage("删除此服务器的最近观看与续播位置，不影响最近搜索。")
            .setPositiveButton("清空", (dialog, which) -> mutateWatchHistory(origin, null))
            .setNegativeButton("取消", null).show();
    }

    private void mutateWatchHistory(String origin, JSONObject movie) {
        HISTORY_IO.execute(() -> {
            try {
                if (movie == null) watchHistory.clear(origin);
                else watchHistory.remove(origin, movie.optString("sourceKey"), movie.optString("vodId"));
                handler.post(() -> {
                    if (!isFinishing() && !isDestroyed() && state == WATCH_HISTORY && client != null && origin.equals(client.getBaseUrl())) showWatchHistory();
                });
            } catch (Exception error) { handler.post(() -> toast("观看记录暂时无法删除，请重试。")); }
        });
    }

    private JSONObject sourceForMovie(JSONObject movie) {
        JSONObject matchingName = null;
        for (int i = 0; i < sources.length(); i++) {
            JSONObject source = sources.optJSONObject(i);
            if (source == null) continue;
            boolean nameMatches = source.optString("name").equals(movie.optString("sourceName"));
            if (source.optString("key").equals(movie.optString("sourceKey")) && nameMatches) return source;
            if (nameMatches) matchingName = source;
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

    private void resumeWatchRecord(JSONObject record) {
        JSONObject movie = record.optJSONObject("movie");
        JSONObject source = sourceForMovie(movie);
        if (source == null) { setStatus("原片源已不存在，请回首页重新搜索并选择来源。"); return; }
        selectedMovie = movie;
        setStatus("正在读取续播信息…");
        final ApiClient requestClient = client;
        async(() -> requestClient.detail(source, movie.optString("vodId")), value -> {
            detail = value;
            episodes = value.optJSONArray("episodes");
            validateEpisodes();
            int savedIndex = record.optInt("episodeIndex", 0);
            episodeIndex = savedIndex >= 0 && savedIndex < episodes.length() ? savedIndex : 0;
            resumePosition = episodeIndex == savedIndex && !record.optBoolean("finished") ? Math.max(0, record.optLong("positionMs")) : 0;
            resumePlay = true;
            proxyPlayback = false;
            showPlayback();
        });
    }

    private String qualityLabel() {
        String mode = playbackPreferences.qualityMode();
        return "smooth".equals(mode) ? "流畅优先" : "quality".equals(mode) ? "画质优先" : "原片源 / 自动";
    }

    private void applyPlaybackPreferences() {
        if (player != null) {
            player.setTrackSelectionParameters(playbackPreferences.parameters());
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
                try { playbackPreferences.setQualityMode(modes[which]); applyPlaybackPreferences(); quality.setText("画质策略：" + qualityLabel()); }
                catch (Exception error) { toast("画质设置暂时无法保存，请重试。"); }
                dialog.dismiss();
            }).setNegativeButton("取消", null).show();
        });
        settings.addView(quality, spaced(-1, 52));
        if (player != null) {
            boolean hasText = false;
            for (androidx.media3.common.Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() == C.TRACK_TYPE_TEXT) hasText = true;
            }
            settings.addView(text(hasText ? "当前片源检测到字幕轨。" : "当前片源暂未检测到可切换的字幕轨。", 14, ACCENT));
            androidx.media3.common.Format video = player.getVideoFormat();
            if (video != null && video.width > 0 && video.height > 0) settings.addView(text("当前播放：" + video.width + " × " + video.height, 14, ACCENT));
        }
        settings.addView(text("字幕需要片源提供可切换的字幕轨，硬字幕无法关闭。画质策略仅选择片源已有的清晰度，不转码；只有单一画质时会继续播放原资源。", 16, MUTED));
        new AlertDialog.Builder(this).setTitle("播放设置").setView(settings).setPositiveButton("完成", null).show();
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

    private void openMovie(JSONObject movie) {
        selectedMovie = movie;
        JSONObject source = sourceForMovie(movie);
        if (source == null) { setStatus("找不到该结果的片源，请重新搜索"); return; }
        setStatus("正在读取选集…");
        final JSONObject selected = source;
        final ApiClient requestClient = client;
        async(() -> requestClient.detail(selected, movie.optString("vodId")), value -> {
            detail = value;
            episodes = value.optJSONArray("episodes");
            validateEpisodes();
            JSONObject previous = watchHistory.find(client.getBaseUrl(), movie.optString("sourceKey"), movie.optString("vodId"));
            episodeIndex = previous == null ? 0 : Math.min(previous.optInt("episodeIndex"), episodes.length() - 1);
            showDetail();
        });
    }

    private void showDetail() {
        final int ticket = ++generation;
        state = DETAIL;
        releasePlayer();
        basePage();
        page.addView(text("正在读取选集与续播位置…", 23, MUTED));
        final String origin = client.getBaseUrl();
        final String sourceKey = selectedMovie.optString("sourceKey"), vodId = selectedMovie.optString("vodId");
        HISTORY_IO.execute(() -> {
            final JSONObject previous = watchHistory.find(origin, sourceKey, vodId);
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
        header.addView(button("返回结果", v -> showHome()));
        page.addView(header);
        page.addView(text(selectedMovie.optString("sourceName") + "  ·  " + episodes.length() + " 集  ·  "
            + selectedMovie.optString("year") + " " + selectedMovie.optString("area"), 17, ACCENT));
        if (info != null && !info.optString("desc").isEmpty()) {
            TextView description = text(info.optString("desc").replaceAll("<[^>]*>", "").replace("&nbsp;", " "), 16, MUTED);
            description.setMaxLines(2);
            page.addView(description);
        }
        page.addView(text("选择集数即可全屏播放", 19, Color.WHITE), spaced(-1, -2));
        if (previous != null && !previous.optBoolean("finished") && previous.optLong("positionMs") > 0) {
            page.addView(button("继续观看 第 " + (previous.optInt("episodeIndex") + 1) + " 集（" + formatTime(previous.optLong("positionMs")) + "）",
                view -> resumeWatchRecord(previous)), spaced(-1, 46));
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
        grid.setOnItemClickListener((parent, view, position, id) -> {
            episodeIndex = position;
            JSONObject savedPosition = watchHistory.find(client.getBaseUrl(), selectedMovie.optString("sourceKey"), selectedMovie.optString("vodId"));
            resumePosition = savedPosition != null && savedPosition.optInt("episodeIndex") == position && !savedPosition.optBoolean("finished")
                ? Math.max(0, savedPosition.optLong("positionMs")) : 0;
            resumePlay = true;
            proxyPlayback = false;
            showPlayback();
        });
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        statusText = text("方向键选择集数 · 确认播放 · 返回搜索结果", 14, MUTED);
        page.addView(statusText);
        grid.requestFocus();
        grid.setSelection(Math.min(episodeIndex, episodes.length() - 1));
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
            cell.addView(text(movie.optString("sourceName") + "  ·  " + movie.optString("year"), 14, ACCENT));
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
        String[] options = {"上一集", "下一集", "选择集数", proxyPlayback ? "切换为直接播放" : "切换为服务器代理", "播放设置", "从头播放本集", "返回选集"};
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
        else if (state == DETAIL) showHome();
        else if (state == WATCH_HISTORY) showHome();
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
