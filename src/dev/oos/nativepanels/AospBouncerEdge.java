package dev.oos.nativepanels;

import android.view.Display;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Let OOS recognize its own edge gesture while our Back callback owns the input window. */
final class AospBouncerEdge {
  private static final String DETECTOR = "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector";
  private static final String CALLBACK = "com.android.systemui.navigationbar.gestural.EdgeBackGestureHandler$6";
  private static final long KEYGUARD = 0x40L, BOUNCER = 0x8L;
  private static final long OCCLUDED = 0x200L, DOZING = 0x200000L, DREAMING = 0x8000000L, GOING_AWAY = 0x80000000L;
  private static final long KEYGUARD_IMMERSIVE = 0x40000000000L;
  private Field displayId, flags;
  private WeakReference<Object> detector = new WeakReference<>(null);
  private WeakReference<View> owner = new WeakReference<>(null);
  private boolean installed, injected;
  private int updates, eligible, enabled;

  void install(PanelRuntime runtime) {
    try {
      Class<?> type = runtime.type(DETECTOR);
      Method update = type.getDeclaredMethod("updateSysUiFlags", long.class);
      if (update.getReturnType() != void.class) return;
      resolve(type);
      runtime.module.hook(update).setId("native-panels:credential-edge-back")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::update);
      installed = true;
      // This caller can inline the detector's one-field setter.
      runtime.module.deoptimize(runtime.type(CALLBACK).getDeclaredMethod("onSystemUiStateChanged", long.class, int.class));
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep normal window Back. */ }
  }

  void resolve(Class<?> type) throws ReflectiveOperationException {
    displayId = Reflect.field(type, "mDisplayId");
    flags = Reflect.field(type, "mSysUiFlags");
    if (displayId.getType() != int.class || flags.getType() != long.class)
      throw new NoSuchFieldException("Side gesture fields changed");
  }

  synchronized Object update(XposedInterface.Chain chain) throws Throwable {
    Object result = chain.proceed();
    Object target = chain.getThisObject();
    if (displayId.getInt(target) != Display.DEFAULT_DISPLAY) return result;
    updates++;
    // Each setter replaces the local copy. A bit supplied by OOS belongs to OOS.
    if (detector.get() != target) {
      restore();
      detector = new WeakReference<>(target);
    }
    injected = false;
    apply(target);
    return result;
  }

  synchronized void bind(View screen) {
    Display display = screen.getDisplay();
    if (display == null || display.getDisplayId() != Display.DEFAULT_DISPLAY) return;
    owner = new WeakReference<>(screen);
    // The shade state can arrive before the first layout, or vice versa.
    apply(detector.get());
  }

  synchronized void release(View screen) {
    if (owner.get() != screen) return;
    owner.clear();
    restore();
  }

  private void apply(Object target) {
    if (target == null || injected) return;
    try {
      long state = flags.getLong(target);
      if ((state & (KEYGUARD | BOUNCER)) != (KEYGUARD | BOUNCER)
          || (state & (OCCLUDED | DOZING | DREAMING | GOING_AWAY)) != 0) return;
      eligible++;
      if (owner.get() == null || (state & KEYGUARD_IMMERSIVE) != 0) return;
      // OOS ignores BOUNCER when testing KEYGUARD. Use its lock-screen detail
      // exception only in this detector, leaving shared SysUiState untouched.
      flags.setLong(target, state | KEYGUARD_IMMERSIVE);
      injected = true;
      enabled++;
    } catch (IllegalAccessException ignored) { /* Leave the detector unchanged. */ }
  }

  private void restore() {
    Object target = detector.get();
    if (injected && target != null) {
      try { flags.setLong(target, flags.getLong(target) & ~KEYGUARD_IMMERSIVE); }
      catch (IllegalAccessException ignored) { /* The next system update replaces the copy. */ }
    }
    injected = false;
  }

  synchronized String report() {
    return " backEdge=" + installed + "/" + updates + "/" + eligible + "/" + enabled;
  }
}
