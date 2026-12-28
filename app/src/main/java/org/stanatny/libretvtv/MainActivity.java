package org.stanatny.libretvtv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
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
    private Resources interfaceResources;
    private ScreenLayout layout;
    private boolean automaticPhone, phone, widePlayer;
    private Button compactHistory;
    private Button languageButton;
    private UpdateController updates;
    private CredentialStore credentials;
    private SearchHistory searchHistory;
    private WatchHistory watchHistory;
    private FavoriteStore favorites;
    private final Set<String> favoriteIds = new HashSet<>();
    private Button favoriteButton;
    private int detailParent = HOME, resultPosition, libraryPosition;
    private String librarySelection = "";
    private List<LibraryEntry> displayedLibrary;
    private PlaybackPreferences playbackPreferences;
    private ViewingSession client;
    private static final String SERVER_MODE = "prefer_server_v2";
    private Button directButton;
    private boolean importAfterLogin;
    private String serverSearch = "";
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
    private static final long HUD_TIMEOUT_MS = 4500;
    private long hudDeadline;
    private long lastWatchSaveElapsed;
    private boolean watchSaveWarningShown;

    private interface Work<T> { T run() throws Exception; }
    private interface Done<T> { void accept(T result) throws Exception; }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        preferences = getSharedPreferences("settings", MODE_PRIVATE);
        automaticPhone = InterfaceMode.detect(this);
        phone = InterfaceMode.phone(modeChoice(), automaticPhone);
        layout = screenLayout();
        interfaceResources = AppLanguage.resources(getBaseContext(), languagePreference());
        credentials = new CredentialStore(getApplicationContext());
        searchHistory = new SearchHistory(getApplicationContext());
        watchHistory = new WatchHistory(getApplicationContext());
        favorites = new FavoriteStore(getApplicationContext());
        playbackPreferences = new PlaybackPreferences(getApplicationContext());
        updates = new UpdateController(this);
        if (preferences.getBoolean(SERVER_MODE, false)) showLogin(null, true);
        else startDirect();
        updates.start();
    }

    @Override public Resources getResources() {
        return interfaceResources == null ? super.getResources() : interfaceResources;
    }

    private String languagePreference() {
        return preferences.getString(AppLanguage.KEY, AppLanguage.SYSTEM);
    }

    private Button updateSelector() {
        Button action = button(getString(R.string.update_title), v -> {
            hideKeyboard();
            updates.show();
        });
        updates.bind(action);
        return action;
    }

    private Button languageSelector() {
        languageButton = button(getString(R.string.language_button), v -> chooseLanguage());
        return languageButton;
    }

    private void chooseLanguage() {
        if (loginAttempt != null || (state != LOGIN && state != HOME)) return;
        hideKeyboard();
        automaticLoginPending = false;
        String[] choices = {AppLanguage.SYSTEM, AppLanguage.CHINESE, AppLanguage.ENGLISH};
        String[] labels = {getString(R.string.language_system), getString(R.string.language_chinese),
                getString(R.string.language_english)};
        String previous = languagePreference();
        int selected = AppLanguage.CHINESE.equals(previous) ? 1 : AppLanguage.ENGLISH.equals(previous) ? 2 : 0;
        int screen = state;
        new AlertDialog.Builder(this).setTitle(R.string.language_title)
                .setSingleChoiceItems(labels, selected, (dialog, index) -> {
                    dialog.dismiss();
                    if (previous.equals(choices[index]) || screen != state || loginAttempt != null) return;
                    preferences.edit().putString(AppLanguage.KEY, choices[index]).apply();
                    interfaceResources = AppLanguage.resources(getBaseContext(), choices[index]);
                    // Redraw only the current screen. Keep the authenticated client in memory.
                    if (screen == HOME) {
                        if (queryInput != null) query = queryInput.getText().toString();
                        showHome();
                    } else {
                        showLogin(null, false, true);
                    }
                    languageButton.requestFocusFromTouch();
                    hideKeyboard();
                })
                .setNegativeButton(R.string.action_cancel, null).show();
    }

    private int modeChoice() {
        return preferences.getInt(InterfaceMode.KEY, InterfaceMode.AUTO);
    }

    private void chooseMode() {
        if (state != HOME || client == null) return;
        hideKeyboard();
        String[] labels = {getString(R.string.mode_auto), getString(R.string.mode_room), getString(R.string.mode_phone)};
        new AlertDialog.Builder(this).setTitle(R.string.mode_title)
                .setSingleChoiceItems(labels, modeChoice(), (dialog, index) -> {
                    dialog.dismiss();
                    if (state != HOME || index == modeChoice()) return;
                    preferences.edit().putInt(InterfaceMode.KEY, index).apply();
                    boolean next = InterfaceMode.phone(index, automaticPhone);
                    if (phone == next) return;
                    phone = next;
                    redrawHome();
                }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void applyOrientation() {
        int target = InterfaceMode.orientation(phone, state == PLAYING, widePlayer);
        if (getRequestedOrientation() != target) setRequestedOrientation(target);
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private ScreenLayout screenLayout() {
        android.content.res.Configuration config = getBaseContext().getResources().getConfiguration();
        return new ScreenLayout(config.screenWidthDp, config.screenHeightDp, config.fontScale);
    }

    private boolean compact() { return phone || layout.compact; }
    private boolean shortScreen() { return layout.shortScreen; }
    private int contentWidthDp() { return layout.contentWidth; }
    private int episodeColumns() { return layout.episodes; }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        ScreenLayout old = layout;
        layout = screenLayout();
        interfaceResources = AppLanguage.resources(getBaseContext(), languagePreference());
        if (old.width == layout.width && old.height == layout.height && old.scale == layout.scale) return;
        if (state == HOME) redrawHome();
        else if (state == DETAIL) showDetail();
        else if ((state == WATCH_HISTORY || state == FAVORITES) && displayedLibrary != null) {
            // A resize must not invalidate a pending request to open a title.
            renderLibrary(state, displayedLibrary);
        } else if (state == LOGIN && loginFormReady && loginAttempt == null && !automaticLoginPending) showLogin(null, false, true);
        else if (state == PLAYING && playbackHud != null && playbackHud.getParent() instanceof FrameLayout) {
            FrameLayout root = (FrameLayout) playbackHud.getParent();
            int visibility = playbackHud.getVisibility();
            root.removeView(playbackHud);
            attachPlaybackHud(root);
            playbackHud.setVisibility(visibility);
            updatePlaybackControls();
        }
    }

    private void redrawHome() {
        if (queryInput != null) query = queryInput.getText().toString();
        boolean searching = searchButton != null && !searchButton.isEnabled();
        if (resultGrid != null && resultGrid.getSelectedItemPosition() >= 0) {
            resultPosition = resultGrid.getSelectedItemPosition();
        }
        drawHome(HOME);
        if (searching && searchButton != null) {
            searchButton.setEnabled(false);
            resultCount.setVisibility(View.VISIBLE);
            resultCount.setText(R.string.search_busy);
            setStatus(getString(R.string.search_busy));
        }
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
        int pad = dp(shortScreen() ? 1 : 3);
        view.setPadding(0, pad, 0, pad);
        return view;
    }

    private Button button(String label, View.OnClickListener click) {
        Button view = new Button(this);
        view.setText(label);
        view.setTextSize(compact() ? 15 : 17);
        view.setMinWidth(dp(48));
        view.setMinimumWidth(dp(48));
        view.setTextColor(Color.WHITE);
        view.setAllCaps(false);
        int inset = dp(compact() ? 10 : 18);
        view.setPadding(inset, dp(5), inset, dp(5));
        view.setMinHeight(dp(48));
        view.setBackground(focusBackground());
        view.setOnClickListener(click);
        return view;
    }

    private EditText input(String hint, int type) {
        EditText view = new EditText(this);
        view.setHint(hint);
        view.setTextSize(compact() ? 16 : 19);
        view.setTextColor(Color.WHITE);
        view.setHintTextColor(MUTED);
        view.setSingleLine(true);
        view.setInputType(type);
        view.setPadding(dp(12), dp(4), dp(12), dp(4));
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
        int gap = dp(shortScreen() ? 3 : 7);
        params.setMargins(0, gap, 0, gap);
        return params;
    }

    private void basePage() {
        widePlayer = false;
        applyOrientation();
        page = vertical();
        page.setBackgroundColor(BG);
        int edge = dp(layout.gutter);
        page.setPadding(edge, dp(shortScreen() ? 6 : compact() ? 12 : 24),
                edge, dp(shortScreen() ? 6 : compact() ? 10 : 20));
        if (phone) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            // Reserve the larger of the keyboard and navigation bar, never both.
            int top = page.getPaddingTop(), bottom = page.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(page, (v, insets) -> {
                Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
                v.setPadding(edge + safe.left, top + safe.top, edge + safe.right, bottom + safe.bottom);
                return insets;
            });
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            immersive();
        }
        setContentView(page);
        if (phone) ViewCompat.requestApplyInsets(page);
    }

    private void showLogin(String message) {
        showLogin(message, false);
    }

    private void showLogin(String message, boolean automaticOnRestore) {
        showLogin(message, automaticOnRestore, false);
    }

    private void showLogin(String message, boolean automaticOnRestore, boolean keepDraft) {
        String address = keepDraft ? addressInput.getText().toString() : preferences.getString("server", "");
        // Never put a typed password into a Bundle or preferences to switch languages.
        CharSequence draft = keepDraft ? passwordInput.getText() : null;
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
        TextView title = text(getString(compact() ? R.string.short_brand : R.string.home_title),
                compact() ? 20 : 32, Color.WHITE);
        singleLine(title);
        title.setTypeface(null, Typeface.BOLD);
        LinearLayout header = row();
        if (!phone) header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        directButton = button(getString(phone ? R.string.phone_direct : R.string.direct_mode), v -> startDirect());
        header.addView(directButton, phone ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams updateMargin = new LinearLayout.LayoutParams(-2, -2);
        updateMargin.leftMargin = dp(9);
        header.addView(updateSelector(), updateMargin);
        LinearLayout.LayoutParams languageMargin = new LinearLayout.LayoutParams(-2, -2);
        languageMargin.leftMargin = dp(9);
        header.addView(languageSelector(), languageMargin);
        page.addView(header);
        if (!phone) page.addView(text(getString(R.string.login_intro), 17, MUTED));
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = vertical();
        form.setPadding(dp(4), dp(8), dp(4), dp(8));
        scroll.setFillViewport(false);
        scroll.addView(form);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        if (phone) form.addView(text(getString(R.string.direct_server), 20, Color.WHITE), spaced(-1, -2));
        form.addView(text(getString(R.string.login_address), 17, ACCENT));
        addressInput = input(getString(R.string.login_address_hint), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressInput.setContentDescription(getString(R.string.login_address));
        addressInput.setText(address);
        form.addView(addressInput, spaced(-1, 50));
        form.addView(text(getString(R.string.login_password), 17, ACCENT));
        passwordInput = input(getString(R.string.login_password_hint), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setContentDescription(getString(R.string.login_password));
        passwordInput.setSaveEnabled(false);
        if (draft != null) passwordInput.setText(draft);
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
        rememberPassword.setText(getString(R.string.login_remember_on_device));
        rememberPassword.setContentDescription(getString(R.string.login_remember));
        rememberPassword.setChecked(preferences.getBoolean(REMEMBER_CHOICE, true));
        rememberPassword.setTextSize(compact() ? 15 : 17);
        rememberPassword.setTextColor(Color.WHITE);
        rememberPassword.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        rememberPassword.setBackground(focusBackground());
        rememberPassword.setPadding(dp(12), dp(6), dp(12), dp(6));
        rememberPassword.setMinHeight(dp(48));
        boolean stack = contentWidthDp() < 535 * layout.scale;
        if (stack) rememberRow.setOrientation(LinearLayout.VERTICAL);
        rememberRow.addView(rememberPassword, stack ? full(-2) : new LinearLayout.LayoutParams(0, -2, 1));
        clearPasswordsButton = button(getString(R.string.login_clear_passwords), v -> confirmClearPasswords());
        LinearLayout.LayoutParams clearParams = full(stack ? -2 : 48);
        if (stack) clearParams.topMargin = dp(6);
        else { clearParams.width = -2; clearParams.leftMargin = dp(12); }
        rememberRow.addView(clearPasswordsButton, clearParams);
        form.addView(rememberRow, spaced(-1, -2));
        loginButton = button(getString(R.string.login_connect), v -> connect());
        if (phone) primary(loginButton);
        form.addView(loginButton, spaced(-1, 48));
        cancelLoginButton = button(getString(R.string.login_cancel), v -> cancelLogin());
        cancelLoginButton.setContentDescription(getString(R.string.login_cancel));
        cancelLoginButton.setVisibility(View.GONE);
        form.addView(cancelLoginButton, spaced(-1, 48));
        statusText = text(message == null ? getString(R.string.login_default) : message, 15, message == null ? MUTED : Color.rgb(255, 160, 140));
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
                try { credentials.remove(origin); setStatus(getString(R.string.login_forgot)); }
                catch (Exception error) {
                    updatingLoginForm = true;
                    rememberPassword.setChecked(true);
                    updatingLoginForm = false;
                    setStatus(getString(R.string.login_forget_failed));
                    return;
                }
            }
            preferences.edit().putBoolean(REMEMBER_CHOICE, checked).commit();
            if (checked && passwordInput.length() == 0) loadRememberedPassword();
        });
        if (addressInput.getText().toString().trim().isEmpty()) addressInput.requestFocus();
        else passwordInput.requestFocus();
        loginFormReady = true;
        if (!keepDraft && !normalizedFormOrigin().isEmpty()) loadRememberedPassword();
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
                        setStatus(getString(R.string.login_filled));
                        loginButton.requestFocusFromTouch();
                        hideKeyboard();
                    }
                } else if (readFailed) {
                    try { credentials.remove(origin); } catch (Exception ignored) { }
                    setStatus(getString(R.string.login_read_failed));
                }
            });
        });
    }

    private void confirmClearPasswords() {
        new AlertDialog.Builder(this).setTitle(getString(R.string.login_clear_title))
            .setMessage(getString(R.string.login_clear_message))
            .setPositiveButton(getString(R.string.login_clear_action), (dialog, which) -> {
                try {
                    credentials.clearAll();
                    generation++;
                    automaticLoginPending = false;
                    preferences.edit().putBoolean(REMEMBER_CHOICE, false).commit();
                    updatingLoginForm = true;
                    passwordInput.setText("");
                    rememberPassword.setChecked(false);
                    updatingLoginForm = false;
                    setStatus(getString(R.string.login_cleared));
                    passwordInput.requestFocus();
                } catch (Exception error) { setStatus(getString(R.string.login_forget_failed)); }
            }).setNegativeButton(getString(R.string.action_cancel), null).show();
    }

    private void setLoginBusy(boolean busy) {
        loginButton.setEnabled(!busy);
        languageButton.setEnabled(!busy);
        updates.setEnabled(!busy);
        directButton.setEnabled(!busy);
        addressInput.setEnabled(!busy);
        passwordInput.setEnabled(!busy);
        rememberPassword.setEnabled(!busy);
        clearPasswordsButton.setEnabled(!busy);
        cancelLoginButton.setVisibility(busy ? View.VISIBLE : View.GONE);
        loginButton.setText(busy ? getString(R.string.login_connecting) : getString(R.string.login_connect));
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
        setStatus(getString(R.string.login_cancelled));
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
        catch (Exception e) { setStatus(UiErrors.message(this, e)); addressInput.requestFocus(); return; }
        final String password = passwordInput.getText().toString();
        if (password.isEmpty()) { setStatus(getString(R.string.login_enter_password)); passwordInput.requestFocus(); return; }
        final boolean remember = rememberPassword.isChecked();
        hideKeyboard();
        setLoginBusy(true);
        setStatus(automatic ? getString(R.string.login_auto) : getString(R.string.login_signing_in));
        final ApiClient candidate = new ApiClient(address);
        final LoginAttempt attempt = new LoginAttempt(candidate, address, automatic);
        loginAttempt = attempt;
        async(() -> {
            attempt.check();
            JSONObject initial = candidate.status();
            attempt.check();
            if (!initial.optBoolean("passwordRequired", true)) throw UiErrors.failure(R.string.login_no_password);
            candidate.login(password);
            attempt.check();
            JSONObject status = candidate.status();
            attempt.check();
            if (!status.optBoolean("verified")) throw UiErrors.failure(R.string.login_unverified);
            boolean saveFailed = attempt.persist(credentials, remember, password);
            return new LoginResult(status, saveFailed, favorites.list(address));
        }, result -> {
            if (loginAttempt != attempt || attempt.isCancelled() || state != LOGIN) return;
            loginAttempt = null;
            JSONObject status = result.status;
            client = ViewingSession.connected(candidate);
            updateFavoriteIds(result.favorites);
            serverVersion = status.optString("version");
            sources = status.optJSONArray("defaultSources");
            if (sources == null) sources = new JSONArray();
            selectedSources = new boolean[sources.length()];
            for (int i = 0; i < selectedSources.length; i++) selectedSources[i] = true;
            preferences.edit().putString("server", address)
                    .putBoolean(SERVER_MODE, !importAfterLogin && serverSearch.isEmpty()).apply();
            passwordInput.setText("");
            hideKeyboard();
            query = "";
            showHome(favoriteIds.isEmpty() ? HOME : FAVORITES);
            if (result.passwordSaveFailed) toast(getString(R.string.login_save_failed));
            if (importAfterLogin) {
                importAfterLogin = false;
                offerImport(sources, true);
            } else if (!serverSearch.isEmpty()) {
                String requested = serverSearch;
                serverSearch = "";
                searchKeyword(requested);
            }
        });
    }

    private void setStatus(String message) {
        if (statusText != null) statusText.setText(message == null ? getString(R.string.err_generic) : message);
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
        String message = UiErrors.message(this, error);
        setStatus(automatic ? getString(R.string.login_auto_failed, message) : message);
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
        if (state == HOME && resultCount != null && searchButton != null && movies.isEmpty()) {
            if (phone && !shortScreen()) resultCount.setVisibility(View.GONE);
            else resultCount.setText(R.string.home_start);
        }
        if (state != LOGIN && client != null && !client.isDirect() && UiErrors.needsLogin(error)) {
            new AlertDialog.Builder(this).setTitle(getString(R.string.login_expired)).setMessage(getString(R.string.login_expired_message))
                .setPositiveButton(getString(R.string.login_again), (dialog, which) -> showLogin(null)).setNegativeButton(getString(R.string.action_cancel), null).show();
        }
    }

    private void showHome() { showHome(HOME); }

    private void showHome(int focus) {
        generation++;
        state = HOME;
        displayedLibrary = null;
        releasePlayer();
        drawHome(focus);
    }

    private void singleLine(TextView label) {
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
    }

    private void showMore(Button update) {
        hideKeyboard();
        LinearLayout box = vertical();
        box.setPadding(dp(12), dp(8), dp(12), dp(4));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setView(scroll)
                .setNegativeButton(R.string.action_close, null);
        if (!shortScreen()) builder.setTitle(R.string.home_more);
        AlertDialog dialog = builder.create();
        addMenuRow(box, dialog, getString(R.string.media_playback), this::showPlaybackSettings,
                getString(R.string.media_connection), this::confirmDisconnect);
        addMenuRow(box, dialog, update.getText().toString(), update::performClick,
                getString(R.string.language_button), this::chooseLanguage);
        box.addView(button(getString(R.string.mode_title), v -> {
            dialog.dismiss();
            chooseMode();
        }), spaced(-1, -2));
        dialog.show();
    }

    private void addMenuRow(LinearLayout box, AlertDialog dialog, String left, Runnable first,
                            String right, Runnable second) {
        LinearLayout line = row();
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        line.addView(button(left, v -> { dialog.dismiss(); first.run(); }), params);
        line.addView(button(right, v -> { dialog.dismiss(); second.run(); }), new LinearLayout.LayoutParams(params));
        box.addView(line, full(-2));
    }

    private Button primary(Button button) {
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, shape(0xff37b5a0, ACCENT, 1));
        bg.addState(new int[]{android.R.attr.state_focused}, shape(ACCENT, Color.WHITE, 2));
        bg.addState(new int[]{}, shape(ACCENT, ACCENT, 0));
        button.setBackground(bg);
        button.setTypeface(null, Typeface.BOLD);
        button.setTextColor(BG);
        return button;
    }

    private void pair(LinearLayout line, Button left, Button right) {
        line.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, -2, 1);
        second.leftMargin = dp(8);
        line.addView(right, second);
    }

    private void drawHome(int focus) {
        basePage();
        LinearLayout header = row();
        TextView title = text(getString(compact() ? R.string.short_brand : R.string.home_title),
                compact() ? 20 : 24, Color.WHITE);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button saved = button(getString(R.string.media_favorites), v -> enterLibrary(FAVORITES));
        Button recent = button(getString(R.string.home_history), v -> enterLibrary(WATCH_HISTORY));
        Button sourcesAction = button(getString(R.string.home_sources), v -> showSources());
        Button update = updateSelector();
        if (phone) {
            title.setTextColor(ACCENT);
            title.setTextSize(25);
            languageButton = button(getString(R.string.home_more), v -> showMore(update));
            header.addView(sourcesAction);
            LinearLayout.LayoutParams more = new LinearLayout.LayoutParams(-2, -2);
            more.leftMargin = dp(8);
            header.addView(languageButton, more);
        } else addRemoteActions(header, title, saved, recent, sourcesAction, update);
        page.addView(header);
        addHomeContent(focus, saved, recent);
    }

    private void addRemoteActions(LinearLayout header, TextView title, Button saved, Button recent,
                                  Button sourcesAction, Button update) {
        Button[] actions;
        if (compact()) {
            languageButton = button(getString(R.string.home_more), v -> showMore(update));
            actions = new Button[]{saved, recent, sourcesAction, languageButton};
        } else {
            actions = new Button[]{saved, recent, button(getString(R.string.media_playback), v -> showPlaybackSettings()),
                    sourcesAction, button(getString(R.string.media_connection), v -> confirmDisconnect()), update, languageSelector()};
        }
        int gap = dp(compact() ? 5 : 7);
        int pad = dp(compact() ? 8 : 12);
        int space = dp(contentWidthDp());
        for (Button action : actions) {
            action.setTextSize(compact() ? 15 : 16);
            action.setPadding(pad, dp(6), pad, dp(6));
            action.measure(0, 0);
            space -= gap + action.getMeasuredWidth();
        }
        if (space < dp(84)) title.setVisibility(View.GONE);
        for (Button action : actions) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            if (space < 0) {
                params.width = 0;
                params.weight = 1;
                action.setPadding(dp(2), 0, dp(2), 0);
                singleLine(action);
                action.setTextSize(14);
            }
            params.leftMargin = gap;
            header.addView(action, params);
        }
    }

    private void addPhoneLibrary(Button saved, Button recent) {
        LinearLayout library = row();
        pair(library, saved, recent);
        page.addView(library, spaced(-1, -2));
    }

    private void addHomeContent(int focus, Button saved, Button recent) {
        StringBuilder enabledNames = new StringBuilder();
        for (int i = 0; i < selectedSources.length; i++) if (selectedSources[i]) {
            if (enabledNames.length() > 0) enabledNames.append("   ·   ");
            enabledNames.append(sources.optJSONObject(i).optString("name"));
        }
        TextView route = text(client.isDirect() ? getString(phone ? R.string.phone_status : R.string.direct_status, enabledNames)
                : getString(R.string.home_server, client.libraryId(),
                serverVersion.isEmpty() ? getString(R.string.home_version_unknown) : serverVersion), 14, MUTED);
        route.setSingleLine(true);
        route.setEllipsize(android.text.TextUtils.TruncateAt.END);
        page.addView(route);
        if (client.isDirect() && sources.length() == 0) {
            if (phone) addPhoneLibrary(saved, recent);
            showDirectSetup();
            return;
        }
        LinearLayout searchRow = row();
        queryInput = input(getString(compact() ? R.string.home_search_label : R.string.home_search_hint),
                InputType.TYPE_CLASS_TEXT);
        queryInput.setContentDescription(getString(R.string.home_search_label));
        queryInput.setText(query);
        queryInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        queryInput.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) { search(); return true; }
            return false;
        });
        LinearLayout.LayoutParams queryParams = new LinearLayout.LayoutParams(0, dp(50), 1);
        queryParams.rightMargin = dp(12);
        searchRow.addView(queryInput, queryParams);
        searchButton = button(getString(R.string.home_search), v -> search());
        if (phone) primary(searchButton);
        searchRow.addView(searchButton, new LinearLayout.LayoutParams(compact() ? -2 : dp(110), dp(50)));
        compactHistory = null;
        if (shortScreen()) {
            compactHistory = button(getString(contentWidthDp() < 500 ? R.string.short_recent : R.string.search_recent), v -> showAllSearchHistory());
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(50));
            params.leftMargin = dp(6);
            searchRow.addView(compactHistory, params);
        }
        page.addView(searchRow, spaced(-1, -2));
        recentSearches = row();
        page.addView(recentSearches, spaced(-1, 48));
        renderSearchHistory();
        if (phone) addPhoneLibrary(saved, recent);
        resultCount = text(movies.isEmpty() ? getString(R.string.home_start) : getString(phone ? R.string.phone_results : compact() ? R.string.short_results : R.string.home_results, movies.size()), 17, ACCENT);
        if (compact()) {
            resultCount.setTextSize(14);
            singleLine(resultCount);
        }
        page.addView(resultCount);
        resultGrid = new GridView(this);
        resultGrid.setNumColumns(phone ? Math.min(2, layout.results) : layout.results);
        resultGrid.setHorizontalSpacing(dp(compact() ? 8 : 14));
        resultGrid.setVerticalSpacing(dp(compact() ? 8 : 12));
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
        if (phone && !shortScreen()) {
            TextView empty = text(getString(R.string.home_start), 19, Color.WHITE);
            empty.setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.phone_search, 0, 0);
            empty.setCompoundDrawablePadding(dp(12));
            empty.setGravity(Gravity.CENTER);
            empty.setTypeface(null, Typeface.BOLD);
            LinearLayout welcome = vertical();
            welcome.setGravity(Gravity.CENTER);
            welcome.addView(empty, full(-2));
            page.addView(welcome, new LinearLayout.LayoutParams(-1, 0, 1));
            resultGrid.setEmptyView(welcome);
            if (movies.isEmpty()) resultCount.setVisibility(View.GONE);
        }
        statusText = text(sources.length() == 0 ? getString(R.string.home_no_sources) : getString(phone ? R.string.phone_search_hint : R.string.home_navigation), 14, MUTED);
        if (shortScreen()) singleLine(statusText);
        page.addView(statusText);
        if (!movies.isEmpty()) resultGrid.setSelection(Math.min(resultPosition, movies.size() - 1));
        if (phone) return;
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
        if (query.isEmpty()) { setStatus(getString(R.string.search_required)); queryInput.requestFocus(); return; }
        JSONArray enabled = new JSONArray();
        for (int i = 0; i < selectedSources.length; i++) if (selectedSources[i]) enabled.put(sources.optJSONObject(i));
        if (enabled.length() == 0) { showSources(); return; }
        try { searchHistory.add(client.libraryId(), query); renderSearchHistory(); }
        catch (Exception error) { toast(getString(R.string.search_history_failed)); }
        hideKeyboard();
        searchButton.setEnabled(false);
        setStatus(getString(R.string.search_busy));
        final String keyword = query;
        final ViewingSession session = client;
        final int ticket = generation + 1;
        movies.clear();
        resultPosition = 0;
        resultCount.setVisibility(View.VISIBLE);
        resultCount.setText(R.string.search_busy);
        ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
        async(() -> session.search(keyword, enabled, snapshot -> handler.post(() -> {
            if (ticket == generation && state == HOME && active(session)) renderSearch(snapshot, false);
        })), result -> renderSearch(result, true));
    }

    private void renderSearch(JSONObject result, boolean complete) {
        boolean first = movies.isEmpty();
        movies.clear();
        JSONArray list = result.optJSONArray("list");
        if (list != null) for (int i = 0; i < Math.min(list.length(), 1500); i++) {
            JSONObject movie = list.optJSONObject(i);
            if (movie != null) movies.add(movie);
        }
        ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
        resultCount.setVisibility(View.VISIBLE);
        resultCount.setText(getString(phone ? R.string.phone_results : compact() ? R.string.short_results : R.string.home_results, movies.size()));
        JSONArray failures = result.optJSONArray("failures");
        int failed = failures == null ? 0 : failures.length();
        if (first && !movies.isEmpty()) focusItem(resultGrid, 0);
        if (!complete) return;
        searchButton.setEnabled(true);
        if (movies.isEmpty() && failed > 0 && client.isDirect()) {
            setStatus(getString(R.string.direct_unavailable));
            String keyword = query;
            new AlertDialog.Builder(this).setTitle(R.string.direct_unavailable)
                    .setMessage(R.string.direct_try_hint)
                    .setPositiveButton(R.string.direct_server_search, (d, i) -> useServer(false, keyword))
                    .setNeutralButton(R.string.home_sources, (d, i) -> showSources())
                    .setNegativeButton(R.string.action_cancel, null).show();
        } else setStatus(failed > 0 ? getString(R.string.search_partial, failed)
                : movies.isEmpty() ? getString(R.string.search_empty) : getString(phone ? R.string.phone_search_hint : R.string.search_select));
    }

    private void showSources() {
        if (client.isDirect()) { hideKeyboard(); directSourceDialog(); return; }
        String[] names = new String[sources.length()];
        final boolean[] updated = selectedSources.clone();
        for (int i = 0; i < names.length; i++) names[i] = sources.optJSONObject(i).optString("name", getString(R.string.sources_numbered, i + 1));
        new AlertDialog.Builder(this).setTitle(getString(R.string.sources_title))
            .setMultiChoiceItems(names, updated, (dialog, which, checked) -> updated[which] = checked)
            .setPositiveButton(getString(R.string.action_save), (dialog, which) -> {
                boolean any = false;
                for (boolean selected : updated) any |= selected;
                if (any) selectedSources = updated; else toast(getString(R.string.sources_required));
            }).setNegativeButton(getString(R.string.action_cancel), null).show();
    }

    private void searchKeyword(String keyword) {
        if (state != HOME || searchButton == null || !searchButton.isEnabled()) return;
        queryInput.setText(keyword);
        search();
    }

    private void renderSearchHistory() {
        if (recentSearches == null || client == null) return;
        recentSearches.removeAllViews();
        List<String> words = searchHistory.list(client.libraryId());
        if (compactHistory != null) {
            recentSearches.setVisibility(View.GONE);
            compactHistory.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
            return;
        }
        recentSearches.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        if (words.isEmpty()) return;
        if (!phone) recentSearches.addView(text(getString(R.string.search_recent), 15, MUTED), new LinearLayout.LayoutParams(dp(78), -2));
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
        recentSearches.addView(button(getString(R.string.search_all), v -> showAllSearchHistory()));
        if (!phone) recentSearches.addView(button(getString(R.string.search_clear), v -> confirmClearSearchHistory()));
    }

    private void showAllSearchHistory() {
        final List<String> words = searchHistory.list(client.libraryId());
        hideKeyboard();
        AlertDialog.Builder chooser = new AlertDialog.Builder(this).setTitle(getString(R.string.search_recent))
            .setItems(words.toArray(new String[0]), (dialog, which) -> {
                final String word = words.get(which);
                new AlertDialog.Builder(this).setTitle(word)
                    .setItems(new String[]{getString(R.string.search_repeat), getString(R.string.search_remove)}, (action, selected) -> {
                        if (selected == 0) searchKeyword(word);
                        else {
                            try { searchHistory.remove(client.libraryId(), word); renderSearchHistory(); }
                            catch (Exception error) { toast(getString(R.string.search_remove_failed)); }
                        }
                    }).setNegativeButton(getString(R.string.action_cancel), null).show();
            }).setNegativeButton(getString(R.string.action_close), null);
        if (phone || shortScreen()) chooser.setNeutralButton(R.string.search_clear, (d, i) -> confirmClearSearchHistory());
        chooser.show();
    }

    private void confirmClearSearchHistory() {
        final String origin = client.libraryId();
        new AlertDialog.Builder(this).setTitle(getString(R.string.search_clear_title))
            .setMessage(getString(R.string.search_clear_message))
            .setPositiveButton(getString(R.string.action_clear), (dialog, which) -> {
                try { searchHistory.clear(origin); renderSearchHistory(); }
                catch (Exception error) { toast(getString(R.string.search_clear_failed)); }
            }).setNegativeButton(getString(R.string.action_cancel), null).show();
    }

    private void updateFavoriteIds(List<JSONObject> saved) {
        favoriteIds.clear();
        for (JSONObject movie : saved) favoriteIds.add(WatchHistory.identity(movie));
    }

    private boolean isFavorite(JSONObject movie) {
        return favoriteIds.contains(WatchHistory.identity(movie));
    }

    private String movieTitle(JSONObject movie, JSONObject info) {
        String name = movie.isNull("name") ? "" : movie.optString("name").trim();
        if (name.isEmpty() && info != null && !info.isNull("title")) name = info.optString("title").trim();
        return name.isEmpty() ? getString(R.string.media_untitled) : name;
    }

    private String favoriteLabel(JSONObject movie) {
        return getString(isFavorite(movie) ? R.string.media_remove : R.string.media_add);
    }

    private boolean active(ViewingSession session) {
        return session == client && !isFinishing() && !isDestroyed();
    }

    private void recordFavoriteOpen(ViewingSession session, JSONObject movie) {
        if (!isFavorite(movie)) return;
        final String origin = session.libraryId();
        // Queue before the next library read so Back restores focus on the moved row.
        HISTORY_IO.execute(() -> {
            try {
                favorites.moveToFront(origin, movie);
            } catch (RuntimeException error) {
                handler.post(() -> { if (active(session)) toast(UiErrors.message(MainActivity.this, error)); });
            }
        });
    }

    private void toggleFavorite(JSONObject movie) {
        final ViewingSession session = client;
        final String origin = session.libraryId();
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
                    if (state == HOME && resultGrid != null) ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
                    if (state == WATCH_HISTORY || state == FAVORITES) showLibrary(state);
                    toast(getString(add ? R.string.media_added : R.string.media_removed));
                });
            } catch (RuntimeException error) {
                handler.post(() -> { if (active(session)) toast(UiErrors.message(MainActivity.this, error)); });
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
        displayedLibrary = null;
        releasePlayer();
        basePage();
        final ViewingSession session = client;
        final String origin = session.libraryId();
        page.addView(text(getString(screen == FAVORITES ? R.string.media_loading_favorites : R.string.media_loading_history), 23, MUTED));
        HISTORY_IO.execute(() -> {
            List<JSONObject> saved = favorites.list(origin);
            List<LibraryEntry> entries = screen == FAVORITES
                    ? LibraryEntry.fromFavorites(saved, watchHistory.listWithFavorites(origin))
                    : LibraryEntry.fromHistory(watchHistory.list(origin));
            handler.post(() -> {
                if (ticket != generation || !active(session)) return;
                updateFavoriteIds(saved);
                displayedLibrary = entries;
                renderLibrary(screen, entries);
            });
        });
    }

    private void renderLibrary(int screen, List<LibraryEntry> entries) {
        boolean saved = screen == FAVORITES;
        basePage();
        LinearLayout header = row();
        TextView title = text(getString(saved ? R.string.media_favorites : compact() ? R.string.home_history : R.string.media_recent),
                compact() ? 20 : 29, Color.WHITE);
        singleLine(title);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button clear = button(getString(phone ? R.string.phone_clear : saved ? R.string.media_clear_favorites : R.string.media_clear_history), v -> confirmClearLibrary(screen));
        clear.setEnabled(!entries.isEmpty());
        clear.setAlpha(entries.isEmpty() ? 0.45f : 1f);
        header.addView(clear);
        Button back = button(getString(compact() ? R.string.short_back : R.string.media_home), v -> showHome(screen));
        LinearLayout.LayoutParams margin = new LinearLayout.LayoutParams(-2, -2);
        margin.leftMargin = dp(10);
        header.addView(back, margin);
        page.addView(header);
        if (entries.isEmpty()) {
            page.addView(text(getString(saved ? R.string.media_empty_favorites : R.string.media_empty_history), 23, MUTED), spaced(-1, 80));
            statusText = text(getString(saved ? (phone ? R.string.phone_add_hint : R.string.media_add_hint) : R.string.media_history_hint), 16, MUTED);
            page.addView(statusText);
            back.requestFocus();
            return;
        }
        int hintId = saved ? R.plurals.media_favorites_hint : R.plurals.media_recent_hint;
        if (!phone && !shortScreen()) page.addView(text(getResources().getQuantityString(hintId,
                entries.size(), entries.size()), compact() ? 14 : 16, MUTED));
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
                int inset = dp(compact() ? 8 : 18);
                cell.setPadding(inset, dp(8), inset, dp(8));
                LinearLayout info = vertical();
                cell.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
                cell.setBackground(focusBackground());
                String name = movieTitle(movie, null);
                if (record != null) name = getString(R.string.media_title_episode, name, record.optInt("episodeIndex") + 1);
                TextView heading = text(name, compact() ? 17 : 22, Color.WHITE);
                heading.setSingleLine(true);
                heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
                info.addView(heading);
                String progress = movie.optString("remarks");
                if (progress.isEmpty()) progress = getString(R.string.media_unwatched);
                boolean finished = record != null && record.optBoolean("finished");
                if (finished) {
                    progress = getString(saved ? R.string.media_finished_favorite : R.string.media_finished_recent);
                } else if (record != null) {
                    long duration = record.optLong("durationMs");
                    progress = getString(R.string.media_watch_position, formatTime(record.optLong("positionMs")),
                            duration > 0 ? formatTime(duration) : "--:--");
                }
                int summaryId = !saved && isFavorite(movie) ? R.string.media_saved_summary : R.string.media_summary;
                TextView summary = text(getString(summaryId, movie.optString("sourceName"), progress), compact() ? 14 : 16, ACCENT);
                singleLine(summary);
                summary.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                info.addView(summary);
                if (phone && record != null && !finished && record.optLong("durationMs") > 0) {
                    ProgressBar bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(1000);
                    bar.setProgress((int) Math.min(1000, 1000.0 * record.optLong("positionMs") / record.optLong("durationMs")));
                    bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
                    info.addView(bar, full(10));
                } else if (!phone && record != null) {
                    int action = finished
                            ? (saved ? R.string.media_check_next : R.string.media_replay) : R.string.media_resume;
                    LinearLayout cue = vertical();
                    String actionLabel = saved ? getString(action) : getString(R.string.media_action, getString(action));
                    TextView hint = text(actionLabel, compact() ? 14 : 17, Color.WHITE);
                    hint.setGravity(Gravity.END);
                    cue.addView(hint, full(-2));
                    if (!finished && record.optLong("durationMs") > 0) {
                        ProgressBar bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
                        bar.setMax(1000);
                        bar.setProgress((int) Math.min(1000, 1000.0 * record.optLong("positionMs") / record.optLong("durationMs")));
                        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
                        cue.addView(bar, full(10));
                    }
                    cell.addView(cue, new LinearLayout.LayoutParams(dp(compact() ? 104 : 170), -2));
                }
                if (saved) {
                    Button pick = button(getString(R.string.favorite_episodes), v -> chooseFavoriteEpisode(position, entry));
                    // Keep the whole row selected for remote OK and long presses.
                    pick.setFocusable(false);
                    pick.setTextColor(ACCENT);
                    StateListDrawable pickerBackground = new StateListDrawable();
                    pickerBackground.addState(new int[]{android.R.attr.state_pressed}, shape(CARD, ACCENT, 2));
                    pickerBackground.addState(new int[]{}, shape(BG, Color.TRANSPARENT, 0));
                    pick.setBackground(pickerBackground);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                    params.leftMargin = dp(compact() ? 10 : 18);
                    cell.addView(pick, params);
                }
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
        if (saved) {
            list.setOnKeyListener((view, key, event) -> {
                if (key != KeyEvent.KEYCODE_DPAD_RIGHT || !event.hasNoModifiers()) return false;
                int position = list.getSelectedItemPosition();
                if (position < 0 || position >= entries.size()) return false;
                // Wait for release so holding Right cannot scroll the new episode grid.
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                    chooseFavoriteEpisode(position, entries.get(position));
                }
                return true;
            });
        }
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        int controls = saved
                ? (shortScreen() ? R.string.short_favorites_controls : R.string.media_favorites_controls)
                : (shortScreen() ? R.string.short_library_controls : R.string.media_library_controls);
        statusText = text(getString(phone ? R.string.phone_library_hint : controls), 14, MUTED);
        if (shortScreen()) singleLine(statusText);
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
            if (!phone) list.requestFocusFromTouch();
            list.setSelection(position);
        });
    }

    private void rememberRow(int position, LibraryEntry entry) {
        libraryPosition = position;
        librarySelection = WatchHistory.identity(entry.movie);
    }

    private void chooseFavoriteEpisode(int position, LibraryEntry entry) {
        rememberRow(position, entry);
        openMovie(entry.movie, null);
    }

    private void libraryActions(LibraryEntry entry) {
        JSONObject movie = entry.movie;
        List<String> actions = new ArrayList<>();
        actions.add(favoriteLabel(movie));
        actions.add(getString(R.string.media_choose));
        actions.add(getString(R.string.media_search));
        if (entry.progress != null) actions.add(getString(R.string.media_delete_record));
        new AlertDialog.Builder(this).setTitle(movieTitle(movie, null))
            .setItems(actions.toArray(new String[0]), (dialog, which) -> {
                if (which == 0) toggleFavorite(movie);
                else if (which == 1) openMovie(movie, null);
                else if (which == 2) searchAgain(movie);
                else new AlertDialog.Builder(this).setTitle(R.string.media_confirm_delete)
                    .setMessage(R.string.media_delete_explanation)
                    .setPositiveButton(R.string.media_delete, (d, n) -> deleteFromLibrary(WATCH_HISTORY, movie))
                    .setNegativeButton(R.string.media_cancel, null).show();
            }).setNegativeButton(R.string.media_cancel, null).show();
    }

    private void searchAgain(JSONObject movie) {
        showHome();
        if (queryInput == null) return;
        if (movie.isNull("name") || movie.optString("name").trim().isEmpty()) {
            queryInput.requestFocus();
            return;
        }
        searchKeyword(movie.optString("name"));
    }

    private void confirmClearLibrary(int screen) {
        boolean saved = screen == FAVORITES;
        new AlertDialog.Builder(this)
            .setTitle(saved ? R.string.media_confirm_clear_favorites : R.string.media_confirm_clear_history)
            .setMessage(saved ? R.string.media_clear_favorites_effect : R.string.media_clear_history_effect)
            .setPositiveButton(R.string.media_clear, (dialog, which) -> deleteFromLibrary(screen, null))
            .setNegativeButton(R.string.media_cancel, null).show();
    }

    private void deleteFromLibrary(int screen, JSONObject movie) {
        final ViewingSession session = client;
        final String origin = session.libraryId();
        HISTORY_IO.execute(() -> {
            try {
                if (screen == FAVORITES) favorites.clear(origin);
                else if (movie == null) watchHistory.clear(origin);
                else watchHistory.remove(origin, movie.optString("sourceKey"), movie.optString("vodId"));
                handler.post(() -> {
                    if (!active(session)) return;
                    if (screen == FAVORITES) favoriteIds.clear();
                    if (state == WATCH_HISTORY || state == FAVORITES) showLibrary(state);
                    else if (state == HOME && resultGrid != null) ((BaseAdapter) resultGrid.getAdapter()).notifyDataSetChanged();
                });
            } catch (RuntimeException error) {
                handler.post(() -> { if (active(session)) toast(getString(R.string.media_delete_failed)); });
            }
        });
    }

    private JSONObject sourceForMovie(JSONObject movie) {
        JSONObject matchingName = null;
        for (int i = 0; i < sources.length(); i++) {
            JSONObject source = sources.optJSONObject(i);
            if (source == null) continue;
            boolean nameMatches = source.optString("name").equals(movie.optString("sourceName"));
            if (source.optString("key").equals(movie.optString("sourceKey"))
                    && (client.isDirect() ? selectedSources[i] : nameMatches)) return source;
            // Fall back by name only on legacy servers that supply no source keys.
            if (nameMatches && source.optString("key").isEmpty()) matchingName = source;
        }
        return matchingName;
    }

    private void validateEpisodes() {
        if (episodes == null || episodes.length() == 0) throw UiErrors.failure(R.string.media_no_episodes);
        for (int i = 0; i < episodes.length(); i++) {
            java.net.URI uri;
            try { uri = new java.net.URI(episodes.optString(i)); }
            catch (java.net.URISyntaxException error) { throw UiErrors.failure(R.string.media_invalid_url); }
            if (uri.getHost() == null || uri.getRawUserInfo() != null
                    || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                throw UiErrors.failure(R.string.media_invalid_url);
            }
        }
    }

    private String qualityLabel() {
        String mode = playbackPreferences.qualityMode();
        return getString("smooth".equals(mode) ? R.string.media_smooth
                : "quality".equals(mode) ? R.string.media_quality_best : R.string.media_auto);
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
        autoNext.setText(R.string.media_autoplay);
        autoNext.setTextSize(compact() ? 16 : 20);
        autoNext.setTextColor(Color.WHITE);
        autoNext.setBackground(focusBackground());
        autoNext.setChecked(playbackPreferences.autoNextEnabled());
        autoNext.setPadding(dp(12), dp(12), dp(12), dp(12));
        autoNext.setOnCheckedChangeListener((view, enabled) -> {
            try { playbackPreferences.setAutoNextEnabled(enabled); applyPlaybackPreferences(); }
            catch (Exception error) { toast(getString(R.string.media_autoplay_error)); }
        });
        autoNext.setMinHeight(dp(48));
        settings.addView(autoNext, spaced(-1, -2));
        CheckBox subtitles = new CheckBox(this);
        subtitles.setText(R.string.media_subtitles);
        subtitles.setTextSize(compact() ? 16 : 20);
        subtitles.setTextColor(Color.WHITE);
        subtitles.setBackground(focusBackground());
        subtitles.setChecked(playbackPreferences.subtitlesEnabled());
        subtitles.setPadding(dp(12), dp(12), dp(12), dp(12));
        subtitles.setOnCheckedChangeListener((view, enabled) -> {
            try { playbackPreferences.setSubtitlesEnabled(enabled); applyPlaybackPreferences(); }
            catch (Exception error) { toast(getString(R.string.media_subtitle_error)); }
        });
        subtitles.setMinHeight(dp(48));
        settings.addView(subtitles, spaced(-1, -2));
        Button quality = button(getString(R.string.media_quality_choice, qualityLabel()), null);
        quality.setOnClickListener(view -> {
            String[] labels = {getString(R.string.media_auto), getString(R.string.media_smooth_hint),
                    getString(R.string.media_quality_best_hint)};
            String[] modes = {"auto", "smooth", "quality"};
            int selected = "smooth".equals(playbackPreferences.qualityMode()) ? 1 : "quality".equals(playbackPreferences.qualityMode()) ? 2 : 0;
            new AlertDialog.Builder(this).setTitle(R.string.media_quality).setSingleChoiceItems(labels, selected, (dialog, which) -> {
                try {
                    playbackPreferences.setQualityMode(modes[which]);
                    applyPlaybackPreferences();
                    String label = getString(R.string.media_quality_choice, qualityLabel());
                    quality.setText(label);
                } catch (Exception error) { toast(getString(R.string.media_quality_error)); }
                dialog.dismiss();
            }).setNegativeButton(R.string.media_cancel, null).show();
        });
        settings.addView(quality, spaced(-1, -2));
        Button speed = button(getString(R.string.media_speed_choice, Float.toString(playbackPreferences.playbackSpeed())), null);
        speed.setOnClickListener(view -> {
            float[] rates = PlaybackPreferences.playbackSpeeds();
            String[] labels = new String[rates.length];
            int selected = 0;
            for (int i = 0; i < rates.length; i++) {
                labels[i] = getString(R.string.media_rate, Float.toString(rates[i]));
                if (rates[i] == playbackPreferences.playbackSpeed()) selected = i;
            }
            new AlertDialog.Builder(this).setTitle(R.string.media_speed).setSingleChoiceItems(labels, selected, (dialog, which) -> {
                try {
                    playbackPreferences.setPlaybackSpeed(rates[which]);
                    applyPlaybackPreferences();
                    String label = getString(R.string.media_speed_choice, Float.toString(rates[which]));
                    speed.setText(label);
                } catch (RuntimeException error) { toast(getString(R.string.media_speed_error)); }
                dialog.dismiss();
            }).setNegativeButton(R.string.media_cancel, null).show();
        });
        settings.addView(speed, spaced(-1, -2));
        if (player != null) {
            boolean hasText = false;
            for (androidx.media3.common.Tracks.Group group : player.getCurrentTracks().getGroups()) {
                if (group.getType() == C.TRACK_TYPE_TEXT) hasText = true;
            }
            settings.addView(text(getString(hasText ? R.string.media_subtitles_available : R.string.media_subtitles_unavailable), 14, ACCENT));
            androidx.media3.common.Format video = player.getVideoFormat();
            if (video != null && video.width > 0 && video.height > 0) {
                settings.addView(text(getString(R.string.media_resolution, video.width, video.height), 14, ACCENT));
            }
        }
        settings.addView(text(getString(R.string.media_subtitle_hint), 15, MUTED));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(settings);
        new AlertDialog.Builder(this).setTitle(R.string.media_playback).setView(scroll).setPositiveButton(R.string.media_done, null).show();
    }

    private void confirmDisconnect() {
        hideKeyboard();
        boolean local = client.isDirect();
        List<String> choices = new ArrayList<>();
        choices.add(getString(local ? R.string.direct_server : phone ? R.string.phone_direct : R.string.direct_mode));
        choices.add(getString(local ? R.string.direct_import : R.string.direct_copy));
        if (preferences.contains("server")) choices.add(getString(R.string.media_sign_in));
        int modeIndex = choices.size();
        choices.add(getString(R.string.mode_title));
        choices.add(getString(R.string.media_about));
        new AlertDialog.Builder(this).setTitle(local ? (phone ? R.string.phone_direct : R.string.direct_mode) : R.string.direct_server)
                .setItems(choices.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        if (local) useServer(false, ""); else startDirect();
                    } else if (which == 1) {
                        if (local) useServer(true, ""); else offerImport(sources, true);
                    } else if (which == modeIndex) {
                        chooseMode();
                    } else if (which == 2) {
                        importAfterLogin = false;
                        serverSearch = "";
                        showLogin(null);
                    } else new AlertDialog.Builder(this)
                            .setTitle(getString(R.string.media_app_version, getString(R.string.app_name), BuildConfig.VERSION_NAME))
                            .setMessage(phone ? R.string.phone_about : R.string.media_about_body)
                            .setPositiveButton(R.string.media_ok, null).show();
                }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void directAlternatives(JSONObject movie) {
        new AlertDialog.Builder(this).setTitle(R.string.direct_change)
                .setItems(new String[]{getString(R.string.direct_find), getString(R.string.direct_server_search)},
                        (dialog, selected) -> {
                            if (selected == 0) searchAgain(movie);
                            else useServer(false, movie.optString("name"));
                        }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void useServer(boolean copy, String keyword) {
        importAfterLogin = copy;
        serverSearch = keyword;
        showLogin(null, true);
    }

    private void startDirect() {
        if (loginAttempt != null) { loginAttempt.cancel(); loginAttempt = null; }
        automaticLoginPending = importAfterLogin = loginFormReady = false;
        serverSearch = "";
        generation++;
        hideKeyboard();
        releasePlayer();
        if (client != null) client.clearSession();
        if (passwordInput != null) {
            updatingLoginForm = true;
            passwordInput.setText("");
            updatingLoginForm = false;
        }
        client = ViewingSession.local();
        preferences.edit().putBoolean(SERVER_MODE, false).apply();
        sources = DirectSources.load(preferences);
        selectedSources = new boolean[sources.length()];
        for (int i = 0; i < selectedSources.length; i++) {
            selectedSources[i] = sources.optJSONObject(i).optBoolean("enabled", true);
        }
        resultPosition = libraryPosition = 0;
        query = serverVersion = librarySelection = "";
        movies.clear();
        proxyPlayback = false;
        selectedMovie = detail = null;
        episodes = new JSONArray();
        updateFavoriteIds(favorites.list(DirectLibrary.ID));
        showHome(favoriteIds.isEmpty() ? HOME : FAVORITES);
    }

    private void showDirectSetup() {
        queryInput = null;
        searchButton = null;
        resultGrid = null;
        recentSearches = null;
        LinearLayout box = vertical();
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(28), dp(8), dp(28), dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(box);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView title = text(getString(R.string.direct_welcome), 28, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD);
        box.addView(title);
        box.addView(text(getString(R.string.direct_intro), 17, MUTED), spaced(-1, -2));
        JSONArray presets = DirectSources.presets();
        boolean existing = preferences.contains("server");
        Button restore = button(getString(R.string.direct_import), v -> useServer(true, ""));
        if (existing) box.addView(restore, spaced(-1, 50));
        if (presets.length() > 0) box.addView(button(getString(R.string.direct_presets, presets.length()),
                v -> offerImport(presets, false)), spaced(-1, 50));
        box.addView(button(getString(R.string.direct_add), v -> addSource()), spaced(-1, 50));
        if (!existing) box.addView(restore, spaced(-1, 50));
        box.addView(button(getString(R.string.direct_server), v -> useServer(false, "")), spaced(-1, 50));
        statusText = text(getString(R.string.direct_footnote), 14, MUTED);
        page.addView(statusText);
        box.getChildAt(2).requestFocusFromTouch();
    }

    private void offerImport(JSONArray extra, boolean fromServer) {
        DirectSources.Merge merge = new DirectSources.Merge(DirectSources.load(preferences), extra);
        if (merge.matched.isEmpty()) { toast(getString(R.string.direct_empty)); return; }
        String message = getString(fromServer ? R.string.direct_copy_hint : R.string.direct_consent)
                + merge.summary();
        if (merge.skipped > 0) message += getString(R.string.direct_skipped, merge.skipped);
        AlertDialog.Builder confirm = new AlertDialog.Builder(this)
                .setTitle(fromServer ? R.string.direct_copy : R.string.direct_enable)
                .setMessage(message)
                .setPositiveButton(fromServer ? R.string.direct_copy_all : R.string.direct_enable,
                        (d, i) -> saveDirect(merge, fromServer))
                .setNegativeButton(R.string.action_cancel, null);
        if (fromServer) confirm.setNeutralButton(R.string.direct_only, (d, i) -> saveDirect(merge, false));
        confirm.show();
    }

    private void saveDirect(DirectSources.Merge merge, boolean copy) {
        if (!copy) {
            DirectSources.save(preferences, merge.all);
            startDirect();
            return;
        }
        final ViewingSession original = client;
        if (original.isDirect() || merge.oldToNew.isEmpty()) { toast(getString(R.string.direct_empty)); return; }
        final AlertDialog busy = new AlertDialog.Builder(this).setMessage(R.string.direct_busy)
                .setCancelable(false).show();
        HISTORY_IO.execute(() -> {
            RuntimeException problem = null;
            try {
                new DirectLibrary(getApplicationContext()).copyFrom(original.libraryId(), merge.oldToNew);
                DirectSources.save(preferences, merge.all);
            } catch (RuntimeException error) { problem = error; }
            RuntimeException failure = problem;
            handler.post(() -> {
                if (!active(original)) return;
                busy.dismiss();
                if (failure != null) { toast(UiErrors.message(this, failure)); return; }
                startDirect();
                toast(getString(R.string.direct_copied));
            });
        });
    }

    private void addSource() {
        LinearLayout form = vertical();
        form.setPadding(dp(22), dp(6), dp(22), dp(6));
        EditText address = input(getString(R.string.direct_url), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText name = input(getString(R.string.direct_name), InputType.TYPE_CLASS_TEXT);
        address.setContentDescription(getString(R.string.direct_url));
        name.setContentDescription(getString(R.string.direct_name));
        address.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        form.addView(text(getString(R.string.direct_custom_hint), 15, MUTED));
        form.addView(address, spaced(-1, 52));
        form.addView(name, spaced(-1, 52));
        TextView error = text("", 14, Color.rgb(255, 160, 140));
        form.addView(error);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.direct_add).setView(scroll)
                .setPositiveButton(R.string.action_save, null).setNegativeButton(R.string.action_cancel, null).show();
        address.requestFocus();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                JSONObject src = DirectSources.source(name.getText().toString(), DirectSources.enteredUrl(address.getText().toString()));
                DirectSources.Merge added = new DirectSources.Merge(sources, new JSONArray().put(src));
                if (added.all.length() == sources.length()) { error.setText(R.string.direct_duplicate); return; }
                DirectSources.save(preferences, added.all);
                dialog.dismiss();
                startDirect();
            } catch (IllegalArgumentException invalid) { error.setText(R.string.direct_invalid); }
        });
    }

    private void directSourceDialog() {
        if (sources.length() == 0) { showDirectSetupChoices(); return; }
        String[] names = new String[sources.length()];
        boolean[] selected = selectedSources.clone();
        for (int i = 0; i < names.length; i++) {
            JSONObject source = sources.optJSONObject(i);
            names[i] = source.optString("name") + "  ·  " + java.net.URI.create(source.optString("url")).getRawAuthority();
        }
        new AlertDialog.Builder(this).setTitle(R.string.sources_title)
                .setMultiChoiceItems(names, selected, (d, index, checked) -> selected[index] = checked)
                .setPositiveButton(R.string.action_save, (d, index) -> {
                    boolean any = false;
                    for (boolean value : selected) any |= value;
                    if (!any) { toast(getString(R.string.sources_required)); return; }
                    try {
                        for (int i = 0; i < selected.length; i++) sources.getJSONObject(i).put("enabled", selected[i]);
                        DirectSources.save(preferences, sources);
                        startDirect();
                    } catch (Exception invalid) { toast(getString(R.string.direct_invalid)); }
                })
                .setNeutralButton(R.string.direct_manage, (d, i) -> showDirectSetupChoices())
                .setNegativeButton(R.string.action_cancel, null).show();
    }

    private void showDirectSetupChoices() {
        JSONArray presets = DirectSources.presets();
        List<String> choices = new ArrayList<>();
        choices.add(getString(R.string.direct_add));
        choices.add(getString(R.string.direct_import));
        if (presets.length() > 0) choices.add(getString(R.string.direct_presets, presets.length()));
        if (sources.length() > 0) choices.add(getString(R.string.direct_remove));
        new AlertDialog.Builder(this).setTitle(R.string.direct_manage)
                .setItems(choices.toArray(new String[0]), (d, which) -> {
                    if (which == 0) addSource();
                    else if (which == 1) useServer(true, "");
                    else if (which == 2 && presets.length() > 0) offerImport(presets, false);
                    else removeDirectSource();
                }).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void removeDirectSource() {
        String[] names = new String[sources.length()];
        for (int i = 0; i < names.length; i++) names[i] = sources.optJSONObject(i).optString("name");
        new AlertDialog.Builder(this).setTitle(R.string.direct_remove).setItems(names, (dialog, index) ->
            new AlertDialog.Builder(this).setTitle(names[index]).setMessage(R.string.direct_remove_hint)
                .setPositiveButton(R.string.direct_remove, (d, n) -> {
                    JSONArray rest = new JSONArray();
                    boolean any = false;
                    for (int i = 0; i < sources.length(); i++) if (i != index) {
                        JSONObject item = sources.optJSONObject(i);
                        rest.put(item);
                        any |= item.optBoolean("enabled");
                    }
                    if (!any && rest.length() > 0) { toast(getString(R.string.sources_required)); return; }
                    DirectSources.save(preferences, rest);
                    startDirect();
                }).setNegativeButton(R.string.action_cancel, null).show()
        ).setNegativeButton(R.string.action_cancel, null).show();
    }

    private void openMovie(JSONObject movie, JSONObject progress) {
        JSONObject source = sourceForMovie(movie);
        if (source == null) {
            new AlertDialog.Builder(this).setTitle(R.string.media_source_missing).setMessage(movieTitle(movie, null))
                    .setPositiveButton(R.string.media_search, (d, n) -> searchAgain(movie))
                    .setNegativeButton(R.string.media_cancel, null).show();
            return;
        }
        final int parent = state;
        final ViewingSession session = client;
        final LibraryEntry entry = new LibraryEntry(movie, progress);
        setStatus(getString(progress == null ? R.string.media_loading_episodes : R.string.media_loading_progress));
        async(() -> {
            try { return session.detail(source, movie.optString("vodId")); }
            catch (Exception failure) {
                if (!session.isDirect()) throw failure;
                return null;
            }
        }, value -> {
            if (value == null) {
                if (searchButton != null) searchButton.setEnabled(true);
                setStatus(getString(R.string.media_no_episodes));
                directAlternatives(movie);
                return;
            }
            detail = value;
            episodes = value.optJSONArray("episodes");
            validateEpisodes();
            recordFavoriteOpen(session, movie);
            detailParent = parent;
            selectedMovie = movie;
            int index = entry.resumeIndex(episodes.length(), parent == FAVORITES);
            if (index < 0) {
                if (progress != null && entry.resumeIndex(episodes.length(), false) < 0) {
                    toast(getString(R.string.media_episode_missing));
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
        page.addView(text(getString(R.string.media_loading_details), 23, MUTED));
        final String origin = client.libraryId();
        final JSONObject movie = selectedMovie;
        final String sourceKey = movie.optString("sourceKey"), vodId = movie.optString("vodId");
        HISTORY_IO.execute(() -> {
            final JSONObject previous = WatchHistory.sanitizeMovie(movie) == null ? null
                    : watchHistory.find(origin, sourceKey, vodId);
            handler.post(() -> {
                if (ticket == generation && state == DETAIL && client != null && origin.equals(client.libraryId()) && !isFinishing() && !isDestroyed()) renderDetail(previous);
            });
        });
    }

    private void renderDetail(JSONObject previous) {
        basePage();
        JSONObject info = detail == null ? null : detail.optJSONObject("videoInfo");
        String title = movieTitle(selectedMovie, info);
        String metadata = getResources().getQuantityString(R.plurals.media_episode_info, episodes.length(),
                selectedMovie.optString("sourceName"), episodes.length(), selectedMovie.optString("year"),
                selectedMovie.optString("area")).trim();
        String description = info == null || info.isNull("desc") ? ""
                : info.optString("desc").replaceAll("<[^>]*>", "").replace("&nbsp;", " ").trim();
        String backLabel = getString(detailParent == FAVORITES ? R.string.media_back_favorites
                : detailParent == WATCH_HISTORY ? R.string.media_back_history : R.string.media_back_results);
        LibraryEntry entry = new LibraryEntry(selectedMovie, previous);
        int savedIndex = entry.resumeIndex(episodes.length(), false);
        boolean canResume = savedIndex >= 0 && entry.positionFor(savedIndex) > 0;
        boolean small = compact() || getResources().getConfiguration().fontScale > 1.25f;
        int width = dp(contentWidthDp());
        int gap = dp(small ? 6 : 10);

        LinearLayout header = row();
        LinearLayout summary = vertical();
        TextView heading = text(title, small ? 19 : 29, Color.WHITE);
        heading.setMaxLines(small ? 1 : 2);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.setTypeface(null, Typeface.BOLD);
        summary.addView(heading, full(-2));
        TextView source = text(metadata, small ? 14 : 17, ACCENT);
        source.setMaxLines(1);
        source.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (small) {
            heading.setPadding(0, 0, 0, 0);
            source.setPadding(0, 0, 0, 0);
            summary.addView(source, full(-2));
        }
        if (!phone) header.addView(summary, new LinearLayout.LayoutParams(0, -2, 1));
        // Keep the full title, source and synopsis accessible even when the preview is elided.
        String detailsLabel = getString(R.string.media_details);
        Button details = button(detailsLabel, view -> new AlertDialog.Builder(this)
                .setTitle(R.string.media_details)
                .setMessage(title + "\n" + metadata + (description.isEmpty() ? "" : "\n\n" + description))
                .setPositiveButton(R.string.media_done, null).show());
        favoriteButton = button(favoriteLabel(selectedMovie), v -> toggleFavorite(selectedMovie));
        Button back = button(backLabel, v -> returnFromDetail());
        int favoriteWidth = small ? (canResume ? (width - gap) * 45 / 100 : width) : -2;
        LinearLayout actions = small ? row() : header;
        if (phone) {
            page.addView(summary, full(-2));
            pair(header, back, details);
            actions.addView(favoriteButton, full(-2));
        } else {
            // Reserve room for the longer label before a favorite toggle changes the text.
            actions.addView(favoriteButton, detailActionParams(favoriteButton, getString(R.string.media_remove),
                    favoriteWidth, 0));
            header.addView(details, detailActionParams(details, detailsLabel, small ? width / 5 : -2, gap));
            header.addView(back, detailActionParams(back, backLabel, small ? width / 3 : -2, gap));
        }
        page.addView(header, full(-2));
        if (!small) page.addView(source, full(-2));
        if (!description.isEmpty() && !shortScreen()) {
            TextView preview = text(description, small ? 14 : 16, MUTED);
            preview.setMaxLines(small ? 1 : 2);
            preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
            page.addView(preview, full(-2));
        }
        if (!small) page.addView(text(getString(R.string.media_episode_hint), 19, Color.WHITE), spaced(-1, -2));
        if (canResume) {
            String resumeLabel = getString(R.string.media_resume_episode, savedIndex + 1,
                    formatTime(entry.positionFor(savedIndex)));
            Button resume = button(resumeLabel, view -> playFromEntry(entry, savedIndex));
            if (phone) page.addView(primary(resume), spaced(-1, -2));
            else if (small) actions.addView(resume, detailActionParams(resume, resumeLabel, width - favoriteWidth - gap, gap));
            else page.addView(resume, spaced(-1, -2));
        }
        if (small) {
            LinearLayout.LayoutParams params = full(-2);
            params.topMargin = gap;
            params.bottomMargin = gap;
            page.addView(actions, params);
        }

        GridView grid = new GridView(this);
        int spacing = dp(small ? 8 : 12);
        int episodeSize = small ? 16 : 18;
        TextView sample = text(getString(R.string.media_episode, episodes.length()), episodeSize, Color.WHITE);
        int labelWidth = (int) Math.ceil(sample.getPaint().measureText(sample.getText().toString())) + dp(16);
        int fittingColumns = Math.max(1, (width - dp(8) + spacing) / (labelWidth + spacing));
        grid.setNumColumns(Math.min(episodeColumns(), fittingColumns));
        grid.setHorizontalSpacing(spacing);
        grid.setVerticalSpacing(spacing);
        grid.setPadding(dp(4), dp(4), dp(4), dp(4));
        grid.setClipToPadding(false);
        grid.setSelector(android.R.color.transparent);
        grid.setAdapter(new BaseAdapter() {
            public int getCount() { return episodes.length(); }
            public Object getItem(int position) { return episodes.optString(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View convert, ViewGroup parent) {
                TextView cell = text(getString(R.string.media_episode, position + 1), episodeSize, Color.WHITE);
                cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(6), 0, dp(6), 0);
                cell.setBackground(focusBackground());
                if (phone && position == savedIndex) {
                    cell.setTextColor(ACCENT);
                    cell.setTypeface(null, Typeface.BOLD);
                    cell.setBackground(shape(CARD, ACCENT, 2));
                }
                cell.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,
                        Math.max(dp(small ? 48 : 62), cell.getLineHeight() + dp(12))));
                return cell;
            }
        });
        grid.setOnItemClickListener((parent, view, position, id) -> playFromEntry(entry, position));
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        statusText = text(getString(R.string.media_episode_controls, backLabel), 14, MUTED);
        statusText.setMaxLines(1);
        statusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!phone && !shortScreen()) page.addView(statusText, full(-2));
        focusItem(grid, Math.max(0, savedIndex));
    }

    private LinearLayout.LayoutParams detailActionParams(Button action, String longest, int width, int margin) {
        if (width > 0) {
            action.setPadding(dp(6), dp(2), dp(6), dp(2));
            action.setSingleLine(true);
            action.setEllipsize(android.text.TextUtils.TruncateAt.END);
            float measured = action.getPaint().measureText(longest);
            int available = width - action.getPaddingLeft() - action.getPaddingRight() - dp(2);
            if (measured > available) {
                action.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                        Math.max(dp(13), action.getTextSize() * available / measured));
            }
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, -2);
        params.leftMargin = margin;
        return params;
    }


    private class MovieAdapter extends BaseAdapter {
        public int getCount() { return movies.size(); }
        public Object getItem(int position) { return movies.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View convert, ViewGroup parent) {
            JSONObject movie = movies.get(position);
            LinearLayout cell = vertical();
            int inset = dp(compact() ? 10 : 16);
            int pad = dp(shortScreen() ? 6 : 12);
            cell.setPadding(inset, pad, inset, pad);
            cell.setBackground(focusBackground());
            cell.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp((shortScreen() ? 86 : compact() ? 112 : 130) * layout.scale)));
            TextView title = text(movieTitle(movie, null), compact() ? 17 : 21, Color.WHITE);
            title.setTypeface(null, Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(title, new LinearLayout.LayoutParams(-1, 0, 1));
            int summaryId = isFavorite(movie) ? R.string.media_saved_summary : R.string.media_summary;
            TextView source = text(getString(summaryId, movie.optString("sourceName"), movie.optString("year")), 14, ACCENT);
            singleLine(source);
            cell.addView(source);
            TextView remarks = text(movie.optString("remarks", movie.optString("typeName")), 13, MUTED);
            singleLine(remarks);
            if (!shortScreen()) cell.addView(remarks);
            return cell;
        }
    }

    private void showPlayback() {
        generation++;
        state = PLAYING;
        widePlayer = false;
        applyOrientation();
        pausedAtEpisodeEnd = false;
        hasPlaybackError = false;
        lastWatchSaveElapsed = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setFocusable(true);
        // The platform focus tint covers the entire picture on touch devices.
        if (phone && android.os.Build.VERSION.SDK_INT >= 26) playerView.setDefaultFocusHighlightEnabled(false);
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));

        // Media3 owns clicks on its surface. Keep this touch target out of D-pad navigation.
        View picture = new View(this);
        picture.setContentDescription(getString(R.string.media_toggle_controls));
        picture.setOnClickListener(view -> {
            if (!hideHud()) showHud();
        });
        picture.setFocusable(false);
        root.addView(picture, new FrameLayout.LayoutParams(-1, -1));

        attachPlaybackHud(root);
        setContentView(root);
        immersive();
        if (!phone) playerView.requestFocusFromTouch();
        if (!activityStopped) createPlayer();
        showHud();
    }

    // Rebuilding the controls during a window change must not reopen the stream.
    private void attachPlaybackHud(FrameLayout root) {
        boolean small = compact();
        boolean low = shortScreen();
        playbackHud = vertical();
        int inset = dp(low ? 10 : small ? 18 : 38);
        playbackHud.setPadding(inset, dp(low ? 4 : small ? 8 : 12), inset, dp(low ? 6 : small ? 10 : 14));
        playbackHud.setBackgroundColor(0xD9101828);
        LinearLayout info = row();
        playbackTitle = text("", low ? 16 : small ? 19 : 23, Color.WHITE);
        playbackTitle.setSingleLine();
        playbackTitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        info.addView(playbackTitle, new LinearLayout.LayoutParams(0, -2, 1));
        playbackTime = text(getString(R.string.media_preparing), small ? 14 : 16, ACCENT);
        playbackTime.setSingleLine();
        playbackTime.setPadding(dp(8), 0, 0, 0);
        playbackTime.setEllipsize(android.text.TextUtils.TruncateAt.START);
        boolean narrow = phone && layout.width < 560 * layout.scale;
        if (!narrow) info.addView(playbackTime, new LinearLayout.LayoutParams(-2, -2));
        if (phone) {
            Button rotate = primary(button(rotationLabel(), view -> {
                widePlayer = !widePlayer;
                ((Button) view).setText(rotationLabel());
                applyOrientation();
                showHud();
            }));
            LinearLayout.LayoutParams toggle = new LinearLayout.LayoutParams(-2, -2);
            toggle.leftMargin = dp(8);
            info.addView(rotate, toggle);
        }
        playbackHud.addView(info, full(-2));
        if (narrow) {
            playbackTime.setPadding(0, 0, 0, 0);
            playbackHud.addView(playbackTime, full(-2));
        }
        playbackProgress = playbackSeekBar();
        playbackHud.addView(playbackProgress, full(48));

        LinearLayout controls = row();
        previousEpisodeButton = button(getString(R.string.media_previous), view -> playEpisode(episodeIndex - 1));
        playPauseButton = button(getString(R.string.media_pause), view -> togglePlayback());
        nextEpisodeButton = button(getString(R.string.media_next), view -> playEpisode(episodeIndex + 1));
        Button settingsButton = button(getString(R.string.media_playback), view -> showPlaybackSettings());
        Button menuButton = button(getString(R.string.media_menu), view -> playbackMenu());
        Button[] playbackButtons = {previousEpisodeButton, playPauseButton, nextEpisodeButton, settingsButton, menuButton};
        for (Button control : playbackButtons) {
            if (narrow && control == settingsButton) {
                playbackHud.addView(controls);
                controls = row();
                controls.setPadding(0, dp(5), 0, 0);
            }
            control.setId(View.generateViewId());
            control.setOnFocusChangeListener((view, focused) -> { if (focused) showHud(); });
            control.setPadding(dp(3), 0, dp(3), 0);
            control.setSingleLine();
            control.setEllipsize(android.text.TextUtils.TruncateAt.END);
            control.setTextSize(small ? 15 : 17);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                control.setHorizontallyScrolling(false);
                control.setAutoSizeTextTypeUniformWithConfiguration(dp(12), Math.max(dp(13),
                    Math.round(control.getTextSize())), 1, android.util.TypedValue.COMPLEX_UNIT_PX);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(small ? 48 : 52), 1);
            int gap = dp(small ? 2 : 4);
            params.setMargins(gap, 0, gap, 0);
            controls.addView(control, params);
        }
        playbackHud.addView(controls);
        if (!small) {
            TextView hint = text(getString(R.string.media_controls), 14, MUTED);
            hint.setMaxLines(2);
            hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
            playbackHud.addView(hint);
        }
        if (phone) {
            int top = playbackHud.getPaddingTop(), bottom = playbackHud.getPaddingBottom();
            ViewCompat.setOnApplyWindowInsetsListener(playbackHud, (v, insets) -> {
                Insets safe = insets.getInsets(WindowInsetsCompat.Type.displayCutout()
                        | WindowInsetsCompat.Type.mandatorySystemGestures());
                v.setPadding(inset + safe.left, top, inset + safe.right, bottom + safe.bottom);
                return insets;
            });
        }
        root.addView(playbackHud, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        if (phone) ViewCompat.requestApplyInsets(playbackHud);
        if (playbackLoading == null || playbackLoading.getParent() != root) {
            playbackLoading = new ProgressBar(this);
            int spinner = dp(low ? 36 : 56);
            root.addView(playbackLoading, new FrameLayout.LayoutParams(spinner, spinner, Gravity.CENTER));
        }
    }

    private String rotationLabel() {
        return getString(widePlayer ? R.string.phone_portrait : R.string.phone_landscape);
    }

    private android.widget.SeekBar playbackSeekBar() {
        android.widget.SeekBar seek = new android.widget.SeekBar(this);
        seek.setMax(1000);
        seek.setFocusable(false);
        seek.setEnabled(false);
        seek.setContentDescription(getString(R.string.media_seek));
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            private ExoPlayer dragPlayer;
            private int dragEpisode;

            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {
                dragPlayer = player;
                dragEpisode = episodeIndex;
                showHud();
            }

            @Override public void onProgressChanged(android.widget.SeekBar bar, int value, boolean fromUser) {
                if (!fromUser || player == null || player.getDuration() <= 0) return;
                long target = player.getDuration() * value / bar.getMax();
                playbackTime.setText(getString(R.string.media_playing_time,
                    formatTime(target), formatTime(player.getDuration())));
                // Accessibility actions can change the value without a touch gesture.
                if (dragPlayer == null) commitPosition(target);
            }

            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {
                if (player != null && player == dragPlayer && episodeIndex == dragEpisode && player.getDuration() > 0) {
                    commitPosition(player.getDuration() * bar.getProgress() / bar.getMax());
                }
                dragPlayer = null;
            }

            private void commitPosition(long target) {
                if (player == null || !player.isCurrentMediaItemSeekable()) return;
                pausedAtEpisodeEnd = false;
                player.seekTo(target);
                showHud();
            }
        });
        return seek;
    }

    private MediaItem mediaItem(int index) {
        String original = episodes.optString(index);
        String url = proxyPlayback ? client.server.proxyUrl(original) : original;
        MediaItem.Builder item = new MediaItem.Builder().setUri(url).setMediaId(Integer.toString(index));
        String path = android.net.Uri.parse(original).getPath();
        boolean nativeVideo = path != null && path.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4v|mov|webm|mkv|ts|flv)$");
        if (!nativeVideo) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        return item.build();
    }

    private void createPlayer() {
        if (client == null || state != PLAYING || player != null) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final ApiClient playbackClient = client.server;
        androidx.media3.datasource.DataSource.Factory http = () -> new ScopedHttpDataSource(playbackClient);
        androidx.media3.datasource.DataSource.Factory dataSource = client.isDirect()
                ? http : new DefaultDataSource.Factory(this, http);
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
            @Override public void onIsPlayingChanged(boolean playing) {
                // Buffering changes isPlaying without user input. Do not reopen dismissed controls.
                if (!playing) saveWatchProgress(true);
            }
            @Override public void onPlayWhenReadyChanged(boolean ready, int reason) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) showHud();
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
                if (!client.isDirect() && !proxyPlayback) {
                    resumePosition = player == null ? 0 : player.getCurrentPosition();
                    proxyPlayback = true;
                    resumePlay = true;
                    toast(getString(R.string.media_proxy_fallback));
                    releasePlayer();
                    createPlayer();
                } else {
                    hasPlaybackError = true;
                    playbackLoading.setVisibility(View.GONE);
                    AlertDialog.Builder failure = new AlertDialog.Builder(MainActivity.this).setTitle(R.string.media_playback_error)
                        .setMessage(getString(R.string.media_playback_error_hint, error.errorCode))
                        .setPositiveButton(R.string.media_retry, (dialog, which) -> {
                            if (player != null) {
                                episodeIndex = Math.max(0, player.getCurrentMediaItemIndex());
                                resumePosition = Math.max(0, player.getCurrentPosition());
                                resumePlay = player.getPlayWhenReady();
                            }
                            hasPlaybackError = false;
                            releasePlayer();
                            createPlayer();
                        })
                        .setNegativeButton(R.string.media_back_episodes, (dialog, which) -> showDetail());
                    if (client.isDirect()) failure.setNeutralButton(R.string.direct_change,
                            (dialog, which) -> directAlternatives(selectedMovie));
                    failure.show();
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
            String title = getString(R.string.media_player_title, movieTitle(selectedMovie,
                    detail == null ? null : detail.optJSONObject("videoInfo")),
                    episodeIndex + 1, getString(proxyPlayback ? R.string.media_proxy : R.string.media_direct));
            float speed = player.getPlaybackParameters().speed;
            if (speed != 1f) title = getString(R.string.media_player_speed, title, Float.toString(speed));
            String time = getString(player.isPlaying() ? R.string.media_playing_time : R.string.media_paused_time,
                    formatTime(position), duration > 0 ? formatTime(duration) : "--:--");
            if (!playbackTitle.getText().toString().equals(title)) playbackTitle.setText(title);
            if (!playbackProgress.isPressed()) {
                playbackProgress.setEnabled(duration > 0 && player.isCurrentMediaItemSeekable());
                if (!playbackTime.getText().toString().equals(time)) playbackTime.setText(time);
                int progress = duration > 0 ? (int) Math.min(1000, position * 1000 / duration) : 0;
                if (playbackProgress.getProgress() != progress) playbackProgress.setProgress(progress);
            }
            updatePlaybackControls();
            if (playbackHud.getVisibility() == View.VISIBLE) {
                // Focus can stay on Next indefinitely. Only active input should postpone hiding.
                View focused = playbackHud.findFocus();
                if (!hasWindowFocus() || playbackProgress.isPressed() || (focused != null && focused.isPressed())) {
                    resetHudTimeout();
                } else if (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED
                        && !hasPlaybackError && SystemClock.uptimeMillis() >= hudDeadline) {
                    hideHud();
                }
            }
            saveWatchProgress(false);
            handler.postDelayed(this, 500);
        }
    };

    private String formatTime(long milliseconds) {
        long seconds = Math.max(0, milliseconds) / 1000;
        return seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            : String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private void resetHudTimeout() {
        hudDeadline = SystemClock.uptimeMillis() + HUD_TIMEOUT_MS;
    }

    private void showHud() {
        resetHudTimeout();
        if (playbackHud != null) playbackHud.setVisibility(View.VISIBLE);
    }

    private boolean hideHud() {
        if (playbackHud == null || playbackHud.getVisibility() != View.VISIBLE) return false;
        if (playbackHud.hasFocus()) playerView.requestFocusFromTouch();
        playbackHud.setVisibility(View.GONE);
        return true;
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
        String label = getString(pausedAtEpisodeEnd || player.getPlaybackState() == Player.STATE_ENDED
                ? R.string.media_replay : player.getPlayWhenReady() ? R.string.media_pause : R.string.media_play);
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
        if (index < 0) { toast(getString(R.string.media_first)); return; }
        if (index >= episodes.length()) { toast(getString(R.string.media_last)); return; }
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
        String[] options = {
            getString(R.string.media_previous), getString(R.string.media_next), getString(R.string.media_choose),
            getString(client.isDirect() ? R.string.direct_change
                    : proxyPlayback ? R.string.media_switch_direct : R.string.media_switch_proxy),
            getString(R.string.media_playback), getString(R.string.media_restart),
            favoriteLabel(selectedMovie), getString(R.string.media_back_episodes)
        };
        new AlertDialog.Builder(this).setTitle(R.string.media_options).setItems(options, (dialog, which) -> {
            if (player == null) return;
            if (which == 0) {
                playEpisode(episodeIndex - 1);
            } else if (which == 1) {
                playEpisode(episodeIndex + 1);
            } else if (which == 2) {
                String[] labels = new String[episodes.length()];
                for (int i = 0; i < labels.length; i++) labels[i] = getString(R.string.media_episode, i + 1);
                new AlertDialog.Builder(this).setTitle(R.string.media_choose).setSingleChoiceItems(labels, episodeIndex, (choice, index) -> {
                    playEpisode(index);
                    choice.dismiss();
                }).setNegativeButton(R.string.media_cancel, null).show();
            } else if (which == 3) {
                if (client.isDirect()) { directAlternatives(selectedMovie); return; }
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
        }).setNegativeButton(R.string.media_cancel, null).show();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (state == PLAYING && player != null && event.getAction() == KeyEvent.ACTION_DOWN) {
            if (playbackHud != null && playbackHud.getVisibility() == View.VISIBLE) resetHudTimeout();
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
        final String origin = client.libraryId();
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
                        toast(getString(R.string.media_progress_error));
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

    @Override protected void onResume() {
        super.onResume();
        updates.onResume();
    }

    @Override protected void onPause() {
        updates.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        updates.close();
        generation++;
        if (loginAttempt != null) { loginAttempt.cancel(); loginAttempt = null; }
        releasePlayer();
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (state == LOGIN && loginAttempt != null) cancelLogin();
        else if (state == LOGIN) startDirect();
        else if (state == PLAYING) {
            if (phone || !hideHud()) showDetail();
        } else if (state == DETAIL) returnFromDetail();
        else if (state == WATCH_HISTORY || state == FAVORITES) showHome(state);
        else new AlertDialog.Builder(this).setTitle(getString(R.string.media_exit_prompt, getString(R.string.app_name)))
            .setPositiveButton(R.string.media_exit, (dialog, which) -> finish()).setNegativeButton(R.string.media_stay, null).show();
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        View focus = getCurrentFocus();
        if (manager != null && focus != null) manager.hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
