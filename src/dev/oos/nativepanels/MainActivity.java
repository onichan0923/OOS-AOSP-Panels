package dev.oos.nativepanels;

import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.text.LineBreakConfig;
import android.os.*;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textview.MaterialTextView;
import java.util.*;

public final class MainActivity extends AppCompatActivity {
  private final Handler handler = new Handler(Looper.getMainLooper());
  private LinearLayout oosGroup;
  private boolean groupHidden;
  private android.animation.ValueAnimator groupMotion;
  private record SettingRow(String key, MaterialSwitch toggle, View clickableRow, View childLabel) {
    void setEnabled(boolean enabled) {
      toggle.setEnabled(enabled);
      // A preview has its own target that stays active even when replacement is unavailable.
      if (clickableRow != null) clickableRow.setEnabled(enabled);
      if (childLabel != null) childLabel.setAlpha(enabled ? 1f : .38f);
    }
  }
  private final List<SettingRow> settings = new ArrayList<>();
  private final Map<String, Boolean> values = new LinkedHashMap<>();
  private MaterialTextView stateTitle, stateDetail, reportView;
  private ScrollView scroll;
  private final ActivityResultLauncher<String> testNotificationPermission = registerForActivityResult(
      new ActivityResultContracts.RequestPermission(), granted -> {
        if (granted) PillTestNotification.send(this, scroll);
        else PillTestNotification.blocked(this, scroll, false);
      });
  private boolean updating, connected, ready;
  private String report;
  private OnBackPressedCallback back;
  private MaterialButton restartButton;
  private ImageView stateIcon;
  private boolean appliedQs, appliedBattery, revisionChanged, restartRequired;
  private UpdateCheckDialog.Check updates;
  private boolean showIntro;
  private boolean restarting;
  private Bundle availableFeatures = Bundle.EMPTY;
  private final Set<String> pendingSettings = new HashSet<>();
  private PermissionDialogScope permissionScope;
  private final PermissionDialogScope.Observer permissionScopeObserver = this::updatePermissionScope;
  private MaterialTextView permissionScopeStatus;
  private MaterialButton permissionScopeRetry;
  private BluetoothDetailsScope bluetoothDetailsScope;
  private final BluetoothDetailsScope.Observer bluetoothScopeObserver = this::updateBluetoothScope;
  private MaterialTextView bluetoothScopeStatus;
  private MaterialButton bluetoothScopeRetry;
  private OptionalSettingsScope launcherScope, screenshotScope;
  private final OptionalSettingsScope.Observer screenshotScopeObserver = state -> updateHostScope(state, true);
  private final OptionalSettingsScope.Observer launcherScopeObserver = state -> updateHostScope(state, false);

  @Override
  protected void attachBaseContext(Context base) {
    super.attachBaseContext(PanelLanguages.withLocales(base, PanelLanguages.forApp(base)));
  }

  @Override
  public void onCreate(Bundle state) {
    DynamicColors.applyToActivityIfAvailable(this);
    super.onCreate(state);
    setTitle(R.string.launcher_name);
    // Until the host reports its startup values, track changes made here even while offline.
    appliedQs = state == null ? CombinedQsSettings.enabled(this) : state.getBoolean(CombinedQsSettings.QUERY);
    appliedBattery = state == null ? CombinedQsSettings.enabled(this, CombinedQsSettings.HOME_BATTERY)
        : state.getBoolean(CombinedQsSettings.HOME_BATTERY);
    permissionScope = ((PanelApplication)getApplication()).permissionScope();
    bluetoothDetailsScope = ((PanelApplication)getApplication()).bluetoothDetailsScope();
    launcherScope = ((PanelApplication)getApplication()).launcherScope();
    screenshotScope = ((PanelApplication)getApplication()).screenshotScope();
    WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
    getWindow().setStatusBarColor(Color.TRANSPARENT);
    getWindow().setNavigationBarColor(Color.TRANSPARENT);
    boolean light =
        !MaterialColors.isColorLight(color(com.google.android.material.R.attr.colorOnSurface));
    WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
        .setAppearanceLightStatusBars(light);
    WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
        .setAppearanceLightNavigationBars(light);
    back =
        new OnBackPressedCallback(false) {
          @Override
          public void handleOnBackPressed() {
            showHome();
          }
        };
    getOnBackPressedDispatcher().addCallback(this, back);
    report = offlineReport();
    showHome();
    showIntro = HelpDialog.shouldIntroduce(this);
    updates = new ViewModelProvider(this).get(UpdateCheckDialog.Check.class);
    // Start even if another window has focus. Rotation retains the request and its result.
    updates.startIfNeeded();
    updates.result.observe(this, ignored -> handler.post(this::showStartupDialog));
  }

