package dev.oos.nativepanels;

import android.service.quicksettings.Tile;
import android.util.Log;

/** OOS 17.0.2 still provides AOSP's screenRecordTileUserActionInteractor in the SystemUI graph.
 * Use its own confirmation UI, current-user checks and stop paths. Never initiate a recording here. */
final class NativeRecording {
  private static final String MODEL = "com.android.systemui.screencapture.common.shared.model.";
  private static final String STATUS = "com.android.systemui.screenrecord.shared.model.ScreenRecordingStatus$";
  private static final int STOP_QS_TILE = 5;

  static String tileLabel(android.content.Context systemUi) {
    if (systemUi == null) return "";
    var resources = systemUi.getResources();
    int id = resources.getIdentifier("quick_settings_screen_record_label", "string", Protocol.TARGET);
    try { return id == 0 ? "" : resources.getString(id); }
    catch (android.content.res.Resources.NotFoundException unavailable) { return ""; }
  }

  static int command(PanelRuntime runtime, boolean click) {
    try {
      if (runtime.graph == null || (click && runtime.locked())) return Tile.STATE_UNAVAILABLE;
      boolean toolbar = (Boolean) Reflect.call(runtime.provider("screenCaptureRecordFeaturesInteractorProvider"),
          "getShouldShowNewRecordingToolbar");
      Object controller = runtime.provider(toolbar ? "screenRecordingServiceInteractorProvider"
          : "provideScreenRecordUxControllerProvider");
      State state = state(controller, toolbar);
      if (click) {
        if (state == State.IDLE) {
          runtime.settingsLaunch.recordingPrompt(runtime.combinedQs.layout.active());
          show(runtime, toolbar);
        } else stop(controller, state, toolbar);
      }
      return state == State.IDLE ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE;
    } catch (Throwable unsupported) {
      if (click) runtime.settingsLaunch.recordingPrompt(false);
      if (click) runtime.module.log(Log.WARN, "OOSNativePanels", "Native recording unavailable", unsupported);
      return Tile.STATE_UNAVAILABLE;
    }
  }

  enum State { IDLE, STARTING, RECORDING }

  static State state(Object controller, boolean toolbar) throws Throwable {
    if (toolbar) {
      Object status = Reflect.call(Reflect.call(controller, "getStatus"), "getValue");
      return switch (status.getClass().getName()) {
        case STATUS + "Stopped" -> State.IDLE;
        case STATUS + "Starting" -> State.STARTING;
        case STATUS + "Started" -> State.RECORDING;
        default -> throw new IllegalStateException("Unsupported recording status");
      };
    }
    if ((boolean) Reflect.call(controller, "isStarting")) return State.STARTING;
    return (boolean) Reflect.call(controller, "isRecording") ? State.RECORDING : State.IDLE;
  }

  static void stop(Object controller, State state, boolean toolbar) throws Throwable {
    if (!toolbar && state == State.STARTING) Reflect.call(controller, "cancelCountdown$1");
    else if (state != State.IDLE)
      Reflect.invoke(Reflect.method(controller.getClass(), "stopRecording", int.class), controller, STOP_QS_TILE);
  }

  private static void show(PanelRuntime runtime, boolean toolbar) throws Throwable {
    Object interactor = Reflect.call(runtime.graph, "screenRecordTileUserActionInteractor");
    if (!toolbar) {
      int user = (Integer) Reflect.call(runtime.currentUser(), "getIdentifier");
      Reflect.invoke(Reflect.method(interactor.getClass(), "access$showPrompt", interactor.getClass(),
          runtime.type("com.android.systemui.animation.Expandable"), int.class), null, interactor, null, user);
      return;
    }
    Object starter = Reflect.get(interactor, "activityStarter");
    Object ui = Reflect.get(interactor, "screenCaptureUiInteractor");
    Class<?> params = runtime.type(MODEL + "ScreenCaptureUiParameters");
    Class<?> source = runtime.type(MODEL + "ScreenCaptureUiSource");
    Object record = runtime.type(params.getName() + "$Record")
        .getConstructor(runtime.type(params.getName() + "$Record$LargeScreenCaptureUiParameters"))
        .newInstance((Object) null);
    Object tile = source.getField("QUICK_SETTINGS_TILE").get(null);
    var show = Reflect.method(ui.getClass(), "show", params, source);
    Runnable afterCollapse = () -> {
      try {
        if (!runtime.locked()) Reflect.invoke(show, ui, record, tile);
      } catch (Throwable error) {
        runtime.module.log(Log.WARN, "OOSNativePanels", "Cannot open native recording toolbar", error);
      }
    };
    Reflect.invoke(Reflect.method(starter.getClass(), "executeRunnableDismissingKeyguard", Runnable.class,
        Runnable.class, boolean.class, boolean.class, boolean.class), starter, afterCollapse, null, true, true, false);
  }
}
