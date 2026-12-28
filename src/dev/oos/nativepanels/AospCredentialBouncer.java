package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.ContextThemeWrapper;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import org.xmlpull.v1.XmlPullParser;

/** Selects the ROM's original credential views and controllers; never handles credentials. */
final class AospCredentialBouncer {
  private static final String KEYGUARD = "com.android.keyguard.";
  private static final String EXTENSION = "com.oplus.keyguard.security.view.OplusKeyguardSecurityViewFlipperControllerExImpl";
  private static final String[] MODES = {"Pattern", "Password", "PIN"};
  private static final String[] LAYOUTS = {"keyguard_pattern_motion_layout", "keyguard_password_motion_layout", "keyguard_pin_motion_layout"};
  private static final String[] VIEWS = {"KeyguardPatternView", "KeyguardPasswordView", "KeyguardPINView"};
  private static final String[] CONTROLLERS = {"KeyguardPatternViewController", "KeyguardPasswordViewController", "KeyguardPinViewController"};
  private static final String FIXED_PIN_VIEW = "com.oplus.keyguard.security.view.OplusKeyguardFixedPinView";
  private static final String[][] FIXED_PIN_LAYOUTS = {
      {"kgd_security_pin_lockview_layout", "kgd_security_pin_view_layout"},
      {"kgd_security_pin_six_lockview_layout", "kgd_security_pin_six_view_layout"}};
  private final PanelRuntime runtime;
  private final AospCredentialLayout layout = new AospCredentialLayout();
  private final Set<Object> selectedModes = new HashSet<>();
  private final Map<Resources, Configuration> profiles = new WeakHashMap<>();
  private final Map<Object, Object> retractMonitors = java.util.Collections.synchronizedMap(new WeakHashMap<>());
  private int retractions;
  private final Set<Object> themedInflaters = java.util.Collections.synchronizedSet(
      java.util.Collections.newSetFromMap(new WeakHashMap<>()));
  private final Class<?>[] nativeViewTypes = new Class<?>[3];
  private final ThreadLocal<FixedPinInflation> fixedPinInflation = new ThreadLocal<>();
  private volatile Boolean enabled;
  private volatile boolean ready;
  private int selections, controllers, fixedInflations, layoutUpdates, windowDensity;
  private String lastMode = "none", problem = "";

  AospCredentialBouncer(PanelRuntime runtime) { this.runtime = runtime; }

  Boolean choice() { return enabled; }

  void updateChoice(boolean next) {
    enabled = next;
    // SystemUI calls reinflateViewFlipper on each show. Do not remove a visible
    // screen or change which controller belongs to an already queued inflation.
    if (next && !ready && runtime != null && runtime.module != null)
      runtime.module.installPart("aosp-credential-bouncer", this::install);
  }

  boolean available() { return ready && problem.isEmpty(); }

  boolean readRemoteChoice(XposedInterface framework) {
    if (enabled != null) return true;
    String key = CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER;
    Bundle choice = HostPreferences.snapshot(HostPreferences.open(framework), key);
    if (choice == null) return false;
    enabled = choice.getBoolean(key);
    return true;
  }

