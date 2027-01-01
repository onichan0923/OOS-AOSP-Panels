package dev.oos.nativepanels;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Looper;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.widget.LinearLayout;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Presentation only. SystemUI owns the recording, clock, chip model and composable. */
final class RecordingUi {
  private static final String CHIPS = "com.android.systemui.statusbar.chips.ui.";
  private static final String LIVE = "com.oplus.systemui.statusbar.seeding.";
  private final PanelRuntime runtime;
  private WeakReference<View> bar = new WeakReference<>(null);
  private Class<?> active, countdown, recordingTimer;
  private boolean recording;
  private Method content, seconds, icon, chip;
  private final RecordingChipHost chipHost;
  final RecordingCloud cloud;
  private Object latestTimer, cloudModel, pendingChip;
  private String cloudTimerKey;
  private final Runnable fallback = () -> {
    Object value = pendingChip;
    pendingChip = null;
    if (value != null) showChip(value);
  };
  private volatile String timerStatus = "idle";
  private volatile String status = "unavailable";
  private volatile int oldIcon, savedIcon, replaced;
  private volatile int carried, merged;
  private volatile String alertState = "unavailable";

  RecordingUi(PanelRuntime runtime) {
    this.runtime = runtime;
    chipHost = new RecordingChipHost(runtime.main);
    cloud = new RecordingCloud(runtime);
  }

  void resolveIcons(Context context) {
    var res = context.getResources();
    oldIcon = res.getIdentifier("ic_screenrecord", "drawable", Protocol.TARGET);
    savedIcon = res.getIdentifier("vd_screenrecord", "drawable", Protocol.TARGET);
  }

  static boolean saved(String channel, String group, String pkg, int id, int source, int replacement) {
    return "screen_record".equals(channel) && "screen_record_saved".equals(group)
        && Protocol.TARGET.equals(pkg) && source != 0 && id == source && replacement != 0;
  }

