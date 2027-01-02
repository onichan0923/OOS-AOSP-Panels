package dev.oos.nativepanels;

import android.app.Application;
import android.app.KeyguardManager;
import android.content.*;
import android.content.res.Resources;
import android.media.session.*;
import android.os.*;
import android.util.Log;
import android.view.View;
import android.widget.Toast;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.*;
import java.util.List;
import java.util.ArrayDeque;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class PanelRuntime {
  final ModuleEntry module;
  final ClassLoader loader;
  final Handler main = new Handler(Looper.getMainLooper());
  final CombinedQs combinedQs;
  final LockscreenWidgets widgets = new LockscreenWidgets();
  final AppBubbles bubbles = new AppBubbles();
  final NotificationFooter notificationFooter = new NotificationFooter();
  final ClipboardPreviewStyle clipboard = new ClipboardPreviewStyle();
  final ClipboardSyncToasts clipboardToasts = new ClipboardSyncToasts();
  final AospCredentialBouncer credentialBouncer = new AospCredentialBouncer(this);
  final LockscreenOverflow overflow = new LockscreenOverflow();
  final LockscreenCapsuleColors capsuleColors = new LockscreenCapsuleColors();
  final LockscreenCapsuleText capsuleText = new LockscreenCapsuleText();
  final HomeBatteryHook homeBattery = new HomeBatteryHook(this);
  final RecordingUi recordingUi = new RecordingUi(this);
  final CombinedSettingsLaunch settingsLaunch = new CombinedSettingsLaunch(this);
  final DiagnosticSnapshot snapshots = new DiagnosticSnapshot(this);
  final WifiBridge wifi;
  final PanelMotion motion;
  final UserSwitcherPanel users;
  final ModesPanel modes;
  final ChannelPanel channels;
  final FlashlightPanel flashlight;
  final PrivacyPanel privacy;
  boolean channelsHook, flashlightHook, privacyHook;
  volatile Object graph;
  volatile boolean wifiHook, detailsHook, mediaHook, navigationHook, carrierHook, modesHook;
  private volatile Application app;
  private SharedPreferences prefs;
  private volatile String firstNotificationPrefs;
  private ImeMenuStyle imeMenu;
  Object bluetoothModel;
  Object internetManager;
  private Object mediaManager;
  private volatile Resources strings;
  private final ArrayDeque<Event> history = new ArrayDeque<>();
  private boolean registered;

  PanelRuntime(ModuleEntry module, ClassLoader loader) {
    this.module = module;
    this.loader = loader;
    combinedQs = new CombinedQs(this);
    wifi = new WifiBridge(this);
    motion = new PanelMotion(this);
    users = new UserSwitcherPanel(this);
    modes = new ModesPanel(this);
    channels = new ChannelPanel(this);
    privacy = new PrivacyPanel(this);
    flashlight = new FlashlightPanel(this);
  }

  Class<?> type(String name) throws ClassNotFoundException {
    return Class.forName(name, false, loader);
  }

  Context systemUiContext(Context fallback) {
    return app != null ? app : fallback;
  }

  boolean enabled(String key) {
    if (Protocol.MEDIA_OUTPUT_MYFC.equals(key)) return saved(key) && enabled("media");
    if (Protocol.PIN_AUTO_CONFIRM.equals(key))
      return Boolean.TRUE.equals(credentialBouncer.choice()) && saved(key);
    if (combinedQs.layout.hasCombinedGrid() && Protocol.oosPanel(key)) return !failedInGrid.contains(key);
    return saved(key);
  }

  private final java.util.Set<String> failedInGrid = java.util.concurrent.ConcurrentHashMap.newKeySet();
  private boolean saved(String key) {
    return prefs != null && prefs.getBoolean(key, false);
  }

  private String notificationPrefs() {
    return "channels=" + preferenceState("channels") + " lock_overflow=" + preferenceState(Protocol.LOCK_OVERFLOW);
  }

  private String preferenceState(String key) {
    if (prefs == null) return "unavailable";
    if (!prefs.contains(key)) return "unset";
    return saved(key) ? "on" : "off";
  }

  boolean locked() {
    if (app == null) return true;
    KeyguardManager k = app.getSystemService(KeyguardManager.class);
    return k != null && k.isKeyguardLocked();
  }

  private boolean graphErrorLogged;

  Object component() {
    Object current = graph;
    return current != null ? current : resolveGraph();
  }

  private synchronized Object resolveGraph() {
    Application a = app;
    if (graph != null || a == null) return graph;
    try {
      java.lang.reflect.Field component = Reflect.optionalField(a.getClass(), "mSysUIComponent");
      if (component != null) graph = component.get(a);
      if (graph == null) {
        Class<?> api = type("com.android.systemui.dagger.SysUIComponent");
        // Dagger field names can differ across branches. Match the interface on the live application.
        for (Class<?> cls = a.getClass(); graph == null && cls != null && cls != Application.class; cls = cls.getSuperclass()) {
          for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
            if (api.isAssignableFrom(f.getType()) && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
              f.setAccessible(true);
              graph = f.get(a);
              if (graph != null) break;
            }
          }
        }
      }
      if (graph != null) note(R.string.graph_ready);
    } catch (Exception | LinkageError e) {
      if (!graphErrorLogged && module != null) {
        graphErrorLogged = true;
        module.log(Log.ERROR, "OOSNativePanels", text(R.string.graph_read_error), e);
      }
    }
    return graph;
  }

  synchronized void attach(Application a) {
    if (registered) {
      if (a == app && graph == null) resolveGraph();
      return;
    }
    app = a;
    recordingUi.resolveIcons(a);
    try {
      // R.string IDs belong to the module APK. SystemUI has a different resource table.
      Context moduleContext = a.createPackageContext("dev.oos.nativepanels", 0);
      strings = PanelLanguages.withLocales(moduleContext, PanelLanguages.resolve(
          LocaleList.getEmptyLocaleList(), a.getResources().getConfiguration().getLocales())).getResources();
    } catch (android.content.pm.PackageManager.NameNotFoundException e) {
      // LSPosed already supplies the installed APK information, also for a secondary user.
      try {
        strings = a.getPackageManager().getResourcesForApplication(module.getModuleApplicationInfo());
      } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
        module.log(Log.ERROR, "OOSNativePanels", "Module resources unavailable", missing);
        return;
      }
    }
    if (resolveGraph() == null) {
      note(R.string.graph_pending);
      // Give deferred onCreate work one turn. Later commands and provider calls
      // can still complete the binding, without polling or a second receiver.
      main.post(this::resolveGraph);
    }
    prefs =
        a.createDeviceProtectedStorageContext()
            .getSharedPreferences("oos_native_panels_v1", Context.MODE_PRIVATE);
    firstNotificationPrefs = notificationPrefs();
    SystemUiSwitches.apply(prefs, SystemUiSwitches.startup(module, a, prefs));
    imeMenu = new ImeMenuStyle(a.getContentResolver(), prefs, this::text);
    IntentFilter filter = new IntentFilter(Protocol.ACTION);
    BroadcastReceiver receiver =
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context context, Intent intent) {
            RuntimeReply reply = RuntimeReply.capture(() -> handleCommand(intent));
            if (reply.failure() != null)
              module.log(Log.ERROR, "OOSNativePanels", "Could not prepare complete SystemUI response", reply.failure());
            setResultCode(reply.code());
            setResultData(reply.report());
            setResultExtras(reply.values());
          }
        };
    if (Build.VERSION.SDK_INT >= 33)
      a.registerReceiver(receiver, filter, Protocol.PERMISSION, main, Context.RECEIVER_EXPORTED);
    else a.registerReceiver(receiver, filter, Protocol.PERMISSION, main);
    registered = true;
    note(R.string.control_ready);
  }

  RuntimeReply handleCommand(Intent intent) {
    if (graph == null) resolveGraph();
    if (Protocol.RECORD_TILE.equals(intent.getStringExtra("command")))
      return new RuntimeReply(NativeRecording.command(this, intent.getBooleanExtra("click", false)),
          NativeRecording.tileLabel(app), Bundle.EMPTY, null);
    // Capture only on the first settings request, before a set or restore can replace the evidence.
    if (firstNotificationPrefs == null) firstNotificationPrefs = notificationPrefs();
    int code = 1;
    refreshCommandResources(app, intent.getStringExtra("locales"));
    String command = intent.getStringExtra("command");
    String feature = intent.getStringExtra("feature");
    if ("status".equals(command)) {
      SystemUiStartupSettings.remember(app, intent);
      if (SystemUiSwitches.apply(prefs, intent.getBundleExtra(SystemUiSwitches.SNAPSHOT))) refreshSwitches();
      // Only the signature-protected module receiver supplies live settings.
      Bundle extras = intent.getExtras();
      if (extras != null && extras.get(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER) instanceof Boolean choice)
        credentialBouncer.updateChoice(choice);
    }
    try {
      if ("set".equals(command)) {
        if (!Protocol.isFeature(feature)) throw new IllegalArgumentException(text(R.string.unknown_panel));
        boolean enable = intent.getBooleanExtra("enabled", false);
        if (enable && !available(feature)) {
          code = Protocol.UNAVAILABLE;
        } else if ("ime".equals(feature)) {
          if (locked()) throw new IllegalStateException(text(R.string.unlock));
          imeMenu.setEnabled(enable);
          note(enable ? R.string.ime_on : R.string.ime_off);
        } else {
          prefs.edit().putBoolean(feature, enable).remove(SystemUiSwitches.DISABLED + feature).apply();
          if (Protocol.qsOption(feature)) combinedQs.layout.refreshHeaderSettings();
          if (Protocol.LOCK_OVERFLOW.equals(feature)) overflow.refresh();
          if (Protocol.LOCK_CAPSULE_COLORS.equals(feature)) capsuleColors.refresh();
          if (Protocol.LOCK_CAPSULE_TEXT.equals(feature)) capsuleText.refresh();
          note(R.string.hook_state, featureName(feature), enable);
        }
      } else if (Protocol.RESTORE.equals(command)) {
        code = restoreSettings(intent.getBundleExtra(Protocol.RESTORE));
      } else if ("test".equals(command)) {
        if (locked()) throw new IllegalStateException(text(R.string.unlock));
        if ("internet".equals(feature)) showInternet(null);
        else if ("bluetooth".equals(feature)) showBluetooth(null);
        else if ("media".equals(feature)) testMedia();
        else if ("modes".equals(feature)) modes.show(null);
        else if ("flashlight".equals(feature)) flashlight.test();
        else if ("users".equals(feature)) users.preview();
        else if ("privacy".equals(feature)) privacy.show(null, true);
        else throw new IllegalArgumentException(text(R.string.unknown_panel));
      } else if (!"status".equals(command)) throw new IllegalArgumentException(text(R.string.unknown_command));
    } catch (Throwable e) {
      if (Protocol.RESTORE.equals(command)) {
        if (module != null) module.log(Log.WARN, "OOSNativePanels", "Cannot restore settings", e);
      } else if ("ime".equals(feature)) note(R.string.ime_problem, e.toString());
      else if ("set".equals(command)) recordFailure(feature, e);
      else failure(feature, e);
      code = -1;
    }
    String imeValue = null;
    boolean imeReadable = false;
    try {
      imeValue = imeMenu.read();
      imeReadable = true;
    } catch (RuntimeException error) {
      note(R.string.ime_read_error, error.getClass().getSimpleName());
    }
    Bundle values = new Bundle();
    Bundle capabilities = new Bundle();
    values.putString(Protocol.REVISION, BuildConfig.SYSTEM_UI_REVISION);
    values.putBoolean("ready", graph != null);
    // Report only settings actually applied in this process. The saved startup cache
    // may already contain the user's next choice, or QS may be in separate mode.
    int panel = combinedQs.status;
    values.putBoolean(Protocol.SEPARATE_QS, panel == R.string.combined_separate);
    if (panel == R.string.combined_selected || panel == R.string.combined_oos)
      values.putBoolean(CombinedQsSettings.QUERY, panel == R.string.combined_selected);
    Boolean credentials = credentialBouncer.choice();
    if (credentials != null) values.putBoolean(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, credentials);
    values.putBoolean(CombinedQsSettings.LOCK_WIDGETS, widgets.requested);
    capabilities.putBoolean(CombinedQsSettings.LOCK_WIDGETS, widgets.ready);
    Boolean battery = homeBattery.startupEnabled();
    if (battery != null) values.putBoolean(CombinedQsSettings.HOME_BATTERY, battery);
    capabilities.putBoolean(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, credentialBouncer.available());
    Bundle effective = new Bundle();
    for (String key : Protocol.KEYS) {
      values.putBoolean(key, "ime".equals(key) ? "1".equals(imeValue) : saved(key));
      capabilities.putBoolean(key, "ime".equals(key) ? imeReadable : available(key));
      effective.putBoolean(key, "ime".equals(key) ? "1".equals(imeValue) : enabled(key));
    }
    effective.putString(Protocol.FOOTER, notificationFooter.state());
    values.putBundle(SystemUiSwitches.DISABLED, SystemUiSwitches.disabled(prefs));
    values.putBundle(Protocol.EFFECTIVE, effective);
    values.putBundle(Protocol.AVAILABLE, capabilities);
    String ime = imeReadable ? String.valueOf(imeValue) : null;
    return RuntimeReply.withReport(code, values, () -> status(true, ime));
  }

  private int restoreSettings(Bundle input) {
    if (locked()) throw new IllegalStateException(text(R.string.unlock));
    if (input == null || input.size() != Protocol.KEYS.length) throw new IllegalArgumentException();
    for (String key : Protocol.KEYS)
      if (!(input.get(key) instanceof Boolean)) throw new IllegalArgumentException(key);
    boolean skipped = false;
    SharedPreferences.Editor editor = prefs.edit();
    for (String key : Protocol.KEYS) {
      if ("ime".equals(key)) continue;
      // Dependent options may become available only after restoring their parent.
      boolean dependent = Protocol.qsOption(key) || Protocol.PIN_AUTO_CONFIRM.equals(key)
          || Protocol.MEDIA_OUTPUT_MYFC.equals(key);
      boolean on = input.getBoolean(key);
      if (on && !dependent && !available(key) && !saved(key)) skipped = true;
      else editor.putBoolean(key, on).remove(SystemUiSwitches.DISABLED + key);
    }
    if (!editor.commit()) throw new IllegalStateException("Cannot save SystemUI preferences");
    try {
      if (imeMenu != null) imeMenu.setEnabled(input.getBoolean("ime"));
      else skipped = true;
    } catch (RuntimeException denied) {
      skipped = true;
      note(R.string.ime_problem, denied.toString());
    }
    refreshSwitches();
    return skipped ? Protocol.PARTIAL : 1;
  }

  private void refreshSwitches() {
    combinedQs.layout.refreshHeaderSettings();
    overflow.refresh();
    capsuleColors.refresh();
    capsuleText.refresh();
  }

  private void refreshCommandResources(Application host, String locales) {
    if (locales == null || locales.isEmpty()) return;
    try {
      // After an APK replacement the previous package Context can point at a removed APK.
      Context current = host.createPackageContext(BuildConfig.APPLICATION_ID, 0);
      strings = PanelLanguages.withLocales(current, PanelLanguages.resolve(
          LocaleList.forLanguageTags(locales), host.getResources().getConfiguration().getLocales())).getResources();
    } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException unavailable) {
      module.log(Log.WARN, "OOSNativePanels", "Could not refresh module strings", unavailable);
    }
  }

  private boolean available(String feature) {
    return switch (feature) {
      case Protocol.CLIPBOARD -> clipboard.ready;
      case Protocol.CLIPBOARD_TOAST -> clipboardToasts.ready;
      case Protocol.LOCK_OVERFLOW -> overflow.ready;
      case Protocol.LOCK_CAPSULE_COLORS -> capsuleColors.ready;
      case Protocol.LOCK_CAPSULE_TEXT -> capsuleText.ready;
      case Protocol.PIN_AUTO_CONFIRM -> credentialBouncer.autoConfirm.ready;
      case Protocol.QS_CLOCK_SECONDS, Protocol.QS_HIDE_ESTIMATE -> combinedQs.status == R.string.combined_selected;
      case "ime" -> imeMenu != null;
      case "internet" -> graph != null && (wifiHook || detailsHook);
      case "bluetooth" -> graph != null && detailsHook;
      case "media", Protocol.MEDIA_OUTPUT_MYFC -> graph != null && mediaHook;
      case "modes" -> graph != null && modesHook;
      case "channels" -> graph != null && channelsHook;
      case Protocol.OPLUS_HAPTICS -> graph != null;
      case "flashlight" -> graph != null && flashlightHook;
      case "privacy" -> graph != null && privacyHook;
      case "users" -> graph != null && detailsHook && users.ready;
      default -> false;
    };
  }

  Object provider(String name) throws Throwable {
    Object g = component();
    if (g == null) throw new IllegalStateException(text(R.string.graph_missing));
    Object provider = Reflect.get(g, name);
    return Reflect.call(provider, "get");
  }

  void showInternet(Object source) throws Throwable {
    Object ap = provider("provideAccessPointControllerImplProvider");
    boolean mobile = (Boolean) Reflect.call(ap, "canConfigMobileData");
    boolean wifi = (Boolean) Reflect.call(ap, "canConfigWifi");
    Object manager = provider("internetDialogManagerProvider");
    internetManager = manager;
    Reflect.invoke(
        Reflect.method(
            manager.getClass(),
            "create",
            boolean.class,
            boolean.class,
            boolean.class,
            type("com.android.systemui.animation.Expandable")),
        manager,
        mobile,
        wifi,
        true,
        source);
    note(R.string.internet_open);
  }

  void showBluetooth(Object source) throws Throwable {
    Object controller = provider("bluetoothControllerImplProvider");
    if (!(Boolean) Reflect.call(controller, "canConfigBluetooth"))
      throw new IllegalStateException(text(R.string.bt_denied));
    if (bluetoothModel == null) {
      Object original = provider("bluetoothDetailsContentViewModelProvider");
      bluetoothModel = SafeScope.copyBluetoothModel(this, original);
    }
    Reflect.invoke(
        Reflect.method(
            bluetoothModel.getClass(),
            "showDialog",
            type("com.android.systemui.animation.Expandable")),
        bluetoothModel,
        source);
    note(R.string.bt_open);
  }

  Context currentUserContext(Context context) throws Throwable {
    try {
      return (Context) Reflect.call(provider("provideUserTrackerProvider"), "getUserContext");
    } catch (ReflectiveOperationException | IllegalStateException unavailable) {
      int id = (Integer) Reflect.method(android.app.ActivityManager.class, "getCurrentUser").invoke(null);
      android.os.UserHandle handle = (android.os.UserHandle) Reflect.method(android.os.UserHandle.class, "of", int.class).invoke(null, id);
      return (Context) Reflect.method(Context.class, "createContextAsUser", android.os.UserHandle.class, int.class)
          .invoke(context, handle, 0);
    }
  }

  UserHandle currentUser() throws Throwable {
    return (UserHandle) Reflect.call(provider("provideUserTrackerProvider"), "getUserHandle");
  }

  // SystemUI's player can request the chooser on the lock screen. Its ActivityStarter
  // handles unlock for destinations such as pairing a new device or opening the app.
  boolean shouldReplaceMediaOutput() {
    return Looper.myLooper() == main.getLooper() && enabled("media") && component() != null;
  }

  void testMedia() throws Throwable {
    MediaSessionManager sessions = app.getSystemService(MediaSessionManager.class);
    List<MediaController> active;
    @SuppressWarnings("unchecked")
    List<MediaController> selected =
        (List<MediaController>)
            Reflect.invoke(
                Reflect.method(
                    MediaSessionManager.class,
                    "getActiveSessionsForUser",
                    ComponentName.class,
                    UserHandle.class),
                sessions,
                null,
                currentUser());
    active = selected;
    MediaController best = null;
    for (MediaController c : active) {
      if (best == null) best = c;
      PlaybackState s = c.getPlaybackState();
      if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
        best = c;
        break;
      }
    }
    Object manager = provider("mediaOutputDialogManagerProvider");
    showMedia(
        manager,
        best == null ? null : best.getPackageName(),
        best == null ? null : best.getSessionToken(),
        true,
        null);
  }

  void showMedia(
      Object manager, String packageName, MediaSession.Token token, boolean above, View sourceView)
      throws Throwable {
    mediaManager = manager;
    Class<?> switching = type("com.android.systemui.media.dialog.MediaSwitchingType");
    Object output = switching.getField("OUTPUT").get(null);
    // SystemUI also finds the player's session by package when the token is absent.
    // Only the app-independent routing dialog hides the playback header.
    boolean includePlaybackAndAppMetadata = packageName != null && !packageName.isEmpty();
    Reflect.invoke(
        Reflect.method(
            manager.getClass(),
            "createAndShow",
            UserHandle.class,
            String.class,
            boolean.class,
            type("com.android.systemui.animation.DialogTransitionAnimator$Controller"),
            boolean.class,
            MediaSession.Token.class,
            switching,
            boolean.class),
        manager,
        currentUser(),
        packageName,
        above,
        motion.mediaController(sourceView),
        includePlaybackAndAppMetadata,
        token,
        output,
        false);
    note(R.string.media_open);
  }

  interface Work {
    Object run() throws Throwable;
  }

  Object redirect(XposedInterface.Chain chain, String key, Object asyncReturn, Work action)
      throws Throwable {
    // A tap during startup must not persist a disabled preference. Let OOS
    // handle just that request until SystemUI has published its component.
    if (Protocol.oosPanel(key) && component() == null) return chain.proceed();
    if (Looper.myLooper() == Looper.getMainLooper()) {
      try {
        return action.run();
      } catch (Throwable e) {
        failure(key, e);
        return chain.proceed();
      }
    }
    // Never retain the Xposed Chain across threads. Keep an original-method invoker instead.
    Method method = (Method) chain.getExecutable();
    Object target = chain.getThisObject();
    Object[] args = chain.getArgs().toArray();
    Handler caller = Looper.myLooper() == null ? main : new Handler(Looper.myLooper());
    XposedInterface.Invoker<?, Method> original =
        module.getInvoker(method).setType(XposedInterface.Invoker.Type.ORIGIN);
    main.post(
        () -> {
          try {
            action.run();
          } catch (Throwable e) {
            failure(key, e);
            caller.post(
                () -> {
                  try {
                    original.invoke(target, args);
                  } catch (Throwable fallback) {
                    failure(key, fallback);
                  }
                });
          }
        });
    return asyncReturn;
  }

  String text(int id, Object... args) {
    return RuntimeReply.text(strings, id, args);
  }

  // Keep translated fields as resource IDs, so the log can also be read after a language change.
  private static final class Event {
    final int id;
    final Object[] args;
    String trace;

    Event(int id, Object... args) {
      this.id = id;
      this.args = args;
    }

    JSONArray encode() {
      JSONArray values = new JSONArray();
      for (Object arg : args) {
        if (arg instanceof Event label) values.put(label.encode());
        else if (arg instanceof String text) values.put(limit(text, 2048));
        else values.put(arg);
      }
      JSONArray event = new JSONArray().put(id).put(values);
      if (trace != null) event.put(limit(trace, 4096));
      return event;
    }
  }

  private Event featureName(String key) {
    return new Event(switch (key) {
      case "internet" -> R.string.internet;
      case "modes" -> R.string.modes;
      case "bluetooth" -> R.string.bluetooth;
      case "media" -> R.string.media;
      case Protocol.MEDIA_OUTPUT_MYFC -> R.string.media_output_myfc;
      case "users" -> R.string.users;
      case "privacy" -> R.string.privacy;
      case "channels" -> R.string.channels;
      case Protocol.OPLUS_HAPTICS -> R.string.oplus_haptics;
      case Protocol.CLIPBOARD -> R.string.clipboard_overlay;
      case Protocol.CLIPBOARD_TOAST -> R.string.clipboard_sync_toast;
      case Protocol.LOCK_OVERFLOW -> R.string.lock_overflow;
      case Protocol.LOCK_CAPSULE_COLORS -> R.string.lock_capsule_colors;
      case Protocol.LOCK_CAPSULE_TEXT -> R.string.lock_capsule_text;
      case Protocol.PIN_AUTO_CONFIRM -> R.string.pin_auto_confirm;
      case Protocol.QS_CLOCK_SECONDS -> R.string.qs_clock_seconds;
      case Protocol.QS_HIDE_ESTIMATE -> R.string.qs_hide_estimate;
      case "flashlight" -> R.string.flashlight;
      case "ime" -> R.string.ime;
      default -> R.string.unknown_panel;
    });
  }

  void message(int id) {
    note(id);
    main.post(() -> Toast.makeText(app, text(id), Toast.LENGTH_SHORT).show());
  }

  private synchronized void record(Event entry) {
    if (history.size() == 100) history.removeFirst();
    history.addLast(entry);
  }

  void note(int id, Object... args) {
    Event entry = new Event(id, args);
    record(entry);
  }

  void failure(String feature, Throwable error) {
    Throwable e =
        error instanceof InvocationTargetException && error.getCause() != null
            ? error.getCause()
            : error;
    if (feature != null && Protocol.oosPanel(feature) && combinedQs.layout.hasCombinedGrid())
      failedInGrid.add(feature);
    else if (Protocol.isFeature(feature) && prefs != null)
      prefs.edit().putBoolean(feature, false).putBoolean(SystemUiSwitches.DISABLED + feature, true).apply();
    recordFailure(feature, e);
    if (Looper.myLooper() == Looper.getMainLooper()) cleanup(feature);
    else main.post(() -> cleanup(feature));
    if (app != null)
      main.post(() -> Toast.makeText(app, text(R.string.auto_disabled), Toast.LENGTH_LONG).show());
  }

  void recordFailure(String feature, Throwable e) {
    Event entry = new Event(R.string.failure_detail, featureName(String.valueOf(feature)),
        e.getClass().getSimpleName(), String.valueOf(e.getMessage()));
    entry.trace = Log.getStackTraceString(e);
    record(entry);
    module.log(Log.ERROR, "OOSNativePanels", String.valueOf(feature), e);
    if (app != null) main.post(() -> snapshots.failure(app));
  }

  private void cleanup(String feature) {
    try {
      if ("internet".equals(feature) && internetManager != null) {
        Object dialog = Reflect.field(internetManager.getClass(), "dialog").get(null);
        if (dialog instanceof android.app.Dialog) ((android.app.Dialog) dialog).dismiss();
        Reflect.call(internetManager, "destroyDialog");
      } else if ("media".equals(feature) && mediaManager != null)
        Reflect.call(mediaManager, "dismiss");
      else if ("bluetooth".equals(feature) && bluetoothModel != null)
        Reflect.call(bluetoothModel, "cancelJob");
      else if ("modes".equals(feature)) modes.dismiss();
    } catch (Throwable cleanupError) {
      module.log(Log.WARN, "OOSNativePanels", text(R.string.cleanup_error), cleanupError);
    }
  }

  private static String limit(String text, int max) {
    if (text.length() <= max) return text;
    int end = Character.isHighSurrogate(text.charAt(max - 1)) ? max - 1 : max;
    return text.substring(0, end) + "…";
  }

  String status() {
    return status(false, null);
  }

  // Live replies and offline failure snapshots share the same resource-independent data.
  private synchronized String status(boolean includeIme, String ime) {
    try {
      int panel = combinedQs.status;
      JSONObject data = new JSONObject()
          .put("graph", graph != null)
          .put("hooks", new JSONArray().put(wifiHook).put(detailsHook).put(mediaHook)
              .put(navigationHook).put(carrierHook).put(modesHook).put(channelsHook)
              .put(flashlightHook).put(privacyHook).put(detailsHook && users.ready))
          .put("channels", channels.report())
          .put("notificationPrefs", "first(" + (firstNotificationPrefs == null ? "pending" : firstNotificationPrefs)
              + ") now(" + notificationPrefs() + ")")
          .put("clipboard", clipboard.report())
          .put("toasts", clipboardToasts.report())
          .put("credentials", credentialBouncer.report())
          .put("appBubbles", bubbles.report())
          .put("hubWidgets", widgets.requested ? widgets.sizing.report() : null)
          .put("overflow", overflow.report() + capsuleColors.report())
          .put("panel", panel)
          .put("setting", combinedQs.settingSource)
          .put("footer", notificationFooter.report())
          .put("battery", homeBattery.report())
          .put("recording", recordingUi.report());
      if (panel == R.string.combined_selected) {
        data.put("expansion", combinedQs.expansion.report())
            .put("layout", combinedQs.layout.report())
            .put("editor", combinedQs.editor.report());
      }
      String error = combinedQs.error;
      if (error != null) data.put("error", limit(error, 8192));
      if (includeIme) data.put("ime", ime == null ? JSONObject.NULL : ime);

      // Budget by encoded length, including escaped stack traces. Keep the newest whole events.
      JSONArray events = new JSONArray();
      int remaining = 20000;
      for (var it = history.descendingIterator(); it.hasNext(); ) {
        JSONArray entry = it.next().encode();
        remaining -= entry.toString().length() + 1;
        if (remaining < 0) break;
        events.put(entry);
      }
      data.put("events", events);
      String payload = DiagnosticSnapshot.PREFIX + data;
      if (payload.length() > DiagnosticSnapshot.MAX_CHARS) {
        data.remove("error");
        data.remove("layout");
        data.remove("expansion");
        payload = DiagnosticSnapshot.PREFIX + data;
        if (payload.length() > DiagnosticSnapshot.MAX_CHARS)
          throw new IllegalStateException("Oversized SystemUI diagnostics");
      }
      return payload;
    } catch (JSONException invalid) {
      throw new IllegalStateException(invalid);
    }
  }
}
