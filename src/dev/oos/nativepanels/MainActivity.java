package dev.oos.nativepanels;

import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.PathShape;
import android.graphics.text.LineBreakConfig;
import android.net.Uri;
import android.os.*;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.transition.TransitionManager;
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
import com.google.android.material.theme.overlay.MaterialThemeOverlay;
import com.google.android.material.transition.platform.MaterialSharedAxis;
import java.io.IOException;
import java.util.*;

public final class MainActivity extends AppCompatActivity {
  private static final int ROW_BUTTON_STYLE = androidx.appcompat.R.attr.borderlessButtonStyle;
  private ColorStateList rowRippleColors;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final List<ExpandableSettings> groups = new ArrayList<>();
  private record SettingRow(String key, MaterialSwitch toggle, View clickableRow, View childLabel) {
    void setEnabled(boolean enabled) {
      toggle.setEnabled(enabled);
      // A preview has its own target that stays active even when replacement is unavailable.
      if (clickableRow != null) clickableRow.setEnabled(enabled);
      if (childLabel != null) childLabel.setAlpha(enabled ? 1f : .38f);
    }
  }
  private final List<SettingRow> settings = new ArrayList<>();
  private final Map<String, Integer> featureNames = new LinkedHashMap<>();
  private Bundle liveState = Bundle.EMPTY;
  private Bundle pendingExport;
  private boolean restoring;
  private final ActivityResultLauncher<String> createBackup = registerForActivityResult(
      new ActivityResultContracts.CreateDocument("application/json"), this::exportSettings);
  private final ActivityResultLauncher<String[]> openBackup = registerForActivityResult(
      new ActivityResultContracts.OpenDocument(), this::importSettings);
  private MaterialTextView stateTitle, stateDetail, reportView;
  private record PageViews(View root, ScrollView scroll) {}
  private final Map<SettingsPage, PageViews> pages = new EnumMap<>(SettingsPage.class);
  private FrameLayout pageHost;
  private SettingsPage currentPage, diagnosticsParent = SettingsPage.HOME;
  private ScrollView scroll;
  private MaterialButton quickRestart, widgetRestart;
  private final ActivityResultLauncher<String> testNotificationPermission = registerForActivityResult(
      new ActivityResultContracts.RequestPermission(), granted -> {
        if (granted) PillTestNotification.send(this, scroll);
        else PillTestNotification.blocked(this, scroll, false);
      });
  private boolean updating, connected, ready;
  private String report;
  private OnBackPressedCallback back;
  private MaterialButton restartButton;
  private MaterialCardView stateCard;
  private ImageView stateIcon, stateArrow, homeLogo;
  private HomeTitle homeTitle;
  private final Runnable greet = () -> showStartupDialog(true);
  private boolean appliedQs, appliedBattery, appliedWidgets, revisionChanged, restartRequired;
  private UpdateCheckDialog.Check updates;
  private boolean showIntro;
  private boolean restarting, restartingUi;
  private ScopeUpdates scopeUpdates;
  private final Runnable refreshRestarts = this::updateRestartActions;
  private Set<RootRestart.Host> pendingHosts = Set.of();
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
  private OptionalSettingsScope launcherScope, screenshotScope, frameworkScope, shareScope, appInfoScope, vpnScope;
  private final OptionalSettingsScope.Observer frameworkScopeObserver = this::updateFrameworkScope;
  private final Runnable recheckMask = () -> updateFrameworkScope(frameworkScope.state());
  private final OptionalSettingsScope.Observer screenshotScopeObserver = state -> updateHostScope(state, screenshotScope);
  private final OptionalSettingsScope.Observer shareScopeObserver = state -> updateHostScope(state, shareScope);
  private final OptionalSettingsScope.Observer appInfoScopeObserver = state -> updateHostScope(state, appInfoScope);
  private final OptionalSettingsScope.Observer vpnScopeObserver = state -> updateHostScope(state, vpnScope);
  private final OptionalSettingsScope.Observer launcherScopeObserver = state -> updateHostScope(state, launcherScope);

  @Override
  protected void attachBaseContext(Context base) {
    super.attachBaseContext(PanelLanguages.withLocales(base, PanelLanguages.forApp(base)));
  }

