package dev.oos.nativepanels;

import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.Layout;
import android.text.TextPaint;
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
  private final Map<String, MaterialSwitch> switches = new LinkedHashMap<>();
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
  private UpdateCheckDialog.Check updates;
  private boolean restarting;
  private boolean receivedSystemUiStatus;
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
    permissionScope = ((PanelApplication)getApplication()).permissionScope();
    bluetoothDetailsScope = ((PanelApplication)getApplication()).bluetoothDetailsScope();
    launcherScope = ((PanelApplication)getApplication()).launcherScope();
    screenshotScope = ((PanelApplication)getApplication()).screenshotScope();
    getSupportFragmentManager().setFragmentResultListener(
        UpdateRestartPrompt.REQUEST_RESTART, this, (key, result) -> restartSystemUi());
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
    updates = new ViewModelProvider(this).get(UpdateCheckDialog.Check.class);
    updates.result.observe(this, ignored -> handler.post(this::checkForStartupUpdate));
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
    if (receivedSystemUiStatus) UpdateRestartPrompt.showIfNeeded(this, connected);
    handler.post(this::checkForStartupUpdate);
  }

  @Override public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus) handler.post(this::checkForStartupUpdate);
  }

  private void checkForStartupUpdate() {
    if (updates == null || !hasWindowFocus() || isFinishing() || isDestroyed()
        || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)
        || getSupportFragmentManager().isStateSaved()) return;
    GitHubUpdates.Result result = updates.result.getValue();
    if (result == null) {
      updates.start();
    } else if (result.status() == GitHubUpdates.Status.AVAILABLE && !updates.promptHandled
        && getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG) == null) {
      new UpdateCheckDialog().showNow(getSupportFragmentManager(), UpdateCheckDialog.TAG);
    }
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
    scroll.setBackgroundColor(color(com.google.android.material.R.attr.colorSurface));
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
    switches.clear();
    cancelGroupMotion();
    oosGroup = null;
    LinearLayout page = page();
    LinearLayout top = row();
    MaterialTextView title = new MaterialTextView(this) {
      private final TextPaint probe = new TextPaint();

      @Override protected void onMeasure(int widthSpec, int heightSpec) {
        // Account for the diagnostics button and insets. Allow wrapping at large font scales.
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
    title.setText(getTitle());
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    title.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
    title.setIncludeFontPadding(false);
    title.setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED);
    title.setGravity(Gravity.CENTER_VERTICAL);
    title.setMinHeight(dp(64));
    top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    MaterialButton log = iconButton(R.drawable.ic_diagnostics, getString(R.string.diagnostics));
    log.setOnClickListener(v -> showDiagnostics());
    top.addView(log, new LinearLayout.LayoutParams(dp(48), dp(48)));
    page.addView(top);
    restartButton =
        new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle);
    restartButton.setText(restarting ? getString(R.string.root_pending) : getString(R.string.restart_ui));
    restartButton.setEnabled(!restarting);
    restartButton.setIconResource(R.drawable.ic_refresh);
    restartButton.setOnClickListener(
        v ->
            new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.restart_title))
                .setMessage(getString(R.string.restart_explain))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.restart), (dialog, which) -> restartSystemUi())
                .show());
    margin(restartButton, 4, 10);
    page.addView(restartButton);
    MaterialCardView state =
        card(color(com.google.android.material.R.attr.colorSecondaryContainer), 28);
    LinearLayout stateRow = row();
    stateRow.setPadding(dp(18), dp(16), dp(18), dp(16));
    int stateColor = color(com.google.android.material.R.attr.colorOnSecondaryContainer);
    stateRow.addView(
        icon(R.drawable.ic_link, stateColor), new LinearLayout.LayoutParams(dp(24), dp(24)));
    LinearLayout texts = column();
    texts.setPadding(dp(14), 0, dp(8), 0);
    stateTitle = label(getString(R.string.connect), 15, true);
    stateDetail = label(getString(R.string.loading), 12, false);
    stateDetail.setPadding(0, dp(4), 0, 0);
    stateTitle.setTextColor(stateColor);
    stateDetail.setTextColor(stateColor);
    texts.addView(stateTitle);
    texts.addView(stateDetail);
    stateRow.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
    stateRow.addView(
        icon(R.drawable.ic_arrow, stateColor), new LinearLayout.LayoutParams(dp(20), dp(20)));
    state.addView(stateRow);
    state.setClickable(true);
    state.setOnClickListener(
        v -> {
          if (connected) showDiagnostics();
          else showSetup();
        });
    margin(state, 0, 20);
    page.addView(state);
    feature(page, "combined_qs", getString(R.string.combined_qs), getString(R.string.combined_desc),
        R.drawable.ic_combined_qs, com.google.android.material.R.attr.colorPrimaryContainer,
        com.google.android.material.R.attr.colorOnPrimaryContainer);
    feature(page, "notification_cards", getString(R.string.notification_cards), getString(R.string.notification_cards_desc),
        R.drawable.ic_channels, com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    feature(page, Protocol.LOCK_OVERFLOW, getString(R.string.lock_overflow), getString(R.string.lock_overflow_desc),
        R.drawable.ic_notification_pill, com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    feature(page, Protocol.CLIPBOARD, getString(R.string.clipboard_overlay), getString(R.string.clipboard_overlay_desc),
        R.drawable.ic_copy, com.google.android.material.R.attr.colorTertiaryContainer,
        com.google.android.material.R.attr.colorOnTertiaryContainer);
    feature(page, CombinedQsSettings.SCREENSHOT, getString(R.string.screenshot_preview), getString(R.string.screenshot_desc),
        R.drawable.ic_screenshot, com.google.android.material.R.attr.colorTertiaryContainer,
        com.google.android.material.R.attr.colorOnTertiaryContainer);
    feature(page, CombinedQsSettings.HOME_BATTERY, getString(R.string.home_battery), getString(R.string.home_battery_desc),
        R.drawable.ic_battery, com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    feature(page, CombinedQsSettings.PERMISSION_DIALOG, getString(R.string.permission_dialogs), getString(R.string.permission_dialogs_desc),
        R.drawable.ic_privacy, com.google.android.material.R.attr.colorTertiaryContainer,
        com.google.android.material.R.attr.colorOnTertiaryContainer);
    feature(page, CombinedQsSettings.BLUETOOTH_DETAILS, getString(R.string.bluetooth_details), getString(R.string.bluetooth_details_desc),
        R.drawable.ic_bluetooth, com.google.android.material.R.attr.colorTertiaryContainer,
        com.google.android.material.R.attr.colorOnTertiaryContainer);
    feature(page, CombinedQsSettings.LAUNCHER_ICONS, getString(R.string.launcher_icons), getString(R.string.launcher_icons_desc),
        R.drawable.ic_refresh, com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    updateHostScope(launcherScope.state(), false);
    updateHostScope(screenshotScope.state(), true);
    oosGroup = column();
    page.addView(oosGroup, new LinearLayout.LayoutParams(-1,-2));
    groupHidden = CombinedQsSettings.enabled(this);
    oosGroup.setVisibility(groupHidden ? View.GONE : View.VISIBLE);
    feature(
        oosGroup,
        "internet",
        getString(R.string.internet),
        getString(R.string.internet_desc),
        R.drawable.ic_wifi,
        com.google.android.material.R.attr.colorPrimaryContainer,
        com.google.android.material.R.attr.colorOnPrimaryContainer);
    feature(
        oosGroup,
        "modes",
        getString(R.string.modes),
        getString(R.string.modes_desc),
        R.drawable.ic_dnd,
        com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    feature(
        oosGroup,
        "bluetooth",
        getString(R.string.bluetooth),
        getString(R.string.bluetooth_desc),
        R.drawable.ic_bluetooth,
        com.google.android.material.R.attr.colorTertiaryContainer,
        com.google.android.material.R.attr.colorOnTertiaryContainer);
    feature(
        oosGroup,
        "media",
        getString(R.string.media),
        getString(R.string.media_desc),
        R.drawable.ic_audio,
        com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    feature(oosGroup, "users", getString(R.string.users), getString(R.string.users_desc),
        R.drawable.ic_users, com.google.android.material.R.attr.colorPrimaryContainer,
        com.google.android.material.R.attr.colorOnPrimaryContainer);
    feature(oosGroup, "privacy", getString(R.string.privacy), getString(R.string.privacy_desc),
        R.drawable.ic_privacy, com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    feature(oosGroup, "flashlight", getString(R.string.flashlight), getString(R.string.flashlight_desc),
        R.drawable.ic_flashlight, com.google.android.material.R.attr.colorTertiaryContainer,
        com.google.android.material.R.attr.colorOnTertiaryContainer);
    feature(page, "channels", getString(R.string.channels), getString(R.string.channels_desc),
        R.drawable.ic_channels, com.google.android.material.R.attr.colorPrimaryContainer,
        com.google.android.material.R.attr.colorOnPrimaryContainer);
    feature(page, "ime", getString(R.string.ime), getString(R.string.ime_desc),
        R.drawable.ic_keyboard, com.google.android.material.R.attr.colorSecondaryContainer,
        com.google.android.material.R.attr.colorOnSecondaryContainer);
    addOptionRow(page, Protocol.CLIPBOARD_TOAST, R.string.clipboard_sync_toast, R.drawable.ic_dnd);
    MaterialTextView hint = label(getString(R.string.try_hint), 13, false);
    hint.setGravity(Gravity.CENTER);
    hint.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
    margin(hint, 8, 8);
    page.addView(hint);
    MaterialTextView version = label(getString(R.string.installed_version, BuildConfig.VERSION_NAME), 12, false);
    version.setGravity(Gravity.CENTER);
    version.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
    page.addView(version);
    MaterialButton check = new MaterialButton(this, null,
        com.google.android.material.R.attr.materialButtonTonalStyle);
    check.setText(R.string.check_updates);
    check.setOnClickListener(v -> {
      updates.promptHandled = true;
      updates.start();
      new UpdateCheckDialog().showNow(getSupportFragmentManager(), UpdateCheckDialog.TAG);
    });
    margin(check, 12, 0);
    page.addView(check);
    MaterialButton license = new MaterialButton(this, null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle);
    license.setText(R.string.license_title);
    license.setOnClickListener(v -> new LicenseDialog().showNow(getSupportFragmentManager(), "license"));
    page.addView(license);
    updateState();
  }

  private void feature(
      LinearLayout page,
      String key,
      String title,
      String description,
      int iconRes,
      int iconBg,
      int iconFg) {
    MaterialCardView card =
        card(color(com.google.android.material.R.attr.colorSurfaceContainer), 28);
    LinearLayout body = column();
    body.setPadding(dp(18), dp(18), dp(18), dp(16));
    LinearLayout heading = row();
    FrameLayout iconBox = new FrameLayout(this);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(color(iconBg));
    bg.setCornerRadius(dp(18));
    iconBox.setBackground(bg);
    iconBox.addView(
        icon(iconRes, color(iconFg)), new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER));
    heading.addView(iconBox, new LinearLayout.LayoutParams(dp(50), dp(50)));
    LinearLayout titles = column();
    titles.setPadding(dp(14), 0, 0, 0);
    titles.addView(label(title, 22, true));
    MaterialTextView desc = label(description, 14, false);
    desc.setPadding(0, dp(4), 0, 0);
    desc.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
    titles.addView(desc);
    heading.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
    body.addView(heading);
    LinearLayout actions = row();
    margin(actions, 16, 0);
    boolean combined = "combined_qs".equals(key);
    boolean permissionDialog = CombinedQsSettings.PERMISSION_DIALOG.equals(key);
    boolean bluetoothDetails = CombinedQsSettings.BLUETOOTH_DETAILS.equals(key);
    boolean screenshot = CombinedQsSettings.SCREENSHOT.equals(key);
    boolean launcherIcons = CombinedQsSettings.LAUNCHER_ICONS.equals(key);
    boolean persistent = combined || CombinedQsSettings.standalone(key);
    if (permissionDialog) {
      permissionScopeStatus = label("", 14, false);
      permissionScopeStatus.setTag("permission_scope_status");
      permissionScopeStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      permissionScopeStatus.setPadding(0, dp(12), 0, 0);
      body.addView(permissionScopeStatus);
      permissionScopeRetry = new MaterialButton(this, null,
          com.google.android.material.R.attr.materialButtonTonalStyle);
      permissionScopeRetry.setText(R.string.permission_scope_retry);
      permissionScopeRetry.setTag("permission_scope_retry");
      permissionScopeRetry.setAllCaps(false);
      actions.addView(permissionScopeRetry, new LinearLayout.LayoutParams(0, -2, 1));
      updatePermissionScope(permissionScope.state());
    }
    if (bluetoothDetails) {
      bluetoothScopeStatus = label("", 14, false);
      bluetoothScopeStatus.setTag("bluetooth_scope_status");
      bluetoothScopeStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      bluetoothScopeStatus.setPadding(0, dp(12), 0, 0);
      body.addView(bluetoothScopeStatus);
      bluetoothScopeRetry = new MaterialButton(this, null,
          com.google.android.material.R.attr.materialButtonTonalStyle);
      bluetoothScopeRetry.setText(R.string.bluetooth_scope_retry);
      bluetoothScopeRetry.setTag("bluetooth_scope_retry");
      bluetoothScopeRetry.setAllCaps(false);
      actions.addView(bluetoothScopeRetry, new LinearLayout.LayoutParams(0, -2, 1));
      updateBluetoothScope(bluetoothDetailsScope.state());
    }
    if (launcherIcons || screenshot) {
      String tag = screenshot ? "screenshot" : "launcher";
      MaterialTextView status = label("", 14, false);
      status.setTag(tag + "_scope_status");
      status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      status.setPadding(0, dp(12), 0, 0);
      body.addView(status);
      MaterialButton retry = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle);
      retry.setText(R.string.permission_scope_retry);
      retry.setAllCaps(false);
      retry.setTag(tag + "_scope_retry");
      actions.addView(retry, new LinearLayout.LayoutParams(0, -2, 1));
    }
    if (Protocol.LOCK_OVERFLOW.equals(key)) {
      MaterialButton test = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle);
      test.setTag("send_test_notification");
      test.setText(R.string.send_test_notification);
      test.setAllCaps(false);
      test.setOnClickListener(v -> {
        String permission = android.Manifest.permission.POST_NOTIFICATIONS;
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED)
          testNotificationPermission.launch(permission);
        else PillTestNotification.send(this, scroll);
      });
      actions.addView(test, new LinearLayout.LayoutParams(0, -2, 1));
    } else if (persistent || "notification_cards".equals(key) || Protocol.CLIPBOARD.equals(key)) {
      actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    } else if ("channels".equals(key)) {
      MaterialTextView hint = label(getString(R.string.channels_hint), 13, false);
      hint.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
      actions.addView(hint, new LinearLayout.LayoutParams(0, -2, 1));
    } else {
      MaterialButton test =
          new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle);
      test.setText("ime".equals(key) ? getString(R.string.open_picker) : getString(R.string.open_panel));
      test.setTextSize(14);
      test.setAllCaps(false);
      test.setIconResource(R.drawable.ic_open);
      test.setIconSize(dp(18));
      test.setIconPadding(dp(8));
      test.setInsetTop(0);
      test.setInsetBottom(0);
      test.setOnClickListener(
          v -> {
            if ("ime".equals(key)) {
              // The picker service checks the calling client. Use the foreground Activity/display.
              getSystemService(android.view.inputmethod.InputMethodManager.class).showInputMethodPicker();
              return;
            }
            request("test", key, false);
            handler.postDelayed(() -> request("status", null, false), 1800);
          });
      actions.addView(test, new LinearLayout.LayoutParams(0, dp(48), 1));
    }
    MaterialSwitch sw = new MaterialSwitch(this);
    sw.setText(launcherIcons ? R.string.launcher_icons_enable : R.string.replace);
    sw.setTextSize(13);
    sw.setContentDescription(persistent ? title : getString(R.string.replace_accessible, title));
    sw.setPadding(dp(16), 0, 0, 0);
    sw.setSwitchPadding(dp(8));
    sw.setChecked(persistent ? CombinedQsSettings.enabled(this, combined ? CombinedQsSettings.QUERY : key) : Boolean.TRUE.equals(values.get(key)));
    sw.setTag(key);
    switches.put(key, sw);
    actions.addView(sw, new LinearLayout.LayoutParams(-2, dp(48)));
    sw.setOnCheckedChangeListener(
        (button, checked) -> {
          if (updating) return;
          if (persistent) {
            if (!CombinedQsSettings.setEnabled(this, combined ? CombinedQsSettings.QUERY : key, checked)) {
              updateState();
              Snackbar.make(scroll, R.string.combined_save_failed, Snackbar.LENGTH_LONG).show();
            } else if (combined || CombinedQsSettings.HOME_BATTERY.equals(key)) {
              if (combined) {
                updateOosCards(checked, true);
                updateState();
              }
              request("status", null, false);
            } else if (permissionDialog) permissionScope.request();
            else if (bluetoothDetails) bluetoothDetailsScope.request();
            else if (launcherIcons) launcherScope.request();
            else if (screenshot) {
              updateState();
              screenshotScope.request();
            }
          } else {
            request("set", key, checked);
          }
        });
    body.addView(actions);
    card.addView(body);
    boolean withOptions = combined || screenshot || Protocol.LOCK_OVERFLOW.equals(key);
    if (withOptions) card.setShapeAppearanceModel(card.getShapeAppearanceModel().toBuilder()
        .setBottomLeftCornerSize(dp(4)).setBottomRightCornerSize(dp(4)).build());
    margin(card, 0, withOptions ? 2 : 12);
    page.addView(card);
    if (combined) addOptionRow(page, Protocol.QS_CLOCK_SECONDS, R.string.qs_clock_seconds, R.drawable.ic_clock);
    if (Protocol.LOCK_OVERFLOW.equals(key))
      addOptionRow(page, Protocol.LOCK_CAPSULE_COLORS, R.string.lock_capsule_colors, R.drawable.ic_notification_pill);
    if (screenshot) {
      addOptionRow(page, CombinedQsSettings.HIDE_MIND_SPACE, R.string.screenshot_hide_mind_space, R.drawable.ic_bookmark_add);
      addOptionRow(page, CombinedQsSettings.SHOW_DELETE, R.string.screenshot_show_delete, R.drawable.ic_screenshot_delete);
    }
  }

  private void addOptionRow(LinearLayout page, String key, int label, int icon) {
    MaterialCardView item = card(color(com.google.android.material.R.attr.colorSurfaceContainer), 28);
    boolean middle = CombinedQsSettings.HIDE_MIND_SPACE.equals(key);
    boolean screenshot = CombinedQsSettings.screenshotOption(key);
    if (screenshot || Protocol.QS_CLOCK_SECONDS.equals(key) || Protocol.LOCK_CAPSULE_COLORS.equals(key)) {
      var shape = item.getShapeAppearanceModel().toBuilder().setTopLeftCornerSize(dp(4)).setTopRightCornerSize(dp(4));
      if (middle) shape.setBottomLeftCornerSize(dp(4)).setBottomRightCornerSize(dp(4));
      item.setShapeAppearanceModel(shape.build());
    }
    MaterialSwitch toggle = new MaterialSwitch(this);
    toggle.setTag(key);
    toggle.setText(label);
    toggle.setTextSize(16);
    toggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
    toggle.setCompoundDrawableTintList(toggle.getTextColors());
    toggle.setCompoundDrawablePadding(dp(16));
    toggle.setSwitchPadding(dp(12));
    toggle.setMinHeight(dp(64));
    toggle.setPaddingRelative(dp(20), dp(8), dp(18), dp(8));
    TypedValue ripple = new TypedValue();
    if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true))
      toggle.setBackgroundResource(ripple.resourceId);
    toggle.setOnCheckedChangeListener((button, checked) -> {
      if (updating) return;
      if (!screenshot) request("set", key, checked);
      else if (!CombinedQsSettings.setEnabled(this, key, checked)) {
        updateState();
        Snackbar.make(scroll, R.string.combined_save_failed, Snackbar.LENGTH_LONG).show();
      }
    });
    switches.put(key, toggle);
    item.addView(toggle, new FrameLayout.LayoutParams(-1, -2));
    margin(item, 0, middle ? 2 : 12);
    page.addView(item);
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
        card(color(com.google.android.material.R.attr.colorSurfaceContainer), 24);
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

  private void restartSystemUi() {
    if (restarting) return;
    restarting = true;
    restartButton.setEnabled(false);
    restartButton.setText(getString(R.string.root_pending));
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
                    restartButton.setEnabled(true);
                    restartButton.setText(getString(R.string.restart_ui));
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
            if (!connected) {
              ready = false;
              availableFeatures = Bundle.EMPTY;
            }
            if ("status".equals(command)) {
              receivedSystemUiStatus = true;
              if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
                UpdateRestartPrompt.showIfNeeded(MainActivity.this, connected);
              }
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

  private boolean acceptSystemUiState(Bundle state) {
    if (!Protocol.hasLiveState(state)) return false;
    ready = state.getBoolean("ready");
    availableFeatures = state.getBundle(Protocol.AVAILABLE);
    for (String key : Protocol.KEYS) values.put(key, state.getBoolean(key));
    return true;
  }

  private void updateState() {
    if (stateTitle != null) {
      stateTitle.setText(ready ? getString(R.string.connected) : connected ? getString(R.string.preparing) : getString(R.string.offline));
      stateDetail.setText(ready ? getString(R.string.ready) : connected ? getString(R.string.pending) : getString(R.string.setup_hint));
    }
    boolean combined = CombinedQsSettings.enabled(this);
    updateOosCards(combined, false);
    updating = true;
    for (Map.Entry<String, MaterialSwitch> entry : switches.entrySet()) {
      String key = entry.getKey();
      MaterialSwitch toggle = entry.getValue();
      if (CombinedQsSettings.screenshotOption(key)) {
        toggle.setEnabled(CombinedQsSettings.enabled(this, CombinedQsSettings.SCREENSHOT));
        toggle.setChecked(CombinedQsSettings.enabled(this, key));
      } else if ("combined_qs".equals(key) || CombinedQsSettings.standalone(key)) {
        toggle.setChecked(CombinedQsSettings.enabled(this, "combined_qs".equals(key) ? CombinedQsSettings.QUERY : key));
      } else {
        boolean stored = Boolean.TRUE.equals(values.get(key));
        toggle.setChecked(stored);
        // An unavailable hook can still be turned off if the host confirms it was enabled.
        toggle.setEnabled(connected && !pendingSettings.contains(key)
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