  @Override protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putBoolean(CombinedQsSettings.QUERY, appliedQs);
    out.putBoolean(CombinedQsSettings.HOME_BATTERY, appliedBattery);
  }

  @Override
  protected void onDestroy() {
    permissionScope.removeObserver(permissionScopeObserver);
    bluetoothDetailsScope.removeObserver(bluetoothScopeObserver);
    cancelGroupMotion();
    super.onDestroy();
  }

  @Override
  public void onResume() {
    super.onResume();
    permissionScope.refresh();
    bluetoothDetailsScope.refresh();
    launcherScope.refresh();
    screenshotScope.refresh();
    request("status", null, false);
  }

  @Override protected void onPostResume() {
    super.onPostResume();
    handler.post(this::showStartupDialog);
  }

  @Override public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus) handler.post(this::showStartupDialog);
  }

  private void showStartupDialog() {
    if (updates == null || !hasWindowFocus() || isFinishing() || isDestroyed()
        || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)
        || getSupportFragmentManager().isStateSaved()) return;
    var fragments = getSupportFragmentManager();
    if (fragments.findFragmentByTag(HelpDialog.TAG) != null
        || fragments.findFragmentByTag(UpdateCheckDialog.TAG) != null) return;
    if (showIntro) {
      showHelp();
      return;
    }
    GitHubUpdates.Result result = updates.result.getValue();
    if (result != null && result.status() == GitHubUpdates.Status.AVAILABLE && !updates.promptHandled) {
      new UpdateCheckDialog().showNow(fragments, UpdateCheckDialog.TAG);
    }
  }

  private void showHelp() {
    var fragments = getSupportFragmentManager();
    if (fragments.isStateSaved() || fragments.findFragmentByTag(HelpDialog.TAG) != null) return;
    new HelpDialog().showNow(fragments, HelpDialog.TAG);
    showIntro = false;
  }

  @Override protected void onStart() {
    super.onStart();
    permissionScope.observe(permissionScopeObserver);
    bluetoothDetailsScope.observe(bluetoothScopeObserver);
    launcherScope.observe(launcherScopeObserver);
    screenshotScope.observe(screenshotScopeObserver);
  }

  @Override protected void onStop() {
    permissionScope.removeObserver(permissionScopeObserver);
    launcherScope.removeObserver(launcherScopeObserver);
    screenshotScope.removeObserver(screenshotScopeObserver);
    bluetoothDetailsScope.removeObserver(bluetoothScopeObserver);
    super.onStop();
  }

  private LinearLayout page() {
    permissionScopeStatus = null;
    permissionScopeRetry = null;
    bluetoothScopeStatus = null;
    bluetoothScopeRetry = null;
    LinearLayout content = column();
    content.setPadding(dp(20), dp(12), dp(20), dp(24));
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainer));
    scroll.addView(content);
    ViewCompat.setOnApplyWindowInsetsListener(
        scroll,
        (view, insets) -> {
          androidx.core.graphics.Insets edge =
              insets.getInsets(
                  WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
          view.setPadding(edge.left, edge.top, edge.right, edge.bottom);
          return insets;
        });
    setContentView(scroll);
    ViewCompat.requestApplyInsets(scroll);
    return content;
  }

  private void showHome() {
    back.setEnabled(false);
    reportView = null;
    settings.clear();
    cancelGroupMotion();
    oosGroup = null;
    LinearLayout page = page();
    LinearLayout top = row();
    MaterialTextView title = new MaterialTextView(this) {
      private final TextPaint probe = new TextPaint();

      @Override protected void onMeasure(int widthSpec, int heightSpec) {
        // Account for toolbar actions and insets. Allow wrapping at large font scales.
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
          int width = MeasureSpec.getSize(widthSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
          probe.set(getPaint());
          int size = 26;
          while (size > 16) {
            probe.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size,
                getResources().getDisplayMetrics()));
            if (Layout.getDesiredWidth(getText(), probe) <= width) break;
            size--;
          }
          setTextSize(size);
        }
        super.onMeasure(widthSpec, heightSpec);
      }
    };
    // Keep the version on the title baseline and measure both before sizing the title.
    String version = GitHubUpdates.INSTALLED_LABEL;
    boolean ci = "ci".equals(BuildConfig.BUILD_TYPE);
    String prefix = getTitle() + "\u2002";
    SpannableString heading = new SpannableString(prefix + version + (ci ? "\u00a0CI" : ""));
    int start = prefix.length(), end = start + version.length();
    int versionSize = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14,
        getResources().getDisplayMetrics()));
    heading.setSpan(new AbsoluteSizeSpan(versionSize), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    heading.setSpan(new TypefaceSpan("sans-serif"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    heading.setSpan(new ForegroundColorSpan(color(com.google.android.material.R.attr.colorOnSurfaceVariant)),
        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    if (ci) heading.setSpan(new CiBadge(title), end + 1, heading.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    title.setTag("home_title");
    title.setText(heading);
    title.setContentDescription(getTitle() + " " + getString(R.string.installed_version, version)
        + (ci ? " CI" : ""));
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    title.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
    title.setIncludeFontPadding(false);
    wrapText(title);
    title.setGravity(Gravity.CENTER_VERTICAL);
    title.setMinHeight(dp(64));
    top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    restartButton = iconButton(R.drawable.ic_refresh, getString(R.string.restart_ui));
    restartButton.setTag("restart_ui");
    restartButton.setOnClickListener(v -> confirmRestart());
    top.addView(restartButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
    MaterialButton log = iconButton(R.drawable.ic_diagnostics, getString(R.string.diagnostics));
    log.setOnClickListener(v -> showDiagnostics());
    MaterialButton help = iconButton(R.drawable.ic_help, getString(R.string.help_title));
    help.setTag("help");
    help.setOnClickListener(v -> showHelp());
    for (MaterialButton action : new MaterialButton[] {log, help}) {
      LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(48));
      params.setMarginStart(dp(ci ? 4 : 8));
      top.addView(action, params);
    }
    page.addView(top);
    MaterialCardView state =
        card(color(com.google.android.material.R.attr.colorSecondaryContainer), 28);
    LinearLayout stateRow = row();
    stateRow.setMinimumHeight(dp(60));
    stateRow.setPadding(dp(16), dp(12), dp(16), dp(12));
    int stateColor = color(com.google.android.material.R.attr.colorOnSecondaryContainer);
    stateIcon = icon(R.drawable.ic_link, stateColor);
    stateRow.addView(stateIcon, new LinearLayout.LayoutParams(dp(24), dp(24)));
    LinearLayout texts = column();
    texts.setPadding(dp(14), 0, dp(8), 0);
    stateTitle = label(getString(R.string.connect), 15, true);
    stateTitle.setTag("system_ui_status");
    stateTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    wrapText(stateTitle);
    stateDetail = label(getString(R.string.loading), 12, false);
    wrapText(stateDetail);
    stateDetail.setPadding(0, dp(4), 0, 0);
    stateTitle.setTextColor(stateColor);
    stateDetail.setTextColor(stateColor);
    texts.addView(stateTitle);
    texts.addView(stateDetail);
    stateRow.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
    stateRow.addView(
        icon(R.drawable.ic_arrow, stateColor), new LinearLayout.LayoutParams(dp(20), dp(20)));
    state.addView(stateRow);
    state.setTag("system_ui_status_card");
    state.setClickable(true);
    state.setOnClickListener(
        v -> {
          if (restartRequired) confirmRestart();
          else if (connected) showDiagnostics();
          else showSetup();
        });
    margin(state, 4, 0);
    page.addView(state);
    LinearLayout quick = section(page, R.string.section_quick);
    feature(quick, "combined_qs", R.string.combined_qs, R.string.combined_desc, R.drawable.ic_combined_qs);
    feature(quick, Protocol.QS_CLOCK_SECONDS, R.string.qs_clock_seconds, 0, R.drawable.ic_clock);
    feature(quick, CombinedQsSettings.HOME_BATTERY, R.string.home_battery, R.string.home_battery_desc,
        R.drawable.ic_battery);

    // Keep the heading and the preview hint inside the animated container.
    oosGroup = column();
    page.addView(oosGroup, new LinearLayout.LayoutParams(-1, -2));
    groupHidden = CombinedQsSettings.enabled(this);
    oosGroup.setVisibility(groupHidden ? View.GONE : View.VISIBLE);
    LinearLayout panels = section(oosGroup, R.string.section_oos);
    feature(panels, "internet", R.string.internet, 0, R.drawable.ic_wifi);
    feature(panels, "modes", R.string.modes, 0, R.drawable.ic_dnd);
    feature(panels, "bluetooth", R.string.bluetooth, 0, R.drawable.ic_bluetooth);
    feature(panels, "media", R.string.media, 0, R.drawable.ic_audio);
    feature(panels, "users", R.string.users, 0, R.drawable.ic_users);
    feature(panels, "privacy", R.string.privacy, 0, R.drawable.ic_privacy);
    feature(panels, "flashlight", R.string.flashlight, 0, R.drawable.ic_flashlight);

    LinearLayout notifications = section(page, R.string.section_notifications);
    feature(notifications, "notification_cards", R.string.notification_cards,
        R.string.notification_cards_desc, R.drawable.ic_diagnostics);
    feature(notifications, "channels", R.string.channels, R.string.channels_desc, R.drawable.ic_channels);
    feature(notifications, Protocol.LOCK_OVERFLOW, R.string.lock_overflow,
        R.string.lock_overflow_desc, R.drawable.ic_notification_pill);
    feature(notifications, Protocol.LOCK_CAPSULE_COLORS, R.string.lock_capsule_colors, 0,
        R.drawable.ic_notification_pill);

    LinearLayout previews = section(page, R.string.section_previews);
    feature(previews, Protocol.CLIPBOARD, R.string.clipboard_overlay, R.string.clipboard_overlay_desc,
        R.drawable.ic_copy);
    feature(previews, Protocol.CLIPBOARD_TOAST, R.string.clipboard_sync_toast, 0, R.drawable.ic_dnd);
    feature(previews, CombinedQsSettings.SCREENSHOT, R.string.screenshot_preview, R.string.screenshot_desc,
        R.drawable.ic_screenshot);
    feature(previews, CombinedQsSettings.HIDE_MIND_SPACE, R.string.screenshot_hide_mind_space, 0,
        R.drawable.ic_bookmark_add);
    feature(previews, CombinedQsSettings.SHOW_DELETE, R.string.screenshot_show_delete, 0,
        R.drawable.ic_screenshot_delete);

    LinearLayout system = section(page, R.string.section_system);
    feature(system, CombinedQsSettings.PERMISSION_DIALOG, R.string.permission_dialogs,
        R.string.permission_dialogs_desc, R.drawable.ic_privacy);
    feature(system, CombinedQsSettings.BLUETOOTH_DETAILS, R.string.bluetooth_details,
        R.string.bluetooth_details_desc, R.drawable.ic_bluetooth);
    feature(system, "ime", R.string.ime, R.string.ime_desc, R.drawable.ic_keyboard);
    feature(system, CombinedQsSettings.LAUNCHER_ICONS, R.string.launcher_icons,
        R.string.launcher_icons_desc, R.drawable.ic_refresh);

    LinearLayout about = section(page, R.string.section_about);
    aboutAction(about, R.string.check_updates, R.drawable.ic_refresh, v -> {
      updates.promptHandled = true;
      updates.start();
      new UpdateCheckDialog().showNow(getSupportFragmentManager(), UpdateCheckDialog.TAG);
    });
    aboutAction(about, R.string.license_title, R.drawable.ic_diagnostics,
        v -> new LicenseDialog().showNow(getSupportFragmentManager(), "license"));

    updatePermissionScope(permissionScope.state());
    updateBluetoothScope(bluetoothDetailsScope.state());
    updateHostScope(launcherScope.state(), false);
    updateHostScope(screenshotScope.state(), true);
    updateState();
  }

  private MaterialTextView supportingText(String text) {
    MaterialTextView view = label(text, 14, false);
    wrapText(view);
    view.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
    return view;
  }

  static void wrapText(TextView text) {
    text.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
    if (Build.VERSION.SDK_INT >= 33) {
      Locale locale = text.getResources().getConfiguration().getLocales().get(0);
      text.setLineBreakWordStyle("ja".equals(locale.getLanguage())
          ? LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE : LineBreakConfig.LINE_BREAK_WORD_STYLE_NONE);
    }
  }

  private LinearLayout section(LinearLayout page, int title) {
    MaterialTextView heading = label(getString(title), 14, true);
    ViewCompat.setAccessibilityHeading(heading, true);
    heading.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
    heading.setPadding(dp(16), dp(20), dp(16), dp(8));
    page.addView(heading);
    if (title == R.string.section_oos) {
      MaterialTextView hint = supportingText(getString(R.string.try_hint));
      hint.setPadding(dp(16), 0, dp(16), dp(10));
      page.addView(hint);
    }
    LinearLayout list = column();
    page.addView(list, new LinearLayout.LayoutParams(-1, -2));
    return list;
  }

  private void addItem(LinearLayout list, View content) {
    MaterialCardView item = card(color(com.google.android.material.R.attr.colorSurfaceBright), 28);
    int count = list.getChildCount();
    if (count > 0) {
      MaterialCardView previous = (MaterialCardView)list.getChildAt(count - 1);
      previous.setShapeAppearanceModel(previous.getShapeAppearanceModel().toBuilder()
          .setBottomLeftCornerSize(dp(4)).setBottomRightCornerSize(dp(4)).build());
      item.setShapeAppearanceModel(item.getShapeAppearanceModel().toBuilder()
          .setTopLeftCornerSize(dp(4)).setTopRightCornerSize(dp(4)).build());
    }
    item.addView(content, new FrameLayout.LayoutParams(-1, -2));
    margin(item, count == 0 ? 0 : 2, 0);
    list.addView(item);
  }

  private void aboutAction(LinearLayout list, int title, int icon, View.OnClickListener listener) {
    MaterialButton button = new MaterialButton(this, null,
        androidx.appcompat.R.attr.borderlessButtonStyle);
    button.setText(title);
    button.setTextSize(16);
    button.setAllCaps(false);
    button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    button.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
    button.setIconResource(icon);
    button.setIconTint(ColorStateList.valueOf(color(com.google.android.material.R.attr.colorOnSurfaceVariant)));
    button.setIconGravity(MaterialButton.ICON_GRAVITY_START);
    button.setIconSize(dp(24));
    button.setIconPadding(dp(16));
    button.setInsetTop(0);
    button.setInsetBottom(0);
    button.setMinHeight(dp(60));
    button.setPaddingRelative(dp(20), dp(10), dp(16), dp(10));
    button.setOnClickListener(listener);
    addItem(list, button);
  }

  private void feature(LinearLayout list, String key, int titleId, int description, int iconRes) {
    boolean preview = Protocol.oosPanel(key) || "ime".equals(key);
    boolean dependent = CombinedQsSettings.screenshotOption(key) || Protocol.QS_CLOCK_SECONDS.equals(key);
    boolean compact = dependent || Protocol.CLIPBOARD_TOAST.equals(key) || Protocol.LOCK_CAPSULE_COLORS.equals(key);
    LinearLayout body = column();
    LinearLayout line = row();
    line.setPaddingRelative(0, 0, dp(16), 0);
    LinearLayout labelArea = row();
    labelArea.setMinimumHeight(dp(compact ? 56 : 64));
    labelArea.setPaddingRelative(dp(compact ? 36 : 16), dp(10), dp(12), dp(10));
    int iconSize = dp(compact ? 24 : 36);
    ImageView symbol = icon(iconRes, color(compact ? com.google.android.material.R.attr.colorOnSurfaceVariant
        : com.google.android.material.R.attr.colorOnPrimaryContainer));
    if (!compact) {
      GradientDrawable circle = new GradientDrawable();
      circle.setShape(GradientDrawable.OVAL);
      circle.setColor(color(com.google.android.material.R.attr.colorPrimaryContainer));
      symbol.setBackground(circle);
      symbol.setPadding(dp(7), dp(7), dp(7), dp(7));
    }
    labelArea.addView(symbol, new LinearLayout.LayoutParams(iconSize, iconSize));
    String title = getString(titleId);
    LinearLayout titles = column();
    titles.setPaddingRelative(dp(compact ? 16 : 12), 0, 0, 0);
    MaterialTextView name = label(title, 16, !compact);
    wrapText(name);
    titles.addView(name);
    if (description != 0) {
      MaterialTextView summary = supportingText(getString(description));
      summary.setPadding(0, dp(3), 0, 0);
      titles.addView(summary);
    }
    labelArea.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
    line.addView(labelArea, new LinearLayout.LayoutParams(0, -2, 1));

    MaterialSwitch toggle = new MaterialSwitch(this);
    toggle.setTag(key);
    toggle.setOnCheckedChangeListener((button, checked) -> changeSetting(key, checked));
    settings.add(new SettingRow(key, toggle, preview ? null : line, dependent ? labelArea : null));
    if (preview) {
      toggle.setContentDescription(getString(R.string.replace_accessible, title));
      int tint = color(com.google.android.material.R.attr.colorOnSurfaceVariant);
      LinearLayout.LayoutParams open = new LinearLayout.LayoutParams(dp(18), dp(18));
      open.setMarginStart(dp(8));
      labelArea.addView(icon(R.drawable.ic_open, tint), open);
      labelArea.setTag("preview_" + key);
      String action = getString("ime".equals(key) ? R.string.open_picker : R.string.open_panel);
      labelArea.setContentDescription(title + " · " + action);
      labelArea.setTooltipText(action);
      labelArea.setOnClickListener(v -> preview(key));
      ripple(labelArea);
      View divider = new View(this);
      divider.setBackgroundColor(color(com.google.android.material.R.attr.colorOutlineVariant));
      LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(dp(1), dp(28));
      space.setMarginEnd(dp(12));
      line.addView(divider, space);
    } else {
      // One TalkBack target for the entire setting, including its summary and checked state.
      toggle.setContentDescription(description == 0 ? title : title + "\n" + getString(description));
      labelArea.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
      line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      line.setFocusable(false);
      line.setOnClickListener(v -> { if (toggle.isEnabled()) toggle.performClick(); });
      ripple(line);
    }
    line.addView(toggle, new LinearLayout.LayoutParams(-2, dp(48)));
    body.addView(line);
    if (Protocol.LOCK_OVERFLOW.equals(key)) addNotificationTest(body);
    String scope = switch (key) {
      case CombinedQsSettings.PERMISSION_DIALOG -> "permission";
      case CombinedQsSettings.BLUETOOTH_DETAILS -> "bluetooth";
      case CombinedQsSettings.SCREENSHOT -> "screenshot";
      case CombinedQsSettings.LAUNCHER_ICONS -> "launcher";
      default -> null;
    };
    if (scope != null) addScopeControls(body, scope);
    addItem(list, body);
  }

  private void ripple(View view) {
    TypedValue ripple = new TypedValue();
    if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true))
      view.setBackgroundResource(ripple.resourceId);
  }

  private void preview(String key) {
    if ("ime".equals(key)) {
      // The picker service checks the calling client. Use the foreground Activity/display.
      getSystemService(android.view.inputmethod.InputMethodManager.class).showInputMethodPicker();
      return;
    }
    request("test", key, false);
    handler.postDelayed(() -> request("status", null, false), 1800);
  }

  private MaterialButton secondaryAction(LinearLayout body, String tag) {
    MaterialButton action = new MaterialButton(this, null,
        com.google.android.material.R.attr.materialButtonTonalStyle);
    action.setTag(tag);
    action.setAllCaps(false);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
    params.setMarginStart(dp(16));
    params.setMarginEnd(dp(16));
    params.gravity = Gravity.END;
    params.bottomMargin = dp(8);
    body.addView(action, params);
    return action;
  }

  private void addNotificationTest(LinearLayout body) {
    MaterialButton test = secondaryAction(body, "send_test_notification");
    test.setText(R.string.send_test_notification);
    test.setOnClickListener(v -> {
      String permission = android.Manifest.permission.POST_NOTIFICATIONS;
      if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED)
        testNotificationPermission.launch(permission);
      else PillTestNotification.send(this, scroll);
    });
  }

  private void addScopeControls(LinearLayout body, String tag) {
    MaterialTextView status = supportingText("");
    status.setTag(tag + "_scope_status");
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    status.setPadding(dp(16), 0, dp(16), dp(10));
    body.addView(status);
    MaterialButton retry = secondaryAction(body, tag + "_scope_retry");
    if ("permission".equals(tag)) {
      permissionScopeStatus = status;
      permissionScopeRetry = retry;
    } else if ("bluetooth".equals(tag)) {
      bluetoothScopeStatus = status;
      bluetoothScopeRetry = retry;
    }
  }

  private void changeSetting(String key, boolean checked) {
    if (updating) return;
    if (Protocol.isFeature(key)) {
      request("set", key, checked);
      return;
    }
    boolean combined = "combined_qs".equals(key);
    if (!CombinedQsSettings.setEnabled(this, combined ? CombinedQsSettings.QUERY : key, checked)) {
      updateState();
      Snackbar.make(scroll, R.string.combined_save_failed, Snackbar.LENGTH_LONG).show();
    } else if (combined || CombinedQsSettings.HOME_BATTERY.equals(key)) {
      if (combined) updateOosCards(checked, true);
      updateState();
      request("status", null, false);
    } else if (CombinedQsSettings.PERMISSION_DIALOG.equals(key)) permissionScope.request();
    else if (CombinedQsSettings.BLUETOOTH_DETAILS.equals(key)) bluetoothDetailsScope.request();
    else if (CombinedQsSettings.LAUNCHER_ICONS.equals(key)) launcherScope.request();
    else if (CombinedQsSettings.SCREENSHOT.equals(key)) {
      updateState();
      screenshotScope.request();
    }
  }

  private void updateHostScope(OptionalSettingsScope.State state, boolean screenshot) {
    OptionalSettingsScope scope = screenshot ? screenshotScope : launcherScope;
    String tag = screenshot ? "screenshot" : "launcher";
    MaterialTextView status = scroll.findViewWithTag(tag + "_scope_status");
    if (status == null) return;
    MaterialButton retry = scroll.findViewWithTag(tag + "_scope_retry");
    int text = switch (state) {
      case OFF -> 0;
      case CONNECTING -> R.string.permission_scope_connecting;
      case REQUESTING -> screenshot ? R.string.screenshot_scope_requesting : R.string.launcher_scope_requesting;
      case ADDED -> screenshot ? R.string.screenshot_scope_ready : R.string.launcher_scope_ready;
      case READY -> screenshot ? R.string.screenshot_restarted : R.string.launcher_restarted;
      case ROOT_PENDING -> R.string.root_pending;
      case ROOT_DENIED -> R.string.root_denied;
      case ROOT_TIMEOUT -> R.string.root_timeout;
      case ROOT_FAILED -> screenshot ? R.string.screenshot_restart_failed : R.string.launcher_restart_failed;
      default -> screenshot ? R.string.screenshot_scope_setup : R.string.launcher_scope_setup;
    };
    status.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
    if (text != 0) status.setText(text);
    updateScopeButton(retry, state, R.string.permission_scope_retry,
        screenshot ? R.string.restart_screenshot : R.string.restart_launcher, scope::request, scope::restart);
  }

  private void updatePermissionScope(OptionalSettingsScope.State state) {
    if (permissionScopeStatus == null || permissionScopeRetry == null) return;
    int message = switch (state) {
      case CONNECTING -> R.string.permission_scope_connecting;
      case MISSING -> R.string.permission_scope_missing;
      case REQUESTING -> R.string.permission_scope_requesting;
      case ADDED -> R.string.permission_scope_added;
      case FAILED -> R.string.permission_scope_failed;
      case UNAVAILABLE -> R.string.permission_scope_unavailable;
      case ROOT_PENDING -> R.string.permission_scope_root_pending;
      case READY -> R.string.permission_scope_ready;
      case ROOT_DENIED -> R.string.permission_scope_root_denied;
      case ROOT_TIMEOUT -> R.string.permission_scope_root_timeout;
      case ROOT_FAILED -> R.string.permission_scope_root_failed;
      case OFF -> 0;
    };
    permissionScopeStatus.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
    if (message != 0) permissionScopeStatus.setText(message);
    updateScopeButton(permissionScopeRetry, state, R.string.permission_scope_retry, R.string.restart_permission,
        permissionScope::request, permissionScope::restart);
  }

  private void updateBluetoothScope(BluetoothDetailsScope.State state) {
    if (bluetoothScopeStatus == null || bluetoothScopeRetry == null) return;
    int message = switch (state) {
      case CONNECTING -> R.string.bluetooth_scope_connecting;
      case MISSING -> R.string.bluetooth_scope_missing;
      case REQUESTING -> R.string.bluetooth_scope_requesting;
      case ADDED -> R.string.bluetooth_scope_added;
      case FAILED -> R.string.bluetooth_scope_failed;
      case UNAVAILABLE -> R.string.bluetooth_scope_unavailable;
      case ROOT_PENDING -> R.string.bluetooth_scope_root_pending;
      case READY -> R.string.bluetooth_scope_ready;
      case ROOT_DENIED -> R.string.bluetooth_scope_root_denied;
      case ROOT_TIMEOUT -> R.string.bluetooth_scope_root_timeout;
      case ROOT_FAILED -> R.string.bluetooth_scope_root_failed;
      case OFF -> 0;
    };
    bluetoothScopeStatus.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
    if (message != 0) bluetoothScopeStatus.setText(message);
    updateScopeButton(bluetoothScopeRetry, state, R.string.bluetooth_scope_retry, R.string.restart_bluetooth,
        bluetoothDetailsScope::request, bluetoothDetailsScope::restart);
  }

  private void updateScopeButton(MaterialButton button, OptionalSettingsScope.State state, int setupLabel,
      int restartLabel, Runnable setup, Runnable restart) {
    boolean pending = state == OptionalSettingsScope.State.ROOT_PENDING;
    boolean scoped = pending || state.canRestart();
    boolean visible = scoped || state == OptionalSettingsScope.State.MISSING
        || state == OptionalSettingsScope.State.FAILED || state == OptionalSettingsScope.State.UNAVAILABLE;
    button.setText(scoped ? restartLabel : setupLabel);
    button.setOnClickListener(v -> { if (scoped) restart.run(); else setup.run(); });
    button.setEnabled(visible && !pending);
    button.setVisibility(visible ? View.VISIBLE : View.GONE);
  }

  private void cancelGroupMotion() {
    if (groupMotion == null) return;
    groupMotion.removeAllListeners();
    groupMotion.removeAllUpdateListeners();
    groupMotion.cancel();
    groupMotion = null;
  }

  private void updateOosCards(boolean hide, boolean animate) {
    LinearLayout group = oosGroup;
    if (group == null || hide == groupHidden) return;
    groupHidden = hide;
    int runningHeight = group.getLayoutParams().height;
    int from = group.getVisibility() == View.GONE ? 0
        : groupMotion != null && runningHeight >= 0 ? runningHeight : group.getHeight();
    float fromAlpha = group.getVisibility() == View.GONE ? 0f : group.getAlpha();
    cancelGroupMotion();
    ViewGroup.LayoutParams lp = group.getLayoutParams();
    boolean motion = animate && android.animation.ValueAnimator.areAnimatorsEnabled()
        && group.isAttachedToWindow() && ((View)group.getParent()).getWidth() > 0;
    if (!motion) {
      group.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
      lp.height = -2; group.setLayoutParams(lp);
      group.setAlpha(1f);
      group.setVisibility(hide ? View.GONE : View.VISIBLE);
      return;
    }
    // A single clipped container also moves the settings below it. On reversal,
    // start from the current height and alpha, even before the next layout pass.
    int width = group.getWidth();
    if (width <= 0) {
      View parent = (View)group.getParent();
      width = parent.getWidth() - parent.getPaddingStart() - parent.getPaddingEnd();
    }
    group.setVisibility(View.VISIBLE);
    group.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    int to = hide ? 0 : group.getMeasuredHeight();
    lp.height = from; group.setLayoutParams(lp); group.setAlpha(fromAlpha);
    group.setImportantForAccessibility(hide ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
    android.animation.ValueAnimator animator = android.animation.ValueAnimator.ofFloat(0f, 1f);
    groupMotion = animator;
    animator.setDuration(hide ? 230 : 300);
    animator.setInterpolator(new android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f));
    animator.addUpdateListener(a -> {
      float t = (Float)a.getAnimatedValue();
      lp.height = Math.round(from + (to - from) * t);
      group.setLayoutParams(lp);
      group.setAlpha(fromAlpha + ((hide ? 0f : 1f) - fromAlpha) * t);
    });
    animator.addListener(new android.animation.AnimatorListenerAdapter() {
      @Override public void onAnimationEnd(android.animation.Animator ended) {
        groupMotion = null;
        group.setVisibility(hide ? View.GONE : View.VISIBLE);
        lp.height = -2; group.setLayoutParams(lp);
        group.setAlpha(1f);
        group.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
      }
    });
    animator.start();
  }

  private void showDiagnostics() {
    cancelGroupMotion();
    oosGroup = null;
    settings.clear();
    back.setEnabled(true);
    LinearLayout page = page();
    LinearLayout toolbar = row();
    MaterialButton backButton = iconButton(R.drawable.ic_back, getString(R.string.back));
    backButton.setOnClickListener(v -> showHome());
    toolbar.addView(backButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
    MaterialTextView title = label(getString(R.string.diagnostics), 24, true);
    title.setPadding(dp(12), 0, 0, 0);
    toolbar.addView(title);
    page.addView(toolbar);
    MaterialTextView intro = label(getString(R.string.diagnostics_hint), 14, false);
    margin(intro, 20, 18);
    page.addView(intro);
    LinearLayout actions = row();
    MaterialButton refresh =
        new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle);
    refresh.setText(getString(R.string.refresh));
    refresh.setIconResource(R.drawable.ic_refresh);
    refresh.setOnClickListener(v -> request("status", null, false));
    actions.addView(refresh, new LinearLayout.LayoutParams(0, dp(52), 1));
    MaterialButton copy = new MaterialButton(this);
    copy.setText(getString(R.string.copy_log));
    copy.setIconResource(R.drawable.ic_copy);
    copy.setOnClickListener(
        v -> {
          getSystemService(ClipboardManager.class)
              .setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), diagnosticReport()));
          Snackbar.make(scroll, getString(R.string.log_copied), Snackbar.LENGTH_SHORT).show();
        });
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(52), 1);
    cp.setMarginStart(dp(10));
    actions.addView(copy, cp);
    page.addView(actions);
    MaterialCardView box =
        card(color(com.google.android.material.R.attr.colorSurfaceBright), 24);
    margin(box, 18, 0);
    reportView = label(diagnosticReport(), 13, false);
    reportView.setTypeface(Typeface.MONOSPACE);
    reportView.setTextIsSelectable(true);
    reportView.setPadding(dp(18), dp(18), dp(18), dp(18));
    box.addView(reportView);
    page.addView(box);
    request("status", null, false);
  }

  private void showSetup() {
    new MaterialAlertDialogBuilder(this)
        .setTitle(getString(R.string.connect))
        .setMessage(getString(R.string.setup_steps))
        .setPositiveButton(getString(R.string.check_again), (d, w) -> request("status", null, false))
        .setNegativeButton(getString(R.string.close), null)
        .show();
  }

  private void confirmRestart() {
    if (restarting) return;
    new MaterialAlertDialogBuilder(this)
        .setTitle(R.string.restart_title)
        .setMessage(R.string.restart_explain)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.restart, (dialog, which) -> restartSystemUi())
        .show();
  }

  private void updateRestartActions() {
    restartButton.setEnabled(!restarting);
    String action = getString(restarting ? R.string.root_pending : R.string.restart_ui);
    restartButton.setContentDescription(action);
    restartButton.setTooltipText(action);
    restartRequired = revisionChanged || appliedQs != CombinedQsSettings.enabled(this)
        || appliedBattery != CombinedQsSettings.enabled(this, CombinedQsSettings.HOME_BATTERY);
    stateIcon.setImageResource(restartRequired ? R.drawable.ic_refresh : R.drawable.ic_link);
    int status = restarting ? R.string.root_pending : restartRequired ? R.string.restart_required
        : ready ? R.string.connected : connected ? R.string.preparing : R.string.offline;
    stateTitle.setText(status);
    stateDetail.setVisibility(restarting || restartRequired || ready ? View.GONE : View.VISIBLE);
    stateDetail.setText(connected ? R.string.pending : R.string.setup_hint);
  }

  private void restartSystemUi() {
    if (restarting) return;
    boolean requestedQs = CombinedQsSettings.enabled(this);
    boolean requestedBattery = CombinedQsSettings.enabled(this, CombinedQsSettings.HOME_BATTERY);
    restarting = true;
    updateRestartActions();
    new Thread(
            () -> {
              String message;
              boolean requested = false;
              try {
                RootRestart.Result result = RootRestart.restart();
                requested = result == RootRestart.Result.REQUESTED;
                switch (result) {
                  case REQUESTED:
                    message = getString(R.string.restart_requested);
                    break;
                  case DENIED:
                    message = getString(R.string.root_denied);
                    break;
                  case TIMEOUT:
                    message = getString(R.string.root_timeout);
                    break;
                  case NOT_RUNNING:
                    message = getString(R.string.ui_stopped);
                    break;
                  default:
                    message = getString(R.string.restart_failed);
                }
              } catch (java.io.IOException e) {
                message = getString(R.string.shell_failed);
              }
              String resultMessage = message;
              boolean didRequest = requested;
              handler.post(
                  () -> {
                    restarting = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (didRequest) {
                      // Separate mode and hosts without a battery view cannot report both values.
                      // A live status reply supersedes this fallback on reconnect.
                      appliedQs = requestedQs;
                      appliedBattery = requestedBattery;
                    }
                    updateRestartActions();
                    Snackbar.make(scroll, resultMessage, Snackbar.LENGTH_LONG).show();
                    if (didRequest) {
                      for (long delay : new long[] {1500, 4000, 8000})
                        handler.postDelayed(
                            () -> {
                              if (!isFinishing() && !isDestroyed()) request("status", null, false);
                            },
                            delay);
                    }
                  });
            },
            "RootRestart")
        .start();
  }

  private String offlineReport() {
    DiagnosticSnapshot.Record saved = DiagnosticSnapshot.read(this);
    if (saved == null) return getString(R.string.disconnected);
    String when = java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(saved.time()));
    return getString(R.string.disconnected) + "\n\n" + getString(R.string.saved_diagnostics, when) + "\n" + saved.text();
  }

  private String diagnosticReport() {
    return report + ScreenshotSettingsProvider.diagnostic(this) + "\n\n" + PermissionDialogSettings.diagnostic(this);
  }

  private void request(String command, String feature, boolean enabled) {
    if (!"status".equals(command) && !connected) {
      updateState();
      showSetup();
      return;
    }
    if ("set".equals(command)) {
      if ((enabled && !availableFeatures.getBoolean(feature)) || !pendingSettings.add(feature)) {
        updateState();
        return;
      }
      updateState();
    }
    Intent intent =
        new Intent(Protocol.ACTION)
            .setPackage(Protocol.TARGET)
            .putExtra("locales", PanelLanguages.forApp(this).toLanguageTags())
            .putExtra("command", command)
            .putExtra("feature", feature)
            .putExtra("enabled", enabled)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
    if ("status".equals(command)) SystemUiStartupSettings.include(this, intent);
    sendOrderedBroadcast(
        intent,
        null,
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context context, Intent ignored) {
            if (isFinishing() || isDestroyed()) return;
            if ("set".equals(command)) pendingSettings.remove(feature);
            Bundle state = getResultExtras(false);
            connected = getResultCode() != 0 && acceptSystemUiState(state);
            if (connected || "status".equals(command)) updateHostRevision();
            if (!connected) {
              ready = false;
              availableFeatures = Bundle.EMPTY;
            }
            if (connected && getResultData() != null) {
              report = getResultData();
              DiagnosticSnapshot.remember(context, report);
            } else report = offlineReport();
            updateState();
            if (!connected && !"status".equals(command)) showSetup();
            else if (getResultCode() == Protocol.UNAVAILABLE)
              Snackbar.make(scroll, R.string.feature_unavailable, Snackbar.LENGTH_LONG).show();
            else if (getResultCode() < 0 && !"status".equals(command))
              Snackbar.make(scroll, "ime".equals(feature) ? getString(R.string.ime_update_failed) : getString(R.string.open_failed), Snackbar.LENGTH_LONG)
                  .setAction(getString(R.string.view_log), v -> showDiagnostics())
                  .show();
          }
        },
        handler,
        0,
        null,
        null);
  }

  private void updateHostRevision() {
    // Reuse the pre-upgrade marker. Only a compatible reply advances it, so a failed
    // restart or reopening settings cannot silently clear the reminder.
    SharedPreferences prefs = getSharedPreferences("update_restart_prompt", MODE_PRIVATE);
    String previous = prefs.getString("seen_system_ui_revision", null);
    String current = BuildConfig.SYSTEM_UI_REVISION;
    revisionChanged = !connected && previous != null && !current.equals(previous);
    if (connected && !current.equals(previous))
      prefs.edit().putString("seen_system_ui_revision", current).apply();
  }

  private boolean acceptSystemUiState(Bundle state) {
    if (!Protocol.hasLiveState(state)) return false;
    ready = state.getBoolean("ready");
    appliedQs = state.getBoolean(CombinedQsSettings.QUERY, appliedQs);
    appliedBattery = state.getBoolean(CombinedQsSettings.HOME_BATTERY, appliedBattery);
    availableFeatures = state.getBundle(Protocol.AVAILABLE);
    for (String key : Protocol.KEYS) values.put(key, state.getBoolean(key));
    return true;
  }

  private void updateState() {
    updateRestartActions();
    boolean combined = CombinedQsSettings.enabled(this);
    updateOosCards(combined, false);
    updating = true;
    for (SettingRow item : settings) {
      String key = item.key();
      MaterialSwitch toggle = item.toggle();
      if (CombinedQsSettings.screenshotOption(key)) {
        item.setEnabled(CombinedQsSettings.enabled(this, CombinedQsSettings.SCREENSHOT));
        toggle.setChecked(CombinedQsSettings.enabled(this, key));
      } else if ("combined_qs".equals(key) || CombinedQsSettings.standalone(key)) {
        toggle.setChecked(CombinedQsSettings.enabled(this, "combined_qs".equals(key) ? CombinedQsSettings.QUERY : key));
      } else {
        boolean stored = Boolean.TRUE.equals(values.get(key));
        toggle.setChecked(stored);
        // An unavailable hook can still be turned off if the host confirms it was enabled.
        item.setEnabled(connected && !pendingSettings.contains(key)
            && (combined || !Protocol.QS_CLOCK_SECONDS.equals(key))
            && (availableFeatures.getBoolean(key) || (stored && !"ime".equals(key))));
      }
    }
    updating = false;
    if (reportView != null) reportView.setText(diagnosticReport());
  }

  private int color(int attr) {
    return MaterialColors.getColor(this, attr, "NativePanels");
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.HORIZONTAL);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private MaterialTextView label(String value, int size, boolean bold) {
    MaterialTextView t = new MaterialTextView(this);
    t.setText(value);
    t.setTextSize(size);
    t.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
    if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    t.setIncludeFontPadding(false);
    return t;
  }

  private MaterialCardView card(int background, int radius) {
    MaterialCardView c = new MaterialCardView(this);
    c.setCardBackgroundColor(background);
    c.setRadius(dp(radius));
    c.setCardElevation(0);
    c.setStrokeWidth(0);
    return c;
  }

  private ImageView icon(int res, int tint) {
    ImageView i = new ImageView(this);
    i.setImageResource(res);
    i.setImageTintList(ColorStateList.valueOf(tint));
    i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    return i;
  }

  private MaterialButton iconButton(int resource, String label) {
    MaterialButton b = (MaterialButton) getLayoutInflater().inflate(R.layout.icon_button, null);
    b.setIconResource(resource);
    b.setContentDescription(label);
    b.setTooltipText(label);
    return b;
  }

  private void margin(View v, int top, int bottom) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(top);
    p.bottomMargin = dp(bottom);
    v.setLayoutParams(p);
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