  @Override
  public void onCreate(Bundle state) {
    DynamicColors.applyToActivityIfAvailable(this);
    super.onCreate(state);
    if (state != null) pendingExport = state.getBundle("pendingExport");
    setTitle(R.string.launcher_name);
    scopeUpdates = new ScopeUpdates(this);
    // Until the host reports its startup values, track changes made here even while offline.
    appliedQs = state == null ? CombinedQsSettings.enabled(this) : state.getBoolean(CombinedQsSettings.QUERY);
    appliedWidgets = state == null ? CombinedQsSettings.enabled(this, CombinedQsSettings.LOCK_WIDGETS)
        : state.getBoolean(CombinedQsSettings.LOCK_WIDGETS);
    appliedBattery = state == null ? CombinedQsSettings.enabled(this, CombinedQsSettings.HOME_BATTERY)
        : state.getBoolean(CombinedQsSettings.HOME_BATTERY);
    permissionScope = ((PanelApplication)getApplication()).permissionScope();
    bluetoothDetailsScope = ((PanelApplication)getApplication()).bluetoothDetailsScope();
    launcherScope = ((PanelApplication)getApplication()).launcherScope();
    frameworkScope = ((PanelApplication)getApplication()).frameworkScope();
    screenshotScope = ((PanelApplication)getApplication()).screenshotScope();
    shareScope = ((PanelApplication)getApplication()).shareScope();
    appInfoScope = ((PanelApplication)getApplication()).appInfoScope();
    vpnScope = ((PanelApplication)getApplication()).vpnScope();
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
            navigateBack();
          }
        };
    getOnBackPressedDispatcher().addCallback(this, back);
    report = offlineReport();
    buildPages(state);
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
    out.putBoolean(CombinedQsSettings.LOCK_WIDGETS, appliedWidgets);
    out.putString("settingsPage", currentPage.name());
    out.putString("diagnosticsParent", diagnosticsParent.name());
    pages.forEach((key, page) -> out.putInt("scroll." + key.name(), page.scroll.getScrollY()));
    if (pendingExport != null) out.putBundle("pendingExport", pendingExport);
  }

  @Override
  protected void onDestroy() {
    handler.removeCallbacks(refreshRestarts);
    permissionScope.removeObserver(permissionScopeObserver);
    bluetoothDetailsScope.removeObserver(bluetoothScopeObserver);
    clearGroups();
    super.onDestroy();
  }

  @Override
  public void onResume() {
    super.onResume();
    permissionScope.refresh();
    bluetoothDetailsScope.refresh();
    launcherScope.refresh();
    frameworkScope.refresh();
    screenshotScope.refresh();
    shareScope.refresh();
    appInfoScope.refresh();
    vpnScope.refresh();
    request("status", null, false);
  }

  @Override protected void onPostResume() {
    super.onPostResume();
    handler.post(this::showStartupDialog);
  }

  @Override public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    if (hasFocus) handler.post(this::showStartupDialog);
    else handler.removeCallbacks(greet);
  }

  private void showStartupDialog() {
    showStartupDialog(false);
  }

  private void showStartupDialog(boolean readyToGreet) {
    if (updates == null || !hasWindowFocus() || isFinishing() || isDestroyed()
        || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)
        || getSupportFragmentManager().isStateSaved()) return;
    var fragments = getSupportFragmentManager();
    if (fragments.findFragmentByTag(IntroWarning.TAG) != null
        || fragments.findFragmentByTag(HelpDialog.TAG) != null
        || fragments.findFragmentByTag(LauncherShapeDialog.TAG) != null
        || fragments.findFragmentByTag(SupportDialog.TAG) != null
        || fragments.findFragmentByTag(SupportDialog.IMAGE_TAG) != null
        || fragments.findFragmentByTag(UpdateCheckDialog.TAG) != null) return;
    if (showIntro) {
      if (IntroWarning.showIfNeeded(this)) return;
      showHelp();
      return;
    }
    GitHubUpdates.Result result = updates.result.getValue();
    if (result != null && result.status() == GitHubUpdates.Status.AVAILABLE && !updates.promptHandled) {
      new UpdateCheckDialog().showNow(fragments, UpdateCheckDialog.TAG);
      return;
    }
    // Recheck the whole queue after the window settles. A dialog may have opened meanwhile.
    if (currentPage == SettingsPage.HOME && homeTitle.greetingPending()) {
      if (readyToGreet) homeTitle.playGreeting();
      else if (!handler.hasCallbacks(greet)) handler.postDelayed(greet, 350);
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
    ((PanelApplication)getApplication()).publisher().retryIfNeeded();
    permissionScope.observe(permissionScopeObserver);
    bluetoothDetailsScope.observe(bluetoothScopeObserver);
    launcherScope.observe(launcherScopeObserver);
    frameworkScope.observe(frameworkScopeObserver);
    screenshotScope.observe(screenshotScopeObserver);
    shareScope.observe(shareScopeObserver);
    appInfoScope.observe(appInfoScopeObserver);
    vpnScope.observe(vpnScopeObserver);
  }

  @Override protected void onStop() {
    handler.removeCallbacks(greet);
    permissionScope.removeObserver(permissionScopeObserver);
    launcherScope.removeObserver(launcherScopeObserver);
    frameworkScope.removeObserver(frameworkScopeObserver);
    handler.removeCallbacks(recheckMask);
    screenshotScope.removeObserver(screenshotScopeObserver);
    shareScope.removeObserver(shareScopeObserver);
    appInfoScope.removeObserver(appInfoScopeObserver);
    vpnScope.removeObserver(vpnScopeObserver);
    bluetoothDetailsScope.removeObserver(bluetoothScopeObserver);
    super.onStop();
  }

  private LinearLayout createPage(SettingsPage key) {
    LinearLayout content = column();
    content.setPadding(dp(20), dp(12), dp(20), dp(24));
    ScrollView view = new ScrollView(this);
    view.setFillViewport(true);
    view.setVerticalScrollBarEnabled(false);
    view.addView(content);
    View root = view;
    if (key != SettingsPage.HOME) {
      LinearLayout page = column();
      LinearLayout toolbar = row();
      toolbar.setPadding(dp(20), dp(12), dp(20), dp(8));
      MaterialButton up = iconButton(R.drawable.ic_back, getString(R.string.back));
      up.setTag("back_" + key.name());
      up.setOnClickListener(v -> navigateBack());
      toolbar.addView(up, new LinearLayout.LayoutParams(dp(48), dp(48)));
      MaterialTextView title = label(getString(key.title), 24, true);
      title.setPaddingRelative(dp(12), 0, 0, 0);
      wrapText(title);
      ViewCompat.setAccessibilityHeading(title, true);
      toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
      page.addView(toolbar);
      page.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
      root = page;
    }
    root.setVisibility(View.GONE);
    pages.put(key, new PageViews(root, view));
    pageHost.addView(root);
    return content;
  }

  private void navigateBack() {
    navigate(currentPage == SettingsPage.DIAGNOSTICS ? diagnosticsParent : SettingsPage.HOME, false);
  }

  private void navigate(SettingsPage target, boolean forward) {
    if (currentPage == target) return;
    PageViews next = pages.get(target);
    if (currentPage != null) {
      View previous = pages.get(currentPage).root;
      TransitionManager.endTransitions(pageHost);
      if (pageHost.isLaidOut() && android.animation.ValueAnimator.areAnimatorsEnabled()) {
        var motion = new MaterialSharedAxis(MaterialSharedAxis.X, forward);
        motion.addTarget(previous);
        motion.addTarget(next.root);
        TransitionManager.beginDelayedTransition(pageHost, motion);
      }
      previous.setVisibility(View.GONE);
    }
    currentPage = target;
    scroll = next.scroll;
    next.root.setVisibility(View.VISIBLE);
    if (target == SettingsPage.HOME && pageHost.isAttachedToWindow()) handler.post(this::showStartupDialog);
    ViewCompat.setAccessibilityPaneTitle(next.root, getString(target.title));
    back.setEnabled(target != SettingsPage.HOME);
  }

  private void buildPages(Bundle state) {
    // Keep the existing controls and observers alive across navigation. Only the active
    // page participates in layout, and each list retains its own scroll position.
    settings.clear();
    featureNames.clear();
    clearGroups();
    pages.clear();
    reportView = null;
    currentPage = null;
    rowRippleColors = resolveRowRippleColors();
    pageHost = new FrameLayout(this);
    pageHost.setBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainer));
    ViewCompat.setOnApplyWindowInsetsListener(pageHost, (view, insets) -> {
      var edge = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
      view.setPadding(edge.left, edge.top, edge.right, edge.bottom);
      return insets;
    });
    buildIndex(createPage(SettingsPage.HOME));
    buildQuick(createPage(SettingsPage.QUICK));
    buildLock(createPage(SettingsPage.LOCK));
    buildPreviews(createPage(SettingsPage.PREVIEWS));
    buildSystem(createPage(SettingsPage.SYSTEM));
    buildLauncher(createPage(SettingsPage.LAUNCHER));
    buildAbout(createPage(SettingsPage.ABOUT));
    SettingsPage initial = SettingsPage.HOME;
    if (state != null) {
      initial = SettingsPage.restore(state.getString("settingsPage"));
      diagnosticsParent = SettingsPage.restore(state.getString("diagnosticsParent"));
      if (initial == SettingsPage.DIAGNOSTICS) buildDiagnostics(createPage(initial));
      pages.forEach((key, page) -> {
        int offset = state.getInt("scroll." + key.name());
        if (offset > 0) page.scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
          @Override public void onLayoutChange(View v, int l, int t, int r, int b,
              int oldL, int oldT, int oldR, int oldB) {
            v.removeOnLayoutChangeListener(this);
            v.scrollTo(0, offset);
          }
        });
      });
    }
    navigate(initial, false);
    setContentView(pageHost);
    ViewCompat.requestApplyInsets(pageHost);
    updatePermissionScope(permissionScope.state());
    updateBluetoothScope(bluetoothDetailsScope.state());
    updateHostScope(launcherScope.state(), launcherScope);
    updateFrameworkScope(frameworkScope.state());
    updateHostScope(screenshotScope.state(), screenshotScope);
    updateHostScope(shareScope.state(), shareScope);
    updateHostScope(appInfoScope.state(), appInfoScope);
    updateHostScope(vpnScope.state(), vpnScope);
    updateState();
  }

  private void buildIndex(LinearLayout page) {
    LinearLayout top = row();
    top.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    restartButton = iconButton(R.drawable.ic_refresh, getString(R.string.restart_scopes));
    restartButton.setTag("restart_ui");
    restartButton.setOnClickListener(v -> RestartDialog.show(this,
        ((PanelApplication)getApplication()).scopeService().grantedPackages(), permissionScope.host,
        this::restartHosts));
    MaterialButton log = iconButton(R.drawable.ic_diagnostics, getString(R.string.diagnostics));
    log.setTag("diagnostics");
    log.setOnClickListener(v -> showDiagnostics());
    MaterialButton help = iconButton(R.drawable.ic_help, getString(R.string.help_title));
    help.setTag("help");
    help.setOnClickListener(v -> showHelp());
    for (MaterialButton action : new MaterialButton[] {restartButton, log, help}) {
      action.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
      action.setIconTint(ColorStateList.valueOf(color(com.google.android.material.R.attr.colorOnSurfaceVariant)));
      LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(48), dp(48));
      params.setMarginStart(dp(4));
      top.addView(action, params);
    }
    page.addView(top);
    // Render the launcher vector directly, without the adaptive icon's overscan.
    homeLogo = icon(0, color(com.google.android.material.R.attr.colorOnPrimary));
    homeLogo.setImageDrawable(new InsetDrawable(getDrawable(R.drawable.ic_panels), -dp(22)));
    homeLogo.setScaleType(ImageView.ScaleType.FIT_XY);
    homeLogo.setTag("home_logo");
    var logoParams = new LinearLayout.LayoutParams(dp(100), dp(100));
    logoParams.gravity = Gravity.CENTER_HORIZONTAL;
    logoParams.setMargins(0, dp(4), 0, dp(10));
    page.addView(homeLogo, logoParams);

    homeTitle = new HomeTitle(this);
    homeTitle.setText(R.string.launcher_name);
    homeTitle.setTag("home_title");
    homeTitle.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
    homeTitle.setIncludeFontPadding(false);
    homeTitle.setGravity(Gravity.CENTER);
    ViewCompat.setAccessibilityHeading(homeTitle, true);
    page.addView(homeTitle, new LinearLayout.LayoutParams(-1, -2));

    boolean ci = "ci".equals(BuildConfig.BUILD_TYPE);
    String version = GitHubUpdates.INSTALLED_LABEL;
    MaterialTextView number = supportingText("");
    number.setTag("home_version");
    number.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    number.setPadding(0, dp(7), 0, 0);
    number.setMinWidth(dp(80));
    number.setMinHeight(dp(48));
    SpannableString badge = new SpannableString(version + (ci ? "\u00a0CI" : ""));
    if (ci) badge.setSpan(new CiBadge(number), version.length() + 1, badge.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    number.setText(badge);
    number.setContentDescription(getString(R.string.installed_version, version) + (ci ? " CI" : ""));
    homeTitle.bindVersion(number);
    var numberParams = new LinearLayout.LayoutParams(-2, -2);
    numberParams.gravity = Gravity.CENTER_HORIZONTAL;
    page.addView(number, numberParams);


    stateCard = card(color(com.google.android.material.R.attr.colorSecondaryContainer), 28);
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
    texts.addView(stateTitle);
    texts.addView(stateDetail);
    stateRow.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
    stateArrow = icon(R.drawable.ic_arrow, stateColor);
    stateRow.addView(stateArrow, new LinearLayout.LayoutParams(dp(20), dp(20)));
    stateCard.addView(stateRow);
    stateCard.setTag("system_ui_status_card");
    stateCard.setClickable(true);
    stateCard.setOnClickListener(
        v -> {
          if (restartRequired) confirmPendingRestarts();
          else if (connected) showDiagnostics();
          else showSetup();
        });
    margin(stateCard, 4, 16);
    page.addView(stateCard);
    LinearLayout categories = column();
    page.addView(categories);
    for (SettingsPage entry : SettingsPage.values()) {
      if (entry.summary == 0) continue;
      LinearLayout line = row();
      line.setMinimumHeight(dp(72));
      line.setPaddingRelative(dp(16), dp(12), dp(16), dp(12));
      ImageView symbol = icon(entry.icon, getColor(entry.iconColor));
      symbol.setBackground(iconCircle(getColor(entry.iconBackground)));
      symbol.setPadding(dp(8), dp(8), dp(8), dp(8));
      line.addView(symbol, new LinearLayout.LayoutParams(dp(40), dp(40)));
      LinearLayout labels = column();
      labels.setPaddingRelative(dp(12), 0, dp(8), 0);
      MaterialTextView name = label(getString(entry.title), 17, true);
      wrapText(name);
      labels.addView(name);
      MaterialTextView summary = supportingText(getString(entry.summary));
      summary.setPadding(0, dp(3), 0, 0);
      labels.addView(summary);
      line.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
      line.addView(icon(R.drawable.ic_chevron_end, color(com.google.android.material.R.attr.colorOnSurfaceVariant)),
          new LinearLayout.LayoutParams(dp(22), dp(22)));
      MaterialCardView item = addItem(categories, line);
      item.setTag(entry);
      item.setOnClickListener(v -> navigate(entry, true));
    }
  }

  private LinearLayout list(LinearLayout page) {
    LinearLayout items = column();
    page.addView(items, new LinearLayout.LayoutParams(-1, -2));
    return items;
  }

  private void buildQuick(LinearLayout page) {
    LinearLayout quick = list(page);
    feature(quick, "combined_qs", R.string.combined_qs, R.string.combined_desc, R.drawable.ic_combined_qs,
        new Option(Protocol.QS_CLOCK_SECONDS, R.string.qs_clock_seconds, R.drawable.ic_clock),
        new Option(Protocol.QS_HIDE_ESTIMATE, R.string.qs_hide_estimate, R.drawable.ic_battery));
    featureNames.put(Protocol.FOOTER, R.string.notification_footer);
    feature(quick, CombinedQsSettings.HOME_BATTERY, R.string.home_battery, 0, R.drawable.ic_battery);
    MaterialCardView channels = feature(quick, "channels", R.string.channels_long_press, 0, R.drawable.ic_channels);
    var lastShape = channels.getShapeAppearanceModel();
    MaterialCardView haptics = feature(quick, Protocol.OPLUS_HAPTICS, R.string.oplus_haptics,
        R.string.oplus_haptics_desc, R.drawable.ic_vibration);
    var innerShape = channels.getShapeAppearanceModel();
    groups.add(new ExpandableSettings(haptics, this::hasHapticsTarget,
        shown -> channels.setShapeAppearanceModel(shown ? innerShape : lastShape)));

    quickRestart = restartAction(page, "quick", R.string.restart_ui, this::confirmRestart);

    // Keep the heading and the preview hint inside the animated container.
    LinearLayout oosGroup = column();
    page.addView(oosGroup, new LinearLayout.LayoutParams(-1, -2));
    groups.add(new ExpandableSettings(oosGroup, () -> !CombinedQsSettings.enabled(this)
        || (connected && liveState.getBoolean(Protocol.SEPARATE_QS))));
    MaterialTextView heading = label(getString(R.string.section_oos), 14, true);
    ViewCompat.setAccessibilityHeading(heading, true);
    heading.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
    heading.setPadding(dp(16), dp(20), dp(16), dp(8));
    oosGroup.addView(heading);
    MaterialTextView hint = supportingText(getString(R.string.try_hint));
    hint.setPadding(dp(16), 0, dp(16), dp(10));
    oosGroup.addView(hint);
    LinearLayout panels = list(oosGroup);
    feature(panels, "internet", R.string.internet, 0, R.drawable.ic_wifi);
    feature(panels, "modes", R.string.modes, 0, R.drawable.ic_dnd);
    feature(panels, "bluetooth", R.string.bluetooth, 0, R.drawable.ic_bluetooth);
    feature(panels, "media", R.string.media, 0, R.drawable.ic_audio,
        new Option(Protocol.MEDIA_OUTPUT_MYFC, R.string.media_output_myfc, R.drawable.ic_media_transition));
    feature(panels, "users", R.string.users, 0, R.drawable.ic_users);
    feature(panels, "privacy", R.string.privacy, 0, R.drawable.ic_privacy);
    feature(panels, "flashlight", R.string.flashlight, 0, R.drawable.ic_flashlight);
  }

  private void buildLock(LinearLayout page) {
    LinearLayout notifications = list(page);
    feature(notifications, CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, R.string.aosp_credential_bouncer,
        R.string.aosp_credential_bouncer_desc, R.drawable.ic_privacy);
    MaterialCardView pin = feature(notifications, Protocol.PIN_AUTO_CONFIRM, R.string.pin_auto_confirm,
        R.string.pin_auto_confirm_desc, R.drawable.ic_pin);
    groups.add(new ExpandableSettings(pin,
        () -> CombinedQsSettings.enabled(this, CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER)));
    feature(notifications, CombinedQsSettings.LOCK_WIDGETS, R.string.lock_widgets,
        R.string.lock_widgets_desc, R.drawable.ic_lock_widgets);
    feature(notifications, Protocol.LOCK_OVERFLOW, R.string.lock_overflow,
        R.string.lock_overflow_desc, R.drawable.ic_notification_pill);
    feature(notifications, Protocol.LOCK_CAPSULE_COLORS, R.string.lock_capsule_colors, 0,
        R.drawable.ic_notification_pill);
    feature(notifications, Protocol.LOCK_CAPSULE_TEXT, R.string.lock_capsule_text, 0, R.drawable.ic_text_size);
    widgetRestart = restartAction(page, "widgets", R.string.restart_ui, this::confirmRestart);
  }

  private void buildPreviews(LinearLayout page) {
    LinearLayout previews = list(page);
    feature(previews, Protocol.CLIPBOARD, R.string.clipboard_overlay, 0, R.drawable.ic_copy);
    feature(previews, CombinedQsSettings.SCREENSHOT, R.string.screenshot_preview, 0, R.drawable.ic_screenshot,
        new Option(CombinedQsSettings.HIDE_MIND_SPACE, R.string.screenshot_show_mind_space, R.drawable.ic_bookmark_add),
        new Option(CombinedQsSettings.SHOW_DELETE, R.string.screenshot_show_delete, R.drawable.ic_screenshot_delete));
    feature(previews, Protocol.CLIPBOARD_TOAST, R.string.clipboard_sync_toast, 0, R.drawable.ic_dnd);
    restartAction(page, SCREENSHOT.tag(), SCREENSHOT.restart(), screenshotScope::restart);
  }

  private void buildSystem(LinearLayout page) {
    LinearLayout system = list(page);
    feature(system, CombinedQsSettings.PERMISSION_DIALOG, R.string.permission_dialogs, 0, R.drawable.ic_privacy);
    feature(system, CombinedQsSettings.BLUETOOTH_DETAILS, R.string.bluetooth_details,
        R.string.bluetooth_details_desc, R.drawable.ic_bluetooth);
    feature(system, "ime", R.string.ime, 0, R.drawable.ic_keyboard);
    feature(system, VpnSuggestionHook.KEY, R.string.hide_vpn_suggestion, 0, R.drawable.ic_vpn_key);
    feature(system, AppInfoOpenSettingsProvider.KEY, R.string.app_info_open, 0, R.drawable.ic_app_info);
    feature(system, CombinedQsSettings.SHARE_SHEET, R.string.share_sheet, 0, R.drawable.ic_screenshot_share);
    restartAction(page, "permission", R.string.restart_permission, permissionScope::restart);
    restartAction(page, "bluetooth", R.string.restart_bluetooth, bluetoothDetailsScope::restart);
    restartAction(page, APP_INFO.tag(), APP_INFO.restart(), appInfoScope::restart);
    restartAction(page, SHARE.tag(), SHARE.restart(), shareScope::restart);
  }

  private void buildLauncher(LinearLayout page) {
    LinearLayout launcher = list(page);
    addLauncherShape(launcher);
    feature(launcher, CombinedQsSettings.APP_BUBBLES, R.string.app_bubbles,
        R.string.app_bubbles_desc, R.drawable.ic_app_bubbles);
    feature(launcher, CombinedQsSettings.WIDGET_EDIT, R.string.widget_edit,
        R.string.widget_edit_desc, R.drawable.ic_widget_edit);
    feature(launcher, CombinedQsSettings.LAUNCHER_ICONS, R.string.launcher_icons,
        R.string.launcher_icons_desc, R.drawable.ic_refresh);
    restartAction(page, LAUNCHER.tag(), LAUNCHER.restart(), launcherScope::restart);
  }

  private void buildAbout(LinearLayout page) {
    LinearLayout about = list(page);
    aboutAction(about, R.string.settings_backup, R.drawable.ic_copy, v -> showBackup());
    aboutAction(about, R.string.check_updates, R.drawable.ic_refresh, v -> {
      updates.promptHandled = true;
      updates.start();
      new UpdateCheckDialog().showNow(getSupportFragmentManager(), UpdateCheckDialog.TAG);
    });
    aboutAction(about, R.string.support_title, R.drawable.ic_favorite,
        v -> new SupportDialog().showNow(getSupportFragmentManager(), SupportDialog.TAG));
    aboutAction(about, R.string.license_title, R.drawable.ic_diagnostics,
        v -> new LicenseDialog().showNow(getSupportFragmentManager(), "license"));
    aboutAction(about, R.string.github_project, R.drawable.ic_open, v -> {
      try {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GitHubUpdates.PROJECT_PAGE)));
      } catch (ActivityNotFoundException | SecurityException unavailable) {
        notice(R.string.help_link_failed);
      }
    });
  }

  private MaterialTextView supportingText(String text) {
    MaterialTextView view = label(text, 14, false);
    wrapText(view);
    view.setTextColor(color(com.google.android.material.R.attr.colorOnSurfaceVariant));
    return view;
  }

  static void bindDialogLink(View button, String url) {
    button.setOnClickListener(v -> {
      try {
        v.getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
      } catch (ActivityNotFoundException | SecurityException unavailable) {
        Toast.makeText(v.getContext(), R.string.help_link_failed, Toast.LENGTH_LONG).show();
      }
    });
  }

  static void wrapText(TextView text) {
    text.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
    if (Build.VERSION.SDK_INT >= 33) {
      Locale locale = text.getResources().getConfiguration().getLocales().get(0);
      text.setLineBreakWordStyle("ja".equals(locale.getLanguage())
          ? LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE : LineBreakConfig.LINE_BREAK_WORD_STYLE_NONE);
    }
  }

  private MaterialCardView addItem(LinearLayout list, View content) {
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
    return item;
  }

  private void aboutAction(LinearLayout list, int title, int icon, View.OnClickListener listener) {
    MaterialButton button = new MaterialButton(this, null, ROW_BUTTON_STYLE);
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
    // SettingsCard clips the whole row. A second pill mask leaves gaps at the inner corners.
    button.setCornerRadius(0);
    button.setMinHeight(dp(60));
    button.setPaddingRelative(dp(20), dp(10), dp(16), dp(10));
    button.setOnClickListener(listener);
    addItem(list, button);
  }

  private record Option(String key, int title, int icon) {}

  private static String preferenceKey(String key) {
    return "combined_qs".equals(key) ? CombinedQsSettings.QUERY : key;
  }

  private MaterialCardView feature(LinearLayout list, String key, int titleId, int description, int iconRes,
      Option... options) {
    LinearLayout body = column();
    addFeatureRow(body, key, titleId, description, iconRes, false);
    if (Protocol.LOCK_OVERFLOW.equals(key)) addNotificationTest(body);
    if (options.length > 0) {
      LinearLayout children = column();
      body.addView(children, new LinearLayout.LayoutParams(-1, -2));
      for (Option option : options)
        addFeatureRow(children, option.key(), option.title(), 0, option.icon(), true);
      groups.add(new ExpandableSettings(children, () -> CombinedQsSettings.enabled(this, preferenceKey(key))));
    }
    String scope = switch (key) {
      case CombinedQsSettings.PERMISSION_DIALOG -> "permission";
      case CombinedQsSettings.BLUETOOTH_DETAILS -> "bluetooth";
      case CombinedQsSettings.SHARE_SHEET -> "share";
      case VpnSuggestionHook.KEY -> VPN.tag();
      case AppInfoOpenSettingsProvider.KEY -> "appInfo";
      case CombinedQsSettings.SCREENSHOT -> "screenshot";
      case CombinedQsSettings.LAUNCHER_ICONS -> "launcher";
      default -> null;
    };
    if (scope != null) addScopeControls(body, scope);
    return addItem(list, body);
  }

  private void addFeatureRow(LinearLayout body, String key, int titleId, int description, int iconRes,
      boolean dependent) {
    featureNames.put(preferenceKey(key), titleId);
    boolean preview = Protocol.oosPanel(key) || "ime".equals(key)
        || CombinedQsSettings.SHARE_SHEET.equals(key) || AppInfoOpenSettingsProvider.KEY.equals(key);
    boolean compact = dependent || Protocol.CLIPBOARD_TOAST.equals(key)
        || Protocol.LOCK_CAPSULE_COLORS.equals(key) || Protocol.LOCK_CAPSULE_TEXT.equals(key);
    LinearLayout line = row();
    line.setPaddingRelative(0, 0, dp(16), 0);
    LinearLayout labelArea = row();
    labelArea.setMinimumHeight(dp(compact ? 56 : 64));
    // Centre 24dp icons in the same 36dp column as the main icons.
    labelArea.setPaddingRelative(dp(compact ? 22 : 16), dp(10), dp(12), dp(10));
    addFeatureIcon(labelArea, key, iconRes, compact);
    String title = getString(titleId);
    LinearLayout titles = column();
    titles.setPaddingRelative(dp(compact ? 18 : 12), 0, 0, 0);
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
    toggle.setThumbIconResource(R.drawable.settings_switch_icon);
    toggle.setTag(key);
    toggle.setOnCheckedChangeListener((button, checked) -> changeSetting(key, switchValue(key, checked)));
    settings.add(new SettingRow(key, toggle, preview ? null : line, dependent ? labelArea : null));
    if (preview) {
      toggle.setContentDescription(getString(R.string.replace_accessible, title));
      int tint = color(com.google.android.material.R.attr.colorOnSurfaceVariant);
      LinearLayout.LayoutParams open = new LinearLayout.LayoutParams(dp(18), dp(18));
      open.setMarginStart(dp(8));
      labelArea.addView(icon(R.drawable.ic_open, tint), open);
      labelArea.setTag("preview_" + key);
      String action = getString(switch (key) {
        case "ime" -> R.string.open_picker;
        case AppInfoOpenSettingsProvider.KEY -> R.string.open_app_info;
        default -> R.string.open_panel;
      });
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
  }

  private void addFeatureIcon(LinearLayout row, String key, int iconRes, boolean compact) {
    int iconSize = dp(compact ? 24 : 36);
    // Reserve the filled icon container for AOSP features, including conditional rows like PIN.
    boolean plainIcon = compact || Protocol.OPLUS_HAPTICS.equals(key)
        || CombinedQsSettings.LAUNCHER_ICONS.equals(key) || CombinedQsSettings.WIDGET_EDIT.equals(key)
        || VpnSuggestionHook.KEY.equals(key) || AppInfoOpenSettingsProvider.KEY.equals(key)
        || CombinedQsSettings.SHARE_SHEET.equals(key);
    ImageView symbol = icon(iconRes, color(plainIcon ? com.google.android.material.R.attr.colorOnSurfaceVariant
        : com.google.android.material.R.attr.colorOnPrimaryContainer));
    if (!plainIcon) symbol.setBackground(iconCircle(color(com.google.android.material.R.attr.colorPrimaryContainer)));
    if (!compact) symbol.setPadding(dp(7), dp(7), dp(7), dp(7));
    row.addView(symbol, new LinearLayout.LayoutParams(iconSize, iconSize));
  }

  private void addLauncherShape(LinearLayout list) {
    LinearLayout body = column();
    featureNames.put(CombinedQsSettings.LAUNCHER_SHAPE, R.string.launcher_shape);
    String[] labels = getResources().getStringArray(R.array.launcher_shapes);
    LinearLayout line = row();
    line.setTag(CombinedQsSettings.LAUNCHER_SHAPE);
    line.setMinimumHeight(dp(64));
    line.setPaddingRelative(dp(16), dp(10), dp(20), dp(10));
    addFeatureIcon(line, CombinedQsSettings.LAUNCHER_SHAPE, R.drawable.ic_category, false);
    LinearLayout text = column();
    text.setPaddingRelative(dp(12), 0, dp(8), 0);
    MaterialTextView title = label(getString(R.string.launcher_shape), 16, true);
    wrapText(title);
    text.addView(title);
    MaterialTextView value = supportingText("");
    value.setPadding(0, dp(3), 0, 0);
    text.addView(value);
    line.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
    line.addView(icon(R.drawable.ic_chevron_end, color(com.google.android.material.R.attr.colorOnSurfaceVariant)),
        new LinearLayout.LayoutParams(dp(24), dp(24)));
    Runnable update = () -> {
      LauncherIconShape current = LauncherIconShape.read(this);
      value.setText(labels[current.ordinal()]);
      homeLogo.setBackground(logoBackground(current));
    };
    update.run();
    var fragments = getSupportFragmentManager();
    fragments.setFragmentResultListener(LauncherShapeDialog.TAG, this, (key, result) -> {
      LauncherIconShape selected = LauncherIconShape.parse(result.getString(key));
      if (selected == LauncherIconShape.read(this)) return;
      if (selected.save(this)) {
        update.run();
        updateState(true);
        frameworkScope.refresh();
        recheckMaskAfterChange();
        launcherScope.request();
      } else Snackbar.make(scroll, R.string.combined_save_failed, Snackbar.LENGTH_LONG).show();
    });
    line.setOnClickListener(v -> {
      if (!fragments.isStateSaved() && fragments.findFragmentByTag(LauncherShapeDialog.TAG) == null)
        new LauncherShapeDialog().showNow(fragments, LauncherShapeDialog.TAG);
    });
    ripple(line);
    body.addView(line);
    LinearLayout options = column();
    addFeatureRow(options, CombinedQsSettings.LAUNCHER_PRESETS, R.string.launcher_presets, 0,
        R.drawable.ic_apps, true);
    addFeatureRow(options, CombinedQsSettings.SYSTEM_ICON_MASK, R.string.system_icon_mask,
        R.string.system_icon_mask_desc, R.drawable.ic_baseline_devices_24, true);
    addScopeControls(options, "framework");
    body.addView(options, new LinearLayout.LayoutParams(-1, -2));
    groups.add(new ExpandableSettings(options, () -> LauncherIconShape.read(this) != LauncherIconShape.SYSTEM));
    addItem(list, body);
  }

  private ShapeDrawable logoBackground(LauncherIconShape shape) {
    // The circular fallback belongs to the home logo only.
    if (shape == LauncherIconShape.SYSTEM) shape = LauncherIconShape.CIRCLE;
    float size = LauncherIconShape.SIZE;
    ShapeDrawable icon = new ShapeDrawable(new PathShape(shape.mask(), size, size));
    icon.getPaint().setAntiAlias(true);
    icon.getPaint().setColor(color(androidx.appcompat.R.attr.colorPrimary));
    return icon;
  }

  private ColorStateList resolveRowRippleColors() {
    // Resolve the same state list as the About buttons, including the M3E text button overlay.
    Context themed = MaterialThemeOverlay.wrap(this, null, ROW_BUTTON_STYLE, 0);
    var attrs = themed.obtainStyledAttributes(null,
        new int[]{com.google.android.material.R.attr.rippleColor}, ROW_BUTTON_STYLE, 0);
    try {
      return attrs.getColorStateList(0);
    } finally {
      attrs.recycle();
    }
  }

  private void ripple(View view) {
    // Bound the effect to this click target. SettingsCard clips the outer corners.
    view.setBackground(new RippleDrawable(rowRippleColors, null, new ColorDrawable(Color.WHITE)));
  }

  private void preview(String key) {
    if (AppInfoOpenSettingsProvider.KEY.equals(key)) {
      Intent info = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
          Uri.fromParts("package", getPackageName(), null));
      try { startActivity(info); }
      catch (ActivityNotFoundException | SecurityException unavailable) { notice(R.string.open_failed); }
      return;
    }
    if (CombinedQsSettings.SHARE_SHEET.equals(key)) {
      Intent link = new Intent(Intent.ACTION_SEND).setType("text/plain")
          .putExtra(Intent.EXTRA_TEXT, GitHubUpdates.PROJECT_PAGE);
      try { startActivity(Intent.createChooser(link, null)); }
      catch (ActivityNotFoundException | SecurityException unavailable) { notice(R.string.help_link_failed); }
      return;
    }
    if ("ime".equals(key)) {
      // The picker service checks the calling client. Use the foreground Activity/display.
      getSystemService(android.view.inputmethod.InputMethodManager.class).showInputMethodPicker();
      return;
    }
    request("test", key, false);
    handler.postDelayed(() -> request("status", null, false), 1800);
  }

  private MaterialButton restartAction(LinearLayout page, String tag, int label, Runnable action) {
    MaterialButton button = new MaterialButton(this);
    button.setTag(tag + "_restart");
    button.setIconResource(R.drawable.ic_refresh);
    button.setText(label);
    button.setOnClickListener(v -> action.run());
    button.setVisibility(View.GONE);
    margin(button, 12, 0);
    page.addView(button);
    return button;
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

  // The Mind Space switch is positive, but the persisted option means “hide”.
  private static boolean switchValue(String key, boolean value) {
    return CombinedQsSettings.HIDE_MIND_SPACE.equals(key) ? !value : value;
  }

  private void changeSetting(String key, boolean checked) {
    if (updating) return;
    if (restoring) {
      updateState();
      return;
    }
    if (Protocol.isFeature(key)) {
      request("set", key, checked);
      return;
    }
    if (checked && CombinedQsSettings.PERMISSION_DIALOG.equals(key) && permissionScope.host == null) {
      updateState();
      notice(R.string.permission_controller_missing);
      return;
    }
    if (checked && VpnSuggestionHook.KEY.equals(key) && !VpnSuggestionHook.supported(this)) {
      updateState();
      notice(R.string.vpn_suggestion_missing);
      return;
    }
    boolean combined = "combined_qs".equals(key);
    if (!CombinedQsSettings.setEnabled(this, preferenceKey(key), checked)) {
      updateState();
      Snackbar.make(scroll, R.string.combined_save_failed, Snackbar.LENGTH_LONG).show();
    } else if (hostPreference(preferenceKey(key))) {
      updateState(combined || CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER.equals(key));
      request("status", null, false);
    } else if (CombinedQsSettings.PERMISSION_DIALOG.equals(key)) permissionScope.request();
    else if (CombinedQsSettings.BLUETOOTH_DETAILS.equals(key)) bluetoothDetailsScope.request();
    else if (CombinedQsSettings.SHARE_SHEET.equals(key)) shareScope.request();
    else if (AppInfoOpenSettingsProvider.KEY.equals(key)) appInfoScope.request();
    else if (VpnSuggestionHook.KEY.equals(key)) vpnScope.request();
    else if (CombinedQsSettings.LAUNCHER_ICONS.equals(key) || CombinedQsSettings.LAUNCHER_PRESETS.equals(key)
        || CombinedQsSettings.APP_BUBBLES.equals(key) || CombinedQsSettings.WIDGET_EDIT.equals(key))
      launcherScope.launcherChanged(key, checked);
    else if (CombinedQsSettings.SYSTEM_ICON_MASK.equals(key)) {
      frameworkScope.request();
      recheckMaskAfterChange();
    } else if (CombinedQsSettings.SCREENSHOT.equals(key)) {
      updateState(true);
      screenshotScope.request();
    }
  }

  /** Kept for saved activity state from versions with a CN permission warning. */
  public static final class PermissionWarning extends RetiredDialog {}

  private void recheckMaskAfterChange() {
    handler.removeCallbacks(recheckMask);
    if (CombinedQsSettings.enabled(this, CombinedQsSettings.SYSTEM_ICON_MASK))
      handler.postDelayed(recheckMask, 1500);
  }

  private boolean frameworkMaskApplied() {
    return SystemIconMask.matches(this, SystemIconMask.pathData(LauncherIconShape.read(this)));
  }

  private void updateFrameworkScope(OptionalSettingsScope.State state) {
    MaterialTextView status = pageHost.findViewWithTag("framework_scope_status");
    if (status == null) return;
    MaterialButton retry = pageHost.findViewWithTag("framework_scope_retry");
    int message = switch (state) {
      case OFF -> 0;
      case CONNECTING -> R.string.permission_scope_connecting;
      case REQUESTING -> R.string.framework_scope_requesting;
      case ADDED, READY -> frameworkMaskApplied() ? 0 : R.string.framework_scope_reboot;
      default -> R.string.framework_scope_setup;
    };
    status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
    if (message != 0) status.setText(message);
    retry.setText(R.string.permission_scope_retry);
    retry.setVisibility(message == R.string.framework_scope_setup ? View.VISIBLE : View.GONE);
    retry.setOnClickListener(v -> frameworkScope.request());
  }

  private record HostLabels(String tag, int requesting, int setup, int restart, int failed) {}
  private static final HostLabels SCREENSHOT = new HostLabels("screenshot", R.string.screenshot_scope_requesting,
      R.string.screenshot_scope_setup, R.string.restart_screenshot, R.string.screenshot_restart_failed);
  private static final HostLabels LAUNCHER = new HostLabels("launcher", R.string.launcher_scope_requesting,
      R.string.launcher_scope_setup, R.string.restart_launcher, R.string.launcher_restart_failed);
  private static final HostLabels APP_INFO = new HostLabels("appInfo", R.string.app_info_scope_requesting,
      R.string.app_info_scope_setup, R.string.restart_settings, R.string.settings_restart_failed);
  private static final HostLabels SHARE = new HostLabels("share", R.string.share_scope_requesting,
      R.string.share_scope_setup, R.string.restart_share, R.string.share_restart_failed);

  private static final HostLabels VPN = new HostLabels("vpn", R.string.vpn_scope_requesting,
      R.string.vpn_scope_setup, 0, 0);

  private void updateHostScope(OptionalSettingsScope.State state, OptionalSettingsScope scope) {
    HostLabels labels = scope == appInfoScope ? APP_INFO : scope == shareScope ? SHARE
        : scope == vpnScope ? VPN : scope == screenshotScope ? SCREENSHOT : LAUNCHER;
    String tag = labels.tag();
    MaterialTextView status = pageHost.findViewWithTag(tag + "_scope_status");
    if (status == null) return;
    MaterialButton retry = pageHost.findViewWithTag(tag + "_scope_retry");
    int text = switch (state) {
      case OFF, ADDED, READY -> 0;
      case CONNECTING -> R.string.permission_scope_connecting;
      case REQUESTING -> labels.requesting();
      case ROOT_PENDING -> R.string.root_pending;
      case ROOT_DENIED -> R.string.root_denied;
      case ROOT_TIMEOUT -> R.string.root_timeout;
      case ROOT_FAILED -> labels.failed();
      default -> labels.setup();
    };
    status.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
    if (text != 0) status.setText(text);
    updateSetupButton(retry, state, R.string.permission_scope_retry, scope::request);
    if (scope == appInfoScope) updateSettingsRestarts();
    else if (labels.restart() != 0) showRestart(tag, scope.needsRestart());
    refreshPendingRestarts();
  }

  private void updatePermissionScope(OptionalSettingsScope.State state) {
    if (permissionScopeStatus == null || permissionScopeRetry == null) return;
    int message = switch (state) {
      case CONNECTING -> R.string.permission_scope_connecting;
      case MISSING -> R.string.permission_scope_missing;
      case REQUESTING -> R.string.permission_scope_requesting;
      case FAILED -> R.string.permission_scope_failed;
      case UNAVAILABLE -> R.string.permission_scope_unavailable;
      case ROOT_PENDING -> R.string.permission_scope_root_pending;
      case ROOT_DENIED -> R.string.permission_scope_root_denied;
      case ROOT_TIMEOUT -> R.string.permission_scope_root_timeout;
      case ROOT_FAILED -> R.string.permission_scope_root_failed;
      case OFF, ADDED, READY -> 0;
    };
    permissionScopeStatus.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
    if (message != 0) permissionScopeStatus.setText(message);
    updateSetupButton(permissionScopeRetry, state, R.string.permission_scope_retry, permissionScope::request);
    showRestart("permission", permissionScope.needsRestart());
    refreshPendingRestarts();
  }

  private void updateBluetoothScope(BluetoothDetailsScope.State state) {
    if (bluetoothScopeStatus == null || bluetoothScopeRetry == null) return;
    int message = switch (state) {
      case CONNECTING -> R.string.bluetooth_scope_connecting;
      case MISSING -> R.string.bluetooth_scope_missing;
      case REQUESTING -> R.string.bluetooth_scope_requesting;
      case FAILED -> R.string.bluetooth_scope_failed;
      case UNAVAILABLE -> R.string.bluetooth_scope_unavailable;
      case ROOT_PENDING -> R.string.bluetooth_scope_root_pending;
      case ROOT_DENIED -> R.string.bluetooth_scope_root_denied;
      case ROOT_TIMEOUT -> R.string.bluetooth_scope_root_timeout;
      case ROOT_FAILED -> R.string.bluetooth_scope_root_failed;
      case OFF, ADDED, READY -> 0;
    };
    bluetoothScopeStatus.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
    if (message != 0) bluetoothScopeStatus.setText(message);
    updateSetupButton(bluetoothScopeRetry, state, R.string.bluetooth_scope_retry, bluetoothDetailsScope::request);
    updateSettingsRestarts();
    refreshPendingRestarts();
  }

  // Restarting the Bluetooth settings apps includes the Settings process used by App info.
  private void updateSettingsRestarts() {
    boolean busy = bluetoothDetailsScope.state() == OptionalSettingsScope.State.ROOT_PENDING
        || appInfoScope.state() == OptionalSettingsScope.State.ROOT_PENDING;
    boolean both = bluetoothDetailsScope.needsRestart();
    showRestart("bluetooth", !busy && both);
    showRestart(APP_INFO.tag(), !busy && !both && appInfoScope.needsRestart());
  }

  private void showRestart(String tag, boolean needed) {
    View button = pageHost.findViewWithTag(tag + "_restart");
    button.setEnabled(needed);
    button.setVisibility(needed ? View.VISIBLE : View.GONE);
  }

  private void updateSetupButton(MaterialButton button, OptionalSettingsScope.State state, int label, Runnable setup) {
    boolean visible = state == OptionalSettingsScope.State.MISSING
        || state == OptionalSettingsScope.State.FAILED || state == OptionalSettingsScope.State.UNAVAILABLE;
    button.setText(label);
    button.setOnClickListener(v -> setup.run());
    button.setEnabled(visible);
    button.setVisibility(visible ? View.VISIBLE : View.GONE);
  }

  private void clearGroups() {
    for (ExpandableSettings group : groups) group.cancel();
    groups.clear();
  }

  private void showFeatureStatus() {
    ScrollView view = new ScrollView(this);
    LinearLayout list = column();
    list.setPadding(dp(24), dp(12), dp(24), dp(12));
    view.addView(list);
    featureNames.forEach((key, title) -> {
      LinearLayout line = row();
      line.setPadding(0, dp(9), 0, dp(9));
      MaterialTextView name = label(getString(title), 15, false);
      wrapText(name);
      line.addView(name, new LinearLayout.LayoutParams(0, -2, 3));
      int status = featureStatus(key);
      MaterialTextView value = label(getString(status), 14, true);
      wrapText(value);
      value.setPaddingRelative(dp(10), 0, 0, 0);
      value.setGravity(Gravity.END);
      value.setTextColor(color(status == R.string.state_active || status == R.string.state_via_qs
          ? androidx.appcompat.R.attr.colorPrimary : com.google.android.material.R.attr.colorOnSurfaceVariant));
      line.addView(value, new LinearLayout.LayoutParams(0, -2, 2));
      list.addView(line);
    });
    new MaterialAlertDialogBuilder(this).setTitle(R.string.feature_status).setView(view)
        .setPositiveButton(R.string.close, null).show();
  }

  private static boolean hostPreference(String key) {
    return CombinedQsSettings.QUERY.equals(key) || CombinedQsSettings.HOME_BATTERY.equals(key)
        || CombinedQsSettings.LOCK_WIDGETS.equals(key)
        || CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER.equals(key);
  }

  private int featureStatus(String key) {
    if (Protocol.isFeature(key) || Protocol.FOOTER.equals(key)
        || hostPreference(key)) {
      if (!connected) return revisionChanged ? R.string.state_restart : R.string.offline;
      if (pendingSettings.contains(key) || restoring) return R.string.state_unknown;
      if (hostPreference(key)) {
        if (!liveState.containsKey(key)) return R.string.state_unknown;
        boolean active = liveState.getBoolean(key);
        if (CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER.equals(key)) {
          if (active != CombinedQsSettings.enabled(this, key)) return R.string.state_unknown;
          if (active && !availableFeatures.getBoolean(key)) return R.string.unreadable;
        } else if (active != CombinedQsSettings.enabled(this, key)) return R.string.state_restart;
        if (active && CombinedQsSettings.LOCK_WIDGETS.equals(key) && !availableFeatures.getBoolean(key))
          return R.string.unreadable;
        return active ? R.string.state_active : R.string.disabled_label;
      }
      Bundle effective = liveState.getBundle(Protocol.EFFECTIVE);
      if (effective == null || !effective.containsKey(key)) return R.string.state_unknown;
      if (Protocol.FOOTER.equals(key)) return switch (effective.getString(key, "")) {
        case "native" -> R.string.state_active;
        case "oos" -> R.string.disabled_label;
        case "waiting" -> R.string.state_unknown;
        default -> R.string.unreadable;
      };
      boolean saved = liveState.getBoolean(key);
      boolean active = effective.getBoolean(key);
      if (Protocol.PIN_AUTO_CONFIRM.equals(key) && !liveState.getBoolean(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER))
        return R.string.disabled_label;
      if (Protocol.MEDIA_OUTPUT_MYFC.equals(key) && !effective.getBoolean("media"))
        return R.string.disabled_label;
      if (!active && !saved && !"ime".equals(key)) return R.string.disabled_label;
      if (!availableFeatures.getBoolean(key) || (saved && !active)) return R.string.unreadable;
      if (active && !saved) return R.string.state_via_qs;
      return active ? R.string.state_active : R.string.disabled_label;
    }
    if (CombinedQsSettings.LAUNCHER_PRESETS.equals(key) && LauncherIconShape.read(this) == LauncherIconShape.SYSTEM)
      return R.string.disabled_label;
    boolean enabled = CombinedQsSettings.LAUNCHER_SHAPE.equals(key)
        ? LauncherIconShape.read(this) != LauncherIconShape.SYSTEM : switchValue(key, CombinedQsSettings.enabled(this, key));
    if (!enabled || (CombinedQsSettings.screenshotOption(key)
        && !CombinedQsSettings.enabled(this, CombinedQsSettings.SCREENSHOT))) return R.string.disabled_label;
    if (CombinedQsSettings.SYSTEM_ICON_MASK.equals(key)) {
      return switch (frameworkScope.state()) {
        case ADDED, READY -> frameworkMaskApplied() ? R.string.state_active : R.string.state_restart;
        case MISSING, FAILED -> R.string.state_setup;
        default -> R.string.state_unknown;
      };
    }
    OptionalSettingsScope.State scope = switch (key) {
      case CombinedQsSettings.PERMISSION_DIALOG -> permissionScope.state();
      case CombinedQsSettings.SHARE_SHEET -> shareScope.state();
      case AppInfoOpenSettingsProvider.KEY -> appInfoScope.state();
      case VpnSuggestionHook.KEY -> vpnScope.state();
      case CombinedQsSettings.BLUETOOTH_DETAILS -> bluetoothDetailsScope.state();
      case CombinedQsSettings.LAUNCHER_ICONS, CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT, CombinedQsSettings.LAUNCHER_SHAPE,
          CombinedQsSettings.LAUNCHER_PRESETS -> launcherScope.state();
      default -> screenshotScope.state();
    };
    return switch (scope) {
      case READY, ADDED -> R.string.state_scoped;
      case ROOT_DENIED, ROOT_TIMEOUT, ROOT_FAILED -> R.string.state_restart;
      case MISSING, FAILED -> R.string.state_setup;
      default -> R.string.state_unknown;
    };
  }

  private void notice(int message) {
    if (!isFinishing() && !isDestroyed()) Snackbar.make(scroll, message, Snackbar.LENGTH_LONG).show();
  }

  private boolean backupReady() {
    if (connected && pendingSettings.isEmpty() && !restoring && !restarting) return true;
    notice(R.string.backup_connect);
    return false;
  }

  private void showBackup() {
    if (!backupReady()) return;
    new MaterialAlertDialogBuilder(this).setTitle(R.string.settings_backup)
        .setMessage(R.string.backup_info)
        .setPositiveButton(R.string.export_settings, (dialog, which) -> {
          if (!backupReady()) return;
          pendingExport = SettingsBackup.capture(this);
          try { createBackup.launch("shirasagi-settings.json"); }
          catch (ActivityNotFoundException unavailable) {
            pendingExport = null;
            notice(R.string.backup_failed);
          }
        }).setNegativeButton(R.string.import_settings, (dialog, which) -> {
          try { openBackup.launch(new String[]{"application/json", "text/plain", "application/octet-stream"}); }
          catch (ActivityNotFoundException unavailable) { notice(R.string.restore_failed); }
        }).setNeutralButton(R.string.cancel, null).show();
  }

  private void exportSettings(Uri uri) {
    Bundle copy = pendingExport;
    pendingExport = null;
    if (uri == null) return;
    new Thread(() -> {
      try {
        if (copy == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) throw new IOException();
        try (var out = getContentResolver().openOutputStream(uri, "wt")) {
          if (out == null) throw new IOException();
          SettingsBackup.write(copy, out);
        }
        handler.post(() -> notice(R.string.backup_done));
      } catch (IOException | RuntimeException error) {
        handler.post(() -> notice(R.string.backup_failed));
      }
    }, "settings-export").start();
  }

  private void importSettings(Uri uri) {
    if (uri == null) return;
    new Thread(() -> {
      try {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) throw new IOException();
        Bundle copy;
        try (var in = getContentResolver().openInputStream(uri)) {
          if (in == null) throw new IOException();
          copy = SettingsBackup.read(in);
        }
        handler.post(() -> {
          if (isFinishing() || isDestroyed()) return;
          new MaterialAlertDialogBuilder(this).setTitle(R.string.import_settings)
              .setMessage(R.string.restore_confirm)
              .setPositiveButton(R.string.import_settings, (dialog, which) -> {
                if (backupReady()) request(Protocol.RESTORE, null, false, copy);
              }).setNegativeButton(R.string.cancel, null).show();
        });
      } catch (IOException | RuntimeException error) {
        handler.post(() -> notice(R.string.backup_invalid));
      }
    }, "settings-import").start();
  }

  private void showDiagnostics() {
    if (currentPage == SettingsPage.DIAGNOSTICS) return;
    diagnosticsParent = currentPage;
    if (reportView == null) buildDiagnostics(createPage(SettingsPage.DIAGNOSTICS));
    else reportView.setText(diagnosticReport());
    navigate(SettingsPage.DIAGNOSTICS, true);
    request("status", null, false);
  }

  private void buildDiagnostics(LinearLayout page) {
    MaterialTextView intro = label(getString(R.string.diagnostics_hint), 14, false);
    margin(intro, 0, 18);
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
    MaterialButton status = new MaterialButton(this, null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle);
    status.setText(R.string.feature_status);
    status.setIconResource(R.drawable.ic_diagnostics);
    status.setMinHeight(dp(52));
    status.setOnClickListener(v -> showFeatureStatus());
    margin(status, 6, 0);
    page.addView(status);
    MaterialCardView box =
        card(color(com.google.android.material.R.attr.colorSurfaceBright), 24);
    margin(box, 18, 0);
    reportView = label(diagnosticReport(), 13, false);
    reportView.setTypeface(Typeface.MONOSPACE);
    reportView.setTextIsSelectable(true);
    reportView.setPadding(dp(18), dp(18), dp(18), dp(18));
    box.addView(reportView);
    page.addView(box);
  }

  private void showSetup() {
    new MaterialAlertDialogBuilder(this)
        .setTitle(getString(R.string.connect))
        .setMessage(getString(R.string.setup_steps))
        .setPositiveButton(getString(R.string.check_again), (d, w) -> request("status", null, false))
        .setNegativeButton(getString(R.string.close), null)
        .show();
  }

  private void refreshPendingRestarts() {
    // All controllers report on binding and resuming. Read grants once for the batch.
    if (stateCard != null && quickRestart != null && widgetRestart != null
        && !handler.hasCallbacks(refreshRestarts)) handler.post(refreshRestarts);
  }

  private void confirmPendingRestarts() {
    if (restarting) return;
    updateRestartActions();
    if (pendingHosts.isEmpty()) return;
    if (pendingHosts.equals(Set.of(RootRestart.Host.UI))) {
      confirmRestart();
      return;
    }
    RestartDialog.confirmPending(this, pendingHosts, confirmed -> {
      // Don't add a newly enabled host or restart a revoked one while the dialog is open.
      updateRestartActions();
      var remaining = EnumSet.copyOf(confirmed);
      remaining.retainAll(pendingHosts);
      restartHosts(remaining);
    });
  }

  private void confirmRestart() {
    if (restarting) return;
    new MaterialAlertDialogBuilder(this)
        .setTitle(R.string.restart_title)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.restart, (dialog, which) -> restartSystemUi())
        .show();
  }

  private void updateRestartActions() {
    handler.removeCallbacks(refreshRestarts);
    restartButton.setEnabled(!restarting);
    String action = getString(restarting ? R.string.root_pending : R.string.restart_scopes);
    restartButton.setContentDescription(action);
    restartButton.setTooltipText(action);
    boolean widgetsChanged = appliedWidgets != CombinedQsSettings.enabled(this, CombinedQsSettings.LOCK_WIDGETS);
    boolean quickChanged = revisionChanged || appliedQs != CombinedQsSettings.enabled(this)
        || appliedBattery != CombinedQsSettings.enabled(this, CombinedQsSettings.HOME_BATTERY);
    var hosts = EnumSet.noneOf(RootRestart.Host.class);
    if (launcherScope.needsRestart()) hosts.add(RootRestart.Host.LAUNCHER);
    if (screenshotScope.needsRestart()) hosts.add(RootRestart.Host.SCREENSHOT);
    if (shareScope.needsRestart()) hosts.add(RootRestart.Host.SHARE);
    if (appInfoScope.needsRestart()) hosts.add(RootRestart.Host.SETTINGS);
    if (bluetoothDetailsScope.needsRestart()) {
      hosts.add(RootRestart.Host.SETTINGS);
      hosts.add(RootRestart.Host.WIRELESS);
    }
    if (permissionScope.needsRestart() && permissionScope.host != null)
      hosts.add(permissionScope.host == PermissionControllerHost.GOOGLE
          ? RootRestart.Host.GOOGLE_PERMISSION : RootRestart.Host.ANDROID_PERMISSION);
    scopeUpdates.collectPending(hosts, ((PanelApplication)getApplication()).scopeService()::grantedPackages,
        permissionScope.host);
    if (quickChanged || widgetsChanged) hosts.add(RootRestart.Host.UI);
    pendingHosts = hosts;
    restartRequired = !hosts.isEmpty();
    boolean highlight = restartRequired && !restarting;
    widgetRestart.setVisibility(widgetsChanged && !restarting ? View.VISIBLE : View.GONE);
    quickRestart.setVisibility(quickChanged && !restarting ? View.VISIBLE : View.GONE);
    stateCard.setCardBackgroundColor(color(highlight ? androidx.appcompat.R.attr.colorPrimary
        : com.google.android.material.R.attr.colorSecondaryContainer));
    int foreground = color(highlight ? com.google.android.material.R.attr.colorOnPrimary
        : com.google.android.material.R.attr.colorOnSecondaryContainer);
    stateTitle.setTextColor(foreground);
    stateDetail.setTextColor(foreground);
    ColorStateList tint = ColorStateList.valueOf(foreground);
    stateIcon.setImageTintList(tint);
    stateArrow.setImageTintList(tint);
    stateIcon.setImageResource(restartRequired ? R.drawable.ic_refresh : R.drawable.ic_link);
    boolean onlyUi = hosts.equals(Set.of(RootRestart.Host.UI));
    int status = restartingUi || (restarting && restartRequired) ? R.string.root_pending
        : restartRequired ? (onlyUi ? R.string.restart_required : R.string.restart_scopes_required)
        : ready ? R.string.connected : connected ? R.string.preparing : R.string.offline;
    stateTitle.setText(status);
    stateDetail.setVisibility(restartingUi || restartRequired || ready ? View.GONE : View.VISIBLE);
    stateDetail.setText(connected ? R.string.pending : R.string.setup_hint);
  }

  private void restartSystemUi() {
    restartHosts(Set.of(RootRestart.Host.UI));
  }

  private void restartHosts(Set<RootRestart.Host> hosts) {
    if (restarting || hosts.isEmpty()) return;
    boolean requestedQs = CombinedQsSettings.enabled(this);
    boolean requestedBattery = CombinedQsSettings.enabled(this, CombinedQsSettings.HOME_BATTERY);
    boolean requestedWidgets = CombinedQsSettings.enabled(this, CombinedQsSettings.LOCK_WIDGETS);
    restarting = true;
    restartingUi = hosts.contains(RootRestart.Host.UI);
    updateRestartActions();
    new Thread(() -> {
      try {
        RootRestart.Report report = RootRestart.restart(hosts);
        handler.post(() -> {
          // Scope controllers belong to the Application. Record successful hosts even
          // after rotation and even if another member of the batch couldn't restart.
          Set<String> applied = new HashSet<>();
          for (var host : report.applied()) applied.add(host.process);
          scopeUpdates.applied(applied);
          for (var scope : List.of(appInfoScope, bluetoothDetailsScope, launcherScope, screenshotScope, shareScope))
            scope.appliedManually(applied);
          permissionScope.appliedManually(applied);
          boolean systemUi = report.restarted().contains(RootRestart.Host.UI);
          int message = switch (report.result()) {
            case REQUESTED -> hosts.size() > 1 ? R.string.restart_batch_requested
                : systemUi ? R.string.restart_requested : R.string.restart_host_requested;
            case DENIED -> R.string.root_denied;
            case TIMEOUT -> R.string.root_timeout;
            case NOT_RUNNING -> hosts.equals(Set.of(RootRestart.Host.UI))
                ? R.string.ui_stopped : R.string.restart_idle;
            case FAILED -> hosts.equals(Set.of(RootRestart.Host.UI))
                ? R.string.restart_failed : R.string.restart_hosts_failed;
          };
          finishRestart(message, systemUi, requestedQs, requestedBattery, requestedWidgets);
        });
      } catch (IOException | RuntimeException failure) {
        handler.post(() -> finishRestart(R.string.shell_failed, false, requestedQs, requestedBattery, requestedWidgets));
      }
    }, "RootRestart").start();
  }

  private void finishRestart(int message, boolean systemUi, boolean requestedQs, boolean requestedBattery,
      boolean requestedWidgets) {
    restarting = restartingUi = false;
    if (isFinishing() || isDestroyed()) return;
    if (systemUi) {
      // Separate mode and hosts without a battery view cannot report both values.
      // A live status reply supersedes this fallback on reconnect.
      appliedQs = requestedQs;
      appliedBattery = requestedBattery;
      appliedWidgets = requestedWidgets;
      for (long delay : new long[] {1500, 4000, 8000})
        handler.postDelayed(() -> {
          if (!isFinishing() && !isDestroyed()) request("status", null, false);
        }, delay);
    }
    updateRestartActions();
    notice(message);
  }

  private String offlineReport() {
    DiagnosticSnapshot.Record saved = DiagnosticSnapshot.read(this);
    if (saved == null) return getString(R.string.disconnected);
    String when = java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(saved.time()));
    return getString(R.string.disconnected) + "\n\n" + getString(R.string.saved_diagnostics, when)
        + "\n" + DiagnosticReport.render(this, saved.text());
  }

  private String diagnosticReport() {
    return report + "\n" + ((PanelApplication)getApplication()).publisher().diagnostic()
        + ScreenshotSettingsProvider.diagnostic(this) + "\n\n" + PermissionDialogSettings.diagnostic(this);
  }

  private void request(String command, String feature, boolean enabled) {
    request(command, feature, enabled, null);
  }

  private void request(String command, String feature, boolean enabled, Bundle restore) {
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
      // Save the choice before broadcasting. The activity or SystemUI can disappear during an upgrade.
      if (!"ime".equals(feature) && !CombinedQsSettings.setEnabled(this, feature, enabled)) {
        pendingSettings.remove(feature);
        updateState();
        notice(R.string.combined_save_failed);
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
    if (restore != null) {
      restoring = true;
      intent.putExtra(Protocol.RESTORE, SettingsBackup.systemUi(restore));
    }
    sendOrderedBroadcast(
        intent,
        null,
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context context, Intent ignored) {
            Bundle state = getResultExtras(false);
            int result = getResultCode();
            boolean saved = restore != null ||
                SystemUiSwitches.accept(getApplicationContext(), state, command, feature, result);
            if (restore != null) {
              restoring = false;
              if (result > 0 && Protocol.hasLiveState(state)) {
                try {
                  if (!SettingsBackup.saveLocal(getApplicationContext(), restore, state)) result = Protocol.PARTIAL;
                } catch (RuntimeException failure) { result = Protocol.PARTIAL; }
              } else result = -1;
            }
            if (isFinishing() || isDestroyed()) return;
            if ("set".equals(command)) pendingSettings.remove(feature);
            connected = getResultCode() != 0 && acceptSystemUiState(state);
            if (connected || "status".equals(command)) updateHostRevision();
            if (!connected) {
              ready = false;
              availableFeatures = Bundle.EMPTY;
            }
            if (connected && getResultData() != null) {
              String payload = getResultData();
              report = DiagnosticReport.render(MainActivity.this, payload);
              DiagnosticSnapshot.remember(context, payload);
            } else report = offlineReport();
            updateState("set".equals(command) && ("channels".equals(feature) || "media".equals(feature)));
            if (restore != null) {
              if (result > 0) {
                permissionScope.refresh();
                bluetoothDetailsScope.refresh();
                launcherScope.refresh();
                frameworkScope.refresh();
                screenshotScope.refresh();
                shareScope.refresh();
                appInfoScope.refresh();
                vpnScope.refresh();
                buildPages(null);
                request("status", null, false);
              }
              notice(result < 0 ? R.string.restore_failed : result == Protocol.PARTIAL
                  ? R.string.restore_partial : R.string.restore_done);
            } else if (!saved) notice(R.string.combined_save_failed);
            else if (!connected && !"status".equals(command)) showSetup();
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
    liveState = state;
    ready = state.getBoolean("ready");
    appliedQs = state.getBoolean(CombinedQsSettings.QUERY, appliedQs);
    appliedBattery = state.getBoolean(CombinedQsSettings.HOME_BATTERY, appliedBattery);
    appliedWidgets = state.getBoolean(CombinedQsSettings.LOCK_WIDGETS, appliedWidgets);
    availableFeatures = state.getBundle(Protocol.AVAILABLE);
    return true;
  }

  private boolean hasHapticsTarget() {
    return CombinedQsSettings.enabled(this) || CombinedQsSettings.enabled(this, "channels");
  }

  private void updateState() {
    updateState(false);
  }

  private void updateState(boolean animateGroups) {
    updateRestartActions();
    SharedPreferences choices = CombinedQsSettings.settings(this);
    boolean combined = CombinedQsSettings.read(choices, CombinedQsSettings.QUERY);
    for (ExpandableSettings group : groups) group.refresh(animateGroups);
    updating = true;
    for (SettingRow item : settings) {
      String key = item.key();
      MaterialSwitch toggle = item.toggle();
      boolean stored = CombinedQsSettings.read(choices, preferenceKey(key));
      // While a live command is pending keep the last confirmed position, with the switch disabled.
      boolean shown = pendingSettings.contains(key) ? liveState.getBoolean(key, stored) : stored;
      toggle.setChecked(switchValue(key, shown));
      if (CombinedQsSettings.SYSTEM_ICON_MASK.equals(key) || CombinedQsSettings.LAUNCHER_PRESETS.equals(key)) {
        item.setEnabled(LauncherIconShape.read(this) != LauncherIconShape.SYSTEM);
      } else if (CombinedQsSettings.screenshotOption(key)) {
        item.setEnabled(CombinedQsSettings.read(choices, CombinedQsSettings.SCREENSHOT));
      } else if (Protocol.isFeature(key)) {
        // A saved choice can still be switched off if the hook is unavailable.
        item.setEnabled(connected && !pendingSettings.contains(key)
            && (combined || !Protocol.qsOption(key))
            && (!Protocol.PIN_AUTO_CONFIRM.equals(key)
                || CombinedQsSettings.read(choices, CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER))
            && (!Protocol.OPLUS_HAPTICS.equals(key) || hasHapticsTarget())
            && (!Protocol.MEDIA_OUTPUT_MYFC.equals(key) || CombinedQsSettings.read(choices, "media"))
            && (availableFeatures.getBoolean(key) || (stored && !"ime".equals(key))));
      }
    }
    updating = false;
    if (currentPage == SettingsPage.DIAGNOSTICS) reportView.setText(diagnosticReport());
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
    MaterialCardView c = new SettingsCard(this);
    c.setCardBackgroundColor(background);
    c.setRippleColor(rowRippleColors);
    c.setRadius(dp(radius));
    c.setCardElevation(0);
    c.setStrokeWidth(0);
    return c;
  }

  private static GradientDrawable iconCircle(int color) {
    GradientDrawable circle = new GradientDrawable();
    circle.setShape(GradientDrawable.OVAL);
    circle.setColor(color);
    return circle;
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