  void installSavedIcon() throws ReflectiveOperationException {
    // The ROM's 14dp ic_screenrecord is themed as a control. Use SystemUI's
    // white static recording vector for the notification mask. Leave the
    // BigPictureStyle thumbnail, group, actions and pending intents intact.
    Field small = Reflect.field(Notification.class, "mSmallIcon");
    Method notify = NotificationManager.class.getMethod("notify", String.class, int.class, Notification.class);
    runtime.module.hook(notify).setId("native-panels:record-saved-icon")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Notification n = (Notification)c.getArg(2);
          Icon src = n == null ? null : n.getSmallIcon();
          if (src == null || src.getType() != Icon.TYPE_RESOURCE || !saved(n.getChannelId(), n.getGroup(),
              src.getResPackage(), src.getResId(), oldIcon, savedIcon)) return c.proceed();
          Notification copy = n.clone();
          small.set(copy, Icon.createWithResource(Protocol.TARGET, savedIcon));
          copy.icon = savedIcon;
          replaced++;
          return c.proceed(new Object[]{c.getArg(0), c.getArg(1), copy});
        });
  }

  void attach(View view) {
    bar = new WeakReference<>(view);
    // The phone status bar can be recreated without a new recording event.
    if (latestTimer != null) runtime.main.post(() -> {
      if (latestTimer != null && bar.get() == view) update(latestTimer);
    });
  }

  static boolean sameRecording(String recordingKey, String recorder, String shareKey, String sharing,
      boolean hasStop) {
    return hasStop && "ScreenRecord".equals(recordingKey) && "ShareToApp".equals(shareKey)
        && Protocol.TARGET.equals(recorder) && Protocol.TARGET.equals(sharing);
  }

  // ScreenRecordChipInteractor emits a provisional timer before the projection
  // host is known. Keep its clock and icon consistent, but never infer ownership.
  static boolean canStyleTimer(String owner) {
    return owner == null || owner.isEmpty() || Protocol.TARGET.equals(owner);
  }

  // The generic projection chip has no managing package. The accompanying
  // OOS card can still identify its owner. Never guess when the two disagree.
  static String alertOwner(String card, String managing) {
    if (card == null || card.isEmpty()) return managing;
    return managing == null || managing.isEmpty() || card.equals(managing) ? card : null;
  }

  static final String TIMER_FLOW =
      "com.android.systemui.statusbar.chips.screenrecord.ui.viewmodel.ScreenRecordChipViewModel$special$$inlined$map$2$2";

  void installTimerCopy() throws ReflectiveOperationException {
    Class<?> model = runtime.type(CHIPS + "model.OngoingActivityChipModel");
    Class<?> running = runtime.type(model.getName() + "$Active");
    Class<?> timer = runtime.type(model.getName() + "$Content$Timer");
    Method key = running.getMethod("getKey"), body = running.getMethod("getContent");
    Method card = running.getMethod("getChipCardModel");
    Method setCard = running.getMethod("setChipCardModel", card.getReturnType());
    Method copy = running.getDeclaredMethod("copy$default", running, body.getReturnType());
    // ScreenRecordChipViewModel.chipWithConsistentTimer copies Active with
    // the previous chronometer. OOS stores its title and stop callback outside
    // the Kotlin data class constructor, so that copy loses both.
    runtime.module.hook(copy).setId("native-panels:record-chip-timer")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          Object before = c.getArg(0);
          if (timer.isInstance(c.getArg(1)) && "ScreenRecord".equals(key.invoke(before))
              && timer.isInstance(body.invoke(before)) && card.invoke(result) == null) {
            Object controls = card.invoke(before);
            if (controls != null) {
              setCard.invoke(result, controls);
              carried++;
            }
          }
          return result;
        });
    runtime.module.deoptimize(runtime.type(TIMER_FLOW)
        .getDeclaredMethod("emit", Object.class, runtime.type("kotlin.coroutines.Continuation")));
  }

  // Neither the timer flow's generated class nor its optimization is an
  // installation dependency of the live alert adapter.
  void installAlerts() throws ReflectiveOperationException {
    Class<?> model = runtime.type(CHIPS + "model.OngoingActivityChipModel");
    Class<?> running = runtime.type(model.getName() + "$Active");
    Class<?> timer = runtime.type(model.getName() + "$Content$Timer");
    Method key = running.getMethod("getKey"), body = running.getMethod("getContent");
    Method card = running.getMethod("getChipCardModel");
    var inactive = runtime.type(model.getName() + "$Inactive").getConstructor(int.class);
    Method owner = card.getReturnType().getMethod("getPackageName");
    Method stop = card.getReturnType().getMethod("getStopIntent");
    Method callback = card.getReturnType().getMethod("getPositivePair");
    Method managing = running.getMethod("getManagingPackageName");
    // Hook the Function4 called by Flow.combine directly. Its invokeSuspend
    // helper can be inlined. Only change the OOS alert adapter's share input.
    Method combined = runtime.type(LIVE + "OplusLiveAlertViewModel$internalChips$1")
        .getDeclaredMethod("invoke", Object.class, Object.class, Object.class, Object.class);
    runtime.module.hook(combined).setId("native-panels:record-live-alert")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object recording = c.getArg(0), sharing = c.getArg(1);
          if (!running.isInstance(recording) || !timer.isInstance(body.invoke(recording))
              || !running.isInstance(sharing)) return c.proceed();
          alertState = "pair";
          Object controls = card.invoke(recording), projection = card.invoke(sharing);
          boolean canStop = controls != null && stop.invoke(controls) != null && callback.invoke(controls) != null;
          String recorder = alertOwner(controls == null ? null : (String)owner.invoke(controls),
              (String)managing.invoke(recording));
          String host = alertOwner(projection == null ? null : (String)owner.invoke(projection),
              (String)managing.invoke(sharing));
          if (!sameRecording((String)key.invoke(recording), recorder, (String)key.invoke(sharing), host, canStop)) {
            alertState = !canStop ? "no-stop" : !Protocol.TARGET.equals(recorder) ? "recorder-owner"
                : !Protocol.TARGET.equals(host) ? "share-owner" : "keys";
            return c.proceed();
          }
          // Inactive withdraws an earlier Live Alert without changing the
          // underlying projection, privacy indicators or cast state.
          Object[] args = c.getArgs().toArray();
          args[1] = inactive.newInstance(1);
          Object result = c.proceed(args);
          merged++;
          alertState = "merged";
          return result;
        });
    alertState = "waiting";
  }

  void installLiveIcon() throws ReflectiveOperationException {
    Class<?> model = runtime.type(CHIPS + "model.OngoingActivityChipModel");
    Class<?> running = runtime.type(model.getName() + "$Active");
    Class<?> timer = runtime.type(model.getName() + "$Content$Timer");
    Method body = running.getMethod("getContent"), card = running.getMethod("getChipCardModel");
    Method owner = card.getReturnType().getMethod("getPackageName");
    Class<?> alert = runtime.type(LIVE + "LiveAlertChipModel");
    Class<?> record = runtime.type(alert.getName() + "$ScreenRecordChipModel");
    Method value = alert.getMethod("getModel");
    Method notification = alert.getDeclaredMethod("toNotification", Icon.class, Context.class, android.os.UserHandle.class);
    runtime.module.hook(notification).setId("native-panels:record-live-icon")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          if (savedIcon == 0 || !record.isInstance(c.getThisObject())) return c.proceed();
          Object item = value.invoke(c.getThisObject());
          if (!running.isInstance(item) || !timer.isInstance(body.invoke(item))) return c.proceed();
          Object controls = card.invoke(item);
          if (controls == null || !canStyleTimer((String)owner.invoke(controls))) return c.proceed();
          Object[] args = c.getArgs().toArray();
          args[0] = Icon.createWithResource(Protocol.TARGET, savedIcon);
          return c.proceed(args);
        });
  }

  void installRecordingState() throws ReflectiveOperationException {
    Class<?> controller = runtime.type("com.android.systemui.screenrecord.RecordingController");
    Field recordingState = Reflect.field(controller, "mIsRecording");
    if (recordingState.getType() != boolean.class) return;
    runtime.module.hook(controller.getDeclaredMethod("updateState", boolean.class))
        .setId("native-panels:record-state").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          boolean before = recordingState.getBoolean(c.getThisObject());
          Object result = c.proceed();
          boolean after = recordingState.getBoolean(c.getThisObject());
          if (before != after) runtime.main.post(() -> runtime.combinedQs.expansion.recordingChanged(after));
          return result;
        });
  }

  void installChip() throws ReflectiveOperationException {
    Class<?> model = runtime.type(CHIPS + "model.OngoingActivityChipModel");
    active = runtime.type(model.getName() + "$Active");
    countdown = runtime.type(model.getName() + "$Content$Countdown");
    recordingTimer = runtime.type(model.getName() + "$Content$Timer");
    content = active.getMethod("getContent");
    icon = active.getMethod("getIcon");
    seconds = countdown.getMethod("getSecondsUntilStarted");
    chip = runtime.type(CHIPS + "compose.OngoingActivityChipKt").getMethod("OngoingActivityChip",
        active, runtime.type("com.android.systemui.statusbar.notification.icon.ui.viewbinder."
            + "NotificationIconContainerViewBinder$IconViewStore"),
        runtime.type("androidx.compose.ui.Modifier"), runtime.type("androidx.compose.runtime.Composer"),
        int.class, int.class);
    // OOS filters out the AOSP status bar chips on Fluid devices. The live alert
    // adapter still receives the original timer, including its toolbar action.
    var ctor = runtime.type(LIVE + "LiveAlertChipModel$ScreenRecordChipModel").getDeclaredConstructor(
        runtime.type(LIVE + "OplusLiveAlertViewModel$OplusChipType"), model);
    runtime.module.hook(ctor).setId("native-panels:record-chip")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object result = c.proceed();
          Object value = c.getArg(1);
          runtime.main.post(() -> update(value));
          return result;
        });
    status = "ready";
  }

  void installTimerAlert() throws ReflectiveOperationException {
    Class<?> model = runtime.type(CHIPS + "model.OngoingActivityChipModel");
    Object inactive = runtime.type(model.getName() + "$Inactive").getConstructor(int.class).newInstance(1);
    Class<?> alert = runtime.type(LIVE + "LiveAlertChipModel$LiveAlertSbnChipModel");
    Method mode = alert.getDeclaredMethod("getMode");
    Method sbn = Reflect.optionalMethod(alert, "getSbn");
    // The adapter reads the mode immediately before sending or cancelling its
    // private alert. Only suppress it when the fallback chip is already visible.
    runtime.module.hook(mode).setId("native-panels:record-timer-alert")
        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(c -> {
          Object value = c.proceed();
          if (Looper.myLooper() != runtime.main.getLooper()) return value;
          if (cloud.ready() && sbn != null && active != null && active.isInstance(value)
              && sbn.invoke(c.getThisObject()) instanceof StatusBarNotification notification
              && acceptCloud(value, notification)) return value;
          if (chipHost.replacesAlert(value) && !runtime.locked()) return inactive;
          return value;
        });
    try {
      runtime.module.deoptimize(runtime.type(LIVE + "OplusLiveAlertAdapter$bind$1$1$1$1")
          .getDeclaredMethod("emit", Object.class, runtime.type("kotlin.coroutines.Continuation")));
    } catch (ReflectiveOperationException ignored) {
      // The name of this Kotlin collector varies between builds.
    }
  }

  private boolean acceptCloud(Object value, StatusBarNotification sbn) throws Throwable {
    if (!RecordingCloud.recordingAlert(sbn) || !"ScreenRecord".equals(Reflect.call(value, "getKey"))) return false;
    Object body = content.invoke(value);
    boolean timer = recordingTimer.isInstance(body);
    String owner = null;
    long remaining = 0;
    if (timer) {
      Object card = Reflect.call(value, "getChipCardModel");
      if (card == null) return false;
      owner = (String)Reflect.call(card, "getPackageName");
      if (!canStyleTimer(owner) || !hasToolbar(value)) return false;
    } else {
      if (!countdown.isInstance(body) || icon.invoke(value) != null) return false;
      remaining = (Long)seconds.invoke(body);
      if (remaining <= 0) return false;
    }
    if (!cloud.prepare(sbn.getNotification(), remaining, savedIcon)) return false;
    cloudModel = value;
    // A provisional timer is display-only until the recorder confirms its host.
    cloudTimerKey = Protocol.TARGET.equals(owner) ? sbn.getKey() : null;
    if (timer) timerStatus = "fluid"; else status = "fluid";
    cancelPending();
    chipHost.clear();
    return true;
  }

  boolean openFromCloud(Object event) {
    try {
      Object value = latestTimer;
      if (value == null || value != cloudModel || !RecordingCloud.tapped(event, cloudTimerKey) || runtime.locked()
          || !hasToolbar(value) || NativeRecording.state(runtime.provider("screenRecordingServiceInteractorProvider"),
              true) != NativeRecording.State.RECORDING) return false;
      // The small-screen ExpandAction ignores its Expandable argument. SystemUI
      // still owns the keyguard check and the actual recording toolbar.
      Object callback = Reflect.call(Reflect.call(value, "getClickBehavior"), "getOnClick");
      Reflect.invoke(Reflect.method(callback.getClass(), "invoke", Object.class), callback, (Object)null);
      return true;
    } catch (Throwable unsupported) {
      timerStatus = Reflect.unwrap(unsupported).getClass().getSimpleName();
      return false;
    }
  }

  void cloudRemoved() {
    cloudModel = null;
    cloudTimerKey = null;
    if (latestTimer != null) update(latestTimer);
  }

  private void cancelPending() {
    if (pendingChip != null) runtime.main.removeCallbacks(fallback);
    pendingChip = null;
  }

  private boolean hasToolbar(Object value) throws Throwable {
    if (!"ScreenRecord".equals(Reflect.call(value, "getKey"))) return false;
    // The stock composable needs an IconViewStore for notification icons. The
    // recorder supplies its own resource and an ExpandAction from SystemUI.
    String model = CHIPS + "model.OngoingActivityChipModel$";
    if (!runtime.type(model + "ChipIcon$SingleColorIcon").isInstance(icon.invoke(value))) return false;
    Object action = Reflect.call(value, "getClickBehavior");
    if (!runtime.type(model + "ClickBehavior$ExpandAction").isInstance(action)
        || Reflect.call(action, "getOnClick") == null) return false;
    Object features = runtime.provider("screenCaptureRecordFeaturesInteractorProvider");
    return Boolean.TRUE.equals(Reflect.call(features, "isSmallScreenRecordingEnabled"));
  }

  private void update(Object value) {
    try {
      Object body = active.isInstance(value) ? content.invoke(value) : null;
      boolean wasRecording = recording;
      recording = recordingTimer.isInstance(body);
      if (wasRecording != recording && (recording || !active.isInstance(value)))
        runtime.combinedQs.expansion.recordingChanged(recording);
      cancelPending();
      latestTimer = null;
      if (cloudModel != value) {
        cloudModel = null;
        cloudTimerKey = null;
      }
      if (recording) {
        if (!hasToolbar(value)) { chipHost.clear(); timerStatus = "system"; return; }
        latestTimer = value;
      } else {
        timerStatus = "idle";
        if (!countdown.isInstance(body) || (Long)seconds.invoke(body) <= 0
            || icon.invoke(value) != null || runtime.locked()) { chipHost.clear(); return; }
      }
      if (cloud.ready()) {
        if (cloudModel == value) return;
        // Conversion to a live alert runs on a worker. Give it one chance to
        // hand off before mounting the old status bar chip on unsupported ROMs.
        pendingChip = value;
        runtime.main.postDelayed(fallback, 350);
        return;
      }
      showChip(value);
    } catch (Throwable unsupported) {
      chipError(unsupported);
    }
  }

  private void showChip(Object value) {
    try {
      View root = bar.get();
      if (root == null || !root.isAttachedToWindow()) {
        chipHost.clear();
        if (recording) timerStatus = "waiting";
        return;
      }
      int id = root.getResources().getIdentifier("ongoing_activity_chip_primary", "id", Protocol.TARGET);
      View slot = id == 0 ? null : root.findViewById(id);
      if (slot == null || !(slot.getParent() instanceof LinearLayout row)
          || !HomeStatusBattery.hasOwners(runtime, row)) {
        chipHost.clear();
        if (recording) timerStatus = "no slot"; else status = "no slot";
        return;
      }
      View host = chipHost.viewFor(row);
      if (chipHost.showing(value)) return;
      Class<?> viewType = runtime.type("androidx.compose.ui.platform.ComposeView");
      if (host == null) host = (View)viewType.getConstructor(Context.class).newInstance(row.getContext());
      Class<?> two = runtime.type("kotlin.jvm.functions.Function2");
      Object unit = runtime.type("kotlin.Unit").getField("INSTANCE").get(null);
      Object modifier = runtime.type("androidx.compose.ui.Modifier").getField("Companion").get(null);
      Object render = Proxy.newProxyInstance(runtime.loader, new Class<?>[]{two}, (p, method, args) ->
          switch (method.getName()) {
            case "invoke" -> {
              // Preserve the original clock, click handling, accessibility and keyguard checks.
              chip.invoke(null, value, null, modifier, args[0], 0, 0);
              yield unit;
            }
            case "equals" -> p == args[0];
            case "hashCode" -> System.identityHashCode(p);
            case "toString" -> "SystemUI recording chip";
            default -> throw new UnsupportedOperationException(method.getName());
          });
      viewType.getMethod("setContent", two).invoke(host, render);
      chipHost.show(row, slot, host, value, recording);
      if (recording) timerStatus = "native"; else status = "native";
    } catch (Throwable unsupported) {
      chipError(unsupported);
    }
  }

  private void chipError(Throwable unsupported) {
    chipHost.clear();
    String error = Reflect.unwrap(unsupported).getClass().getSimpleName();
    if (recording) timerStatus = error; else status = error;
  }

  String report() { return "Recording: countdown=" + status + " timer=" + timerStatus + " savedIcons=" + replaced
      + " restoredControls=" + carried + " mergedAlerts=" + merged + " pair=" + alertState + cloud.report(); }
}