  void install() throws ReflectiveOperationException {
    if (!Boolean.TRUE.equals(enabled)) return;
    Class<?> extension = runtime.type(EXTENSION);
    Class<?> mode = runtime.type(KEYGUARD + "KeyguardSecurityModel$SecurityMode");
    Class<?> callback = runtime.type(KEYGUARD + "KeyguardSecurityCallback");
    Class<?> inflated = runtime.type(KEYGUARD + "KeyguardSecurityViewFlipperController$OnViewInflatedCallback");
    Class<?> view = runtime.type(KEYGUARD + "KeyguardInputView");
    Class<?> controller = runtime.type(KEYGUARD + "KeyguardInputViewController");
    Class<?> baseExtension = runtime.type(KEYGUARD + "OplusKeyguardSecurityViewFlipperControllerEx");
    Class<?> factory = runtime.type(KEYGUARD + "KeyguardInputViewController$Factory");
    if (!baseExtension.isAssignableFrom(extension) || !mode.isEnum()) throw new NoSuchMethodException("Credential extension profile changed");
    for (int i = 0; i < MODES.length; i++) {
      Object value = null;
      for (Object candidate : mode.getEnumConstants()) if (((Enum<?>) candidate).name().equals(MODES[i])) value = candidate;
      nativeViewTypes[i] = runtime.type(KEYGUARD + VIEWS[i]);
      if (!(value instanceof Enum<?> item) || item.ordinal() != i + 2
          || !view.isAssignableFrom(nativeViewTypes[i])
          || !controller.isAssignableFrom(runtime.type(KEYGUARD + CONTROLLERS[i])))
        throw new NoSuchMethodException("Native credential classes or modes changed");
    }
    Field context = extension.getDeclaredField("context");
    if (context.getType() != Context.class) throw new NoSuchFieldException("Credential context changed");
    context.setAccessible(true);
    Method select = extension.getDeclaredMethod("getOrAsyncInflateSecurityView", mode, callback, inflated);
    if (select.getReturnType() != boolean.class) throw new NoSuchMethodException("Credential inflater changed");
    Class<?>[] parameters = {view, runtime.type(KEYGUARD + "KeyguardUpdateMonitor"), mode,
        runtime.type("com.android.internal.widget.LockPatternUtils"), callback,
        android.view.inputmethod.InputMethodManager.class,
        runtime.type("com.android.systemui.util.concurrency.DelayableExecutor"), Resources.class,
        runtime.type("com.android.systemui.classifier.FalsingCollector"), runtime.type(KEYGUARD + "KeyguardViewController"),
        runtime.type(KEYGUARD + "EmergencyButtonController$Factory"), runtime.type(KEYGUARD + "KeyguardMessageAreaController$Factory"),
        factory, runtime.type("com.android.systemui.flags.FeatureFlags")};
    Method create = extension.getDeclaredMethod("createKeyguardInputViewController", parameters);
    Class<?> flipper = runtime.type(KEYGUARD + "KeyguardSecurityViewFlipperController");
    Method coreSelect = flipper.getDeclaredMethod("getSecurityView", mode, callback, inflated);
    Field base = baseExtension.getDeclaredField("base");
    if (base.getType() != flipper) throw new NoSuchFieldException("Credential flipper binding changed");
    base.setAccessible(true);
    Method getView = flipper.getDeclaredMethod("getView");
    if (!ViewGroup.class.isAssignableFrom(getView.getReturnType()))
      throw new NoSuchMethodException("Credential flipper view changed");
    Method syncInflate = LayoutInflater.class.getDeclaredMethod("inflate", int.class, ViewGroup.class, boolean.class);
    Class<?> asyncType = runtime.type("androidx.asynclayoutinflater.view.AsyncLayoutInflater");
    java.lang.reflect.Constructor<?> asyncConstructor = asyncType.getDeclaredConstructor(Context.class);
    Method makeAsync = extension.getDeclaredMethod("makeNewAsyncLayoutInflater");
    if (makeAsync.getReturnType() != asyncType) throw new NoSuchMethodException("Credential inflater constructor changed");
    Field asyncInflater = asyncType.getDeclaredField("mInflater");
    if (!LayoutInflater.class.isAssignableFrom(asyncInflater.getType()))
      throw new NoSuchFieldException("Credential async inflater changed");
    asyncInflater.setAccessible(true);
    Field coreInflater = flipper.getDeclaredField("mAsyncLayoutInflater");
    if (coreInflater.getType() != asyncType) throw new NoSuchFieldException("Core credential inflater changed");
    coreInflater.setAccessible(true);
    Method asyncInflate = asyncType.getDeclaredMethod(
        "inflate", int.class, ViewGroup.class,
        runtime.type("androidx.asynclayoutinflater.view.AsyncLayoutInflater$OnInflateFinishedListener"));
    Method coreCreate = factory.getDeclaredMethod("create", view, mode, callback, baseExtension);
    Method updateConstraints = view.getDeclaredMethod("updateConstraints", boolean.class);
    if (create.getReturnType() != controller || coreCreate.getReturnType() != controller
        || coreSelect.getReturnType() != void.class) throw new NoSuchMethodException("Credential factory changed");
    AospBouncerSurface surface = new AospBouncerSurface(runtime);
    Field retractMonitor = installRetraction(controller, factory, parameters[1]);
    // Install the factory guard first. Until a verified native selection, it is inert.
    runtime.module.hook(create).setId("native-panels:credential-native-controller")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object input = chain.getArg(0), securityMode = chain.getArg(2);
          int index = modeIndex(securityMode);
          if (input != null && index >= 0 && input.getClass() == nativeViewTypes[index]
              && ownsNativeView(securityMode, input.getClass().getName())) {
            controllers++;
            // The core factory then creates its retained AOSP controller with the
            // original security mode, callback, user, lockout and emergency dependencies.
            return null;
          }
          return chain.proceed();
        });
    runtime.module.hook(coreCreate).setId("native-panels:credential-native-constraints")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed(), input = chain.getArg(0), securityMode = chain.getArg(1);
          // Fixed PINs retain the OEM callback, which omits the core callback's
          // final native layout update. Restore it after the factory initializes
          // the PIN view's MotionLayout fields, keeping square keys and native bounds.
          int index = modeIndex(securityMode);
          if (result != null && index >= 0 && input instanceof android.view.View screen
              && screen.getClass() == nativeViewTypes[index] && ownsNativeView(securityMode, screen.getClass().getName())) {
            if (retractMonitor != null && result.getClass().getName().equals(KEYGUARD + CONTROLLERS[index]))
              retractMonitors.put(result, retractMonitor.get(chain.getThisObject()));
            Resources resources = screen.getResources();
            int split = resources.getIdentifier("update_bouncer_constraints", "bool", Protocol.TARGET);
            boolean landscape = resources.getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            try {
              if (fixedPinIndex(securityMode) >= 0)
                updateConstraints.invoke(input, landscape && split != 0 && resources.getBoolean(split));
              if (index != 1) layout.attach(screen, index == 0);
              surface.attach(screen);
              layoutUpdates++;
            } catch (ReflectiveOperationException | RuntimeException unavailable) { problem = "native constraints unavailable"; }
          }
          return result;
        });
    // Oplus fixed-length PIN modes have no layout in the core flipper's switch.
    // Keep their original mode, pending callbacks and cache, changing only the
    // verified layout request while that exact extension call is on this thread.
    runtime.module.hook(syncInflate).setId("native-panels:credential-fixed-pin-sync")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (fixedPinInflation.get() == null) return chain.proceed();
          int original = (Integer) chain.getArg(0), replacement = fixedPinLayout(original, chain.getArg(1));
          if (original == replacement) return chain.proceed();
          try {
            LayoutInflater source = (LayoutInflater) chain.getThisObject();
            LayoutInflater themed = source.cloneInContext(nativeContext(source.getContext(), (ViewGroup) chain.getArg(1)));
            return chain.proceedWith(themed, new Object[]{replacement, chain.getArg(1), chain.getArg(2)});
          }
          catch (Throwable failure) {
            recordInflationFailure(failure);
            return chain.proceed();
          }
        });
    runtime.module.hook(asyncInflate).setId("native-panels:credential-fixed-pin-async")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (fixedPinInflation.get() == null) return chain.proceed();
          int original = (Integer) chain.getArg(0), replacement = fixedPinLayout(original, chain.getArg(1));
          if (original == replacement) return chain.proceed();
          try {
            LayoutInflater source = (LayoutInflater) asyncInflater.get(chain.getThisObject());
            Object themed = asyncConstructor.newInstance(nativeContext(source.getContext(), (ViewGroup) chain.getArg(1)));
            return chain.proceedWith(themed, new Object[]{replacement, chain.getArg(1), chain.getArg(2)});
          } catch (Throwable failure) {
            recordInflationFailure(failure);
            return chain.proceed();
          }
        });
    // The core flipper also serves SIM and vendor screens. Let only this request
    // enqueue work on our themed inflater and leave the shared one intact.
    runtime.module.hook(coreSelect).setId("native-panels:credential-inflater-scope")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object modeValue = chain.getArg(0);
          if (!ready || modeIndex(modeValue) < 0 || fixedPinIndex(modeValue) >= 0) return chain.proceed();
          Object owner = chain.getThisObject(), previous = coreInflater.get(owner);
          try {
            return chain.proceed();
          } finally {
            Object after = coreInflater.get(owner);
            if (after != previous && themedInflaters.contains(after)) coreInflater.set(owner, previous);
          }
        });
    runtime.module.hook(select).setId("native-panels:credential-native-inflate")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (!ready || !Boolean.TRUE.equals(enabled)) return chain.proceed();
          if (fixedPinIndex(chain.getArg(0)) >= 0) {
            Context host;
            Object parent;
            try {
              host = (Context) context.get(chain.getThisObject());
              Object bound = base.get(chain.getThisObject());
              parent = bound == null ? null : getView.invoke(bound);
            } catch (ReflectiveOperationException | RuntimeException unavailable) {
              problem = unavailable.getClass().getSimpleName();
              return chain.proceed();
            }
            return withFixedPin(host, chain.getArg(0), parent, chain::proceed);
          }
          boolean nativeSelection = false;
          try {
            nativeSelection = selectNative((Context) context.get(chain.getThisObject()), chain.getArg(0));
            if (nativeSelection) {
              Object bound = base.get(chain.getThisObject());
              Object current = coreInflater.get(bound);
              if (current == null) current = makeAsync.invoke(chain.getThisObject());
              if (!themedInflaters.contains(current)) {
                LayoutInflater source = (LayoutInflater) asyncInflater.get(current);
                Object themed = asyncConstructor.newInstance(nativeContext(source.getContext(), (ViewGroup) getView.invoke(bound)));
                themedInflaters.add(themed);
                coreInflater.set(bound, themed);
              }
            }
          }
          catch (ReflectiveOperationException | RuntimeException unavailable) {
            nativeSelection = false;
            problem = unavailable.getClass().getSimpleName();
          }
          // false resumes the original async inflater, cache and callback path.
          return nativeSelection ? false : chain.proceed();
        });
    runtime.module.deoptimize(coreSelect);
    runtime.module.deoptimize(coreCreate);
    runtime.module.deoptimize(select);
    ready = true;
  }

  synchronized boolean selectNative(Context context, Object mode) {
    int index = modeIndex(mode);
    if (index < 0 || fixedPinIndex(mode) >= 0 || !readEnabled(context)
        || !nativeLayouts(context.getResources())) return false;
    selectedModes.add(mode);
    selections++;
    lastMode = MODES[index];
    return true;
  }

  synchronized boolean ownsNativeView(Object mode, String className) {
    int index = modeIndex(mode);
    return index >= 0 && selectedModes.contains(mode) && (KEYGUARD + VIEWS[index]).equals(className);
  }

  static int modeIndex(Object mode) {
    if (!(mode instanceof Enum<?> value)) return -1;
    Object[] constants = value.getDeclaringClass().getEnumConstants();
    if (constants.length < 5) return -1;
    for (int i = 0; i < MODES.length; i++)
      if (!MODES[i].equals(((Enum<?>) constants[i + 2]).name())) return -1;
    for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(value.name()) && value.ordinal() == i + 2) return i;
    return fixedPinIndex(mode) >= 0 ? 2 : -1;
  }

  static int fixedPinIndex(Object mode) {
    if (!(mode instanceof Enum<?> value)) return -1;
    Object[] constants = value.getDeclaringClass().getEnumConstants();
    if (constants.length < 9 || !"Pattern".equals(((Enum<?>) constants[2]).name())
        || !"Password".equals(((Enum<?>) constants[3]).name())
        || !"PIN".equals(((Enum<?>) constants[4]).name())
        || !"SimPin".equals(((Enum<?>) constants[5]).name())
        || !"SimPuk".equals(((Enum<?>) constants[6]).name())
        || !"PINFour".equals(((Enum<?>) constants[7]).name())
        || !"PINSix".equals(((Enum<?>) constants[8]).name())) return -1;
    return value.ordinal() == 7 ? 0 : value.ordinal() == 8 ? 1 : -1;
  }

  @FunctionalInterface interface OriginalInflation { Object proceed() throws Throwable; }

  Object withFixedPin(Context context, Object mode, Object parent, OriginalInflation original) throws Throwable {
    FixedPinInflation scope = prepareFixedPin(context, mode, parent);
    if (scope == null) return original.proceed();
    FixedPinInflation previous = fixedPinInflation.get();
    fixedPinInflation.set(scope);
    try { return original.proceed(); }
    finally {
      if (previous == null) fixedPinInflation.remove();
      else fixedPinInflation.set(previous);
    }
  }

  private synchronized FixedPinInflation prepareFixedPin(Context context, Object mode, Object parent) {
    int fixed = fixedPinIndex(mode);
    if (fixed < 0 || parent == null || !readEnabled(context) || !nativeLayouts(context.getResources())) return null;
    Resources resources = context.getResources();
    int[] originalLayouts = new int[2];
    for (int i = 0; i < originalLayouts.length; i++) {
      originalLayouts[i] = resources.getIdentifier(FIXED_PIN_LAYOUTS[fixed][i], "layout", Protocol.TARGET);
      if (originalLayouts[i] == 0 || !layoutRoot(resources, originalLayouts[i], FIXED_PIN_VIEW)) {
        problem = "fixed PIN layout profile changed: " + ((Enum<?>) mode).name();
        return null;
      }
    }
    int nativeLayout = resources.getIdentifier(LAYOUTS[2], "layout", Protocol.TARGET);
    return new FixedPinInflation(mode, parent, originalLayouts, nativeLayout);
  }

  int fixedPinLayout(int requested, Object parent) {
    FixedPinInflation scope = fixedPinInflation.get();
    if (scope == null || scope.parent != parent
        || (requested != scope.originalLayouts[0] && requested != scope.originalLayouts[1])) return requested;
    synchronized (this) {
      if (!scope.selected) {
        selectedModes.add(scope.mode);
        selections++;
        lastMode = ((Enum<?>) scope.mode).name();
        scope.selected = true;
      }
      fixedInflations++;
    }
    return scope.nativeLayout;
  }

  private static final class FixedPinInflation {
    final Object mode, parent;
    final int[] originalLayouts;
    final int nativeLayout;
    boolean selected;
    FixedPinInflation(Object mode, Object parent, int[] originalLayouts, int nativeLayout) {
      this.mode = mode; this.parent = parent; this.originalLayouts = originalLayouts; this.nativeLayout = nativeLayout;
    }
  }

  private synchronized void recordInflationFailure(Throwable failure) {
    Throwable cause = failure;
    for (int i = 0; i < 8 && cause.getCause() != null && cause.getCause() != cause; i++) cause = cause.getCause();
    problem = "native inflation failed: " + cause.getClass().getSimpleName();
  }

  private synchronized Context nativeContext(Context source, ViewGroup parent) {
    // The OEM wrapper forces the physical initial density. AOSP dimensions must
    // follow the live window's display/font settings instead, without scaling views.
    Context configured = source.createConfigurationContext(windowConfiguration(parent.getResources()));
    Resources resources = configured.getResources();
    windowDensity = resources.getConfiguration().densityDpi;
    int theme = resources.getIdentifier("Theme.SystemUI", "style", Protocol.TARGET);
    if (theme == 0 || !nativeLayouts(resources)) throw new Resources.NotFoundException("Native credential theme unavailable");
    Context themed = new ContextThemeWrapper(configured, theme);
    // The configuration wrapper loses the application's base theme. Native
    // numpad styles still reference this retained COUI token.
    int secondary = resources.getIdentifier("couiColorSecondary", "attr", Protocol.TARGET);
    android.util.TypedValue value = new android.util.TypedValue();
    if (secondary == 0 || !themed.getTheme().resolveAttribute(secondary, value, true)
        || value.type == android.util.TypedValue.TYPE_ATTRIBUTE)
      throw new Resources.NotFoundException("Native credential theme profile changed");
    return themed;
  }

  static Configuration windowConfiguration(Resources window) {
    return new Configuration(window.getConfiguration());
  }

  boolean readEnabled(Context context) {
    if (enabled != null) return enabled;
    try {
      String key = CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER;
      Bundle result = context.getContentResolver().call(CombinedQsSettings.URI, key, null, null);
      // Retry a missing provider. Subsequent changes arrive over the module command channel.
      if (result != null && result.containsKey(key)) enabled = result.getBoolean(key, false);
    } catch (RuntimeException unavailable) { problem = "settings unavailable"; }
    return Boolean.TRUE.equals(enabled);
  }

  private boolean nativeLayouts(Resources resources) {
    Configuration verified = profiles.get(resources);
    if (verified != null && problem.isEmpty() && verified.equals(resources.getConfiguration())) return true;
    for (int i = 0; i < LAYOUTS.length; i++) {
      int id = resources.getIdentifier(LAYOUTS[i], "layout", Protocol.TARGET);
      if (id == 0) { problem = "native layout unavailable: " + MODES[i]; return false; }
      if (!layoutRoot(resources, id, KEYGUARD + VIEWS[i])) {
        problem = "native layout profile changed: " + MODES[i]; return false;
      }
    }
    profiles.put(resources, new Configuration(resources.getConfiguration()));
    problem = "";
    return true;
  }

  private static boolean layoutRoot(Resources resources, int id, String expected) {
    try (XmlResourceParser parser = resources.getXml(id)) {
      int event;
      do { event = parser.next(); } while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT);
      String root = parser.getName();
      if ("view".equals(root)) root = parser.getAttributeValue(null, "class");
      return expected.equals(root);
    } catch (Exception unavailable) { return false; }
  }

  // On OOS the back gesture and key both wait for the retract callback. The
  // retained AOSP base method is empty. Only complete it for our own screens,
  // even if the setting has changed since this controller was created.
  private Field installRetraction(Class<?> controller, Class<?> factory, Class<?> monitor) {
    try {
      Field field = Reflect.field(factory, "mKeyguardUpdateMonitor");
      Method retract = controller.getDeclaredMethod("startBouncerRetractAnimation", Runnable.class);
      Method setShown = monitor.getDeclaredMethod("setBouncerRetractShown", boolean.class);
      if (field.getType() != monitor || retract.getReturnType() != void.class
          || setShown.getReturnType() != void.class) return null;
      runtime.module.hook(retract).setId("native-panels:credential-retract")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object owner = retractMonitors.get(chain.getThisObject());
            if (owner == null) return chain.proceed();
            finishRetraction(owner, setShown, (Runnable) chain.getArg(0));
            retractions++;
            return null;
          });
      try {
        // The empty base implementation may have been inlined in the flipper callback.
        runtime.module.deoptimize(runtime.type(KEYGUARD + "KeyguardSecurityContainerController$$ExternalSyntheticLambda13")
            .getDeclaredMethod("onViewInflated", controller));
      } catch (ReflectiveOperationException | RuntimeException otherBuild) { /* R8 numbering varies. */ }
      return field;
    } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
  }

  static void finishRetraction(Object monitor, Method setShown, Runnable finish) {
    // Same order as OplusKsBaseSwitchable's animation end listener. SystemUI
    // supplies the callback that hides the input screen and keeps the device locked.
    try { setShown.invoke(monitor, false); }
    catch (ReflectiveOperationException | RuntimeException ignored) { }
    if (finish != null) finish.run();
  }

  synchronized String report() {
    return "ready=" + ready + " enabled=" + enabled + " selections=" + selections
        + " controllers=" + controllers + " fixedInflations=" + fixedInflations
        + " layouts=" + layoutUpdates + " density=" + windowDensity + " retractions=" + retractions
        + " mode=" + lastMode + " error=" + (problem.isEmpty() ? "none" : problem) + "\n" + layout.report();
  }
}
