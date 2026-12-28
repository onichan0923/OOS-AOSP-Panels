package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ProviderInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.util.Xml;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.io.StringReader;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.xmlpull.v1.XmlPullParser;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AospCredentialBouncerTest {
  enum Mode { Invalid, None, Pattern, Password, PIN, SimPin, SimPuk, LOCK_DEAD, SECURE_LOCK }
  enum DriftedMode { PIN, Password, Pattern }
  enum FixedMode { Invalid, None, Pattern, Password, PIN, SimPin, SimPuk, PINFour, PINSix, LOCK_DEAD, SECURE_LOCK }
  enum SwappedFixedMode { Invalid, None, Pattern, Password, PIN, SimPin, SimPuk, PINSix, PINFour }
  enum TruncatedFixedMode { Invalid, None, Pattern, Password, PIN, SimPin, SimPuk, PINFour }
  private static final String NATIVE_PIN_VIEW = "com.android.keyguard.KeyguardPINView";
  private Settings provider;
  private NativeResources resources;
  private Context context;

  static final class Monitor {
    boolean retracting = true;
    public void setBouncerRetractShown(boolean value) { retracting = value; }
  }

  @Test public void backClearsTheOosAnimationFlagBeforeCompletingExactlyOnce() throws Exception {
    Monitor monitor = new Monitor();
    Method setShown = Monitor.class.getDeclaredMethod("setBouncerRetractShown", boolean.class);
    AtomicInteger callbacks = new AtomicInteger();
    AospCredentialBouncer.finishRetraction(monitor, setShown, () -> {
      assertFalse(monitor.retracting);
      callbacks.incrementAndGet();
    });
    assertEquals(1, callbacks.get());
    monitor.retracting = true;
    AospCredentialBouncer.finishRetraction(monitor, setShown, null);
    assertFalse(monitor.retracting);
    assertEquals(1, callbacks.get());
  }

  @Before public void setup() {
    Context app = RuntimeEnvironment.getApplication();
    resources = new NativeResources(app.getResources());
    context = new ContextWrapper(app) {
      @Override public Resources getResources() { return resources; }
    };
    provider = new Settings();
    ProviderInfo info = new ProviderInfo(); info.authority = CombinedQsSettings.AUTHORITY;
    provider.attachInfo(app, info);
    ShadowContentResolver.registerProviderInternal(info.authority, provider);
  }

  @Test public void disabledFeatureKeepsTheOemPathAndDoesNotInflateAnything() {
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    assertFalse(bouncer.selectNative(context, Mode.PIN));
    assertFalse(bouncer.ownsNativeView(Mode.PIN, "com.android.keyguard.KeyguardPINView"));
    assertEquals(0, resources.opened);
    assertEquals(1, provider.calls);
  }

  @Test public void simNoneAndVendorSecurityModesAlwaysKeepTheirOwnControllers() {
    provider.enabled = true;
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    for (Object mode : new Object[]{null, "PIN", Mode.Invalid, Mode.None, Mode.SimPin, Mode.SimPuk,
        Mode.LOCK_DEAD, Mode.SECURE_LOCK, DriftedMode.PIN, DriftedMode.Password, DriftedMode.Pattern}) {
      assertFalse(String.valueOf(mode), bouncer.selectNative(context, mode));
      assertFalse(bouncer.ownsNativeView(mode, "com.android.keyguard.KeyguardPINView"));
    }
    assertEquals(0, provider.calls);
    assertEquals(0, resources.opened);
  }

  @Test public void onlySelectedModesAndTheirExactOriginalViewsReachTheNativeFactory() {
    provider.enabled = true;
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    String[] nativeViews = {"KeyguardPatternView", "KeyguardPasswordView", "KeyguardPINView"};
    Mode[] modes = {Mode.Pattern, Mode.Password, Mode.PIN};
    assertFalse(bouncer.ownsNativeView(Mode.PIN, "com.android.keyguard.KeyguardPINView"));
    for (int i = 0; i < modes.length; i++) {
      assertTrue(bouncer.selectNative(context, modes[i]));
      assertTrue(bouncer.ownsNativeView(modes[i], "com.android.keyguard." + nativeViews[i]));
      assertFalse(bouncer.ownsNativeView(modes[i], "com.oplus.keyguard.Oplus" + nativeViews[i]));
      assertFalse(bouncer.ownsNativeView(modes[i], "com.android.keyguard." + nativeViews[(i + 1) % 3]));
    }
    assertEquals(3, resources.opened);
    assertEquals(resources.opened, resources.closed);
    assertEquals(1, provider.calls);
  }

  @Test public void liveChoiceOnlyAffectsSubsequentScreensAndPreservesPendingControllers() {
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    bouncer.updateChoice(true);
    assertTrue(bouncer.selectNative(context, Mode.Pattern));
    bouncer.updateChoice(false);
    assertFalse(bouncer.selectNative(context, Mode.Pattern));
    assertTrue(bouncer.ownsNativeView(Mode.Pattern, "com.android.keyguard.KeyguardPatternView"));
    assertFalse(bouncer.ownsNativeView(Mode.Pattern, "com.oplus.keyguard.OplusKeyguardPatternView"));
    assertFalse(bouncer.selectNative(context, Mode.Password));
    bouncer.updateChoice(true);
    assertTrue(bouncer.selectNative(context, Mode.Password));
    assertFalse(bouncer.selectNative(context, Mode.SimPin));
    assertEquals(0, provider.calls);
  }

  @Test public void missingProviderIsRetriedAndAnExplicitChoiceSurvivesAsyncInflation() {
    provider.empty = true;
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    assertFalse(bouncer.selectNative(context, Mode.PIN));
    provider.empty = false; provider.enabled = true;
    assertTrue(bouncer.selectNative(context, Mode.PIN));
    // An APK replacement or settings change cannot send this in-flight native
    // view into an OEM factory with different emergency-button IDs.
    provider.enabled = false; provider.denied = true;
    assertTrue(bouncer.selectNative(context, Mode.Password));
    assertTrue(bouncer.ownsNativeView(Mode.PIN, "com.android.keyguard.KeyguardPINView"));
    assertEquals(2, provider.calls);
    assertFalse(new AospCredentialBouncer(null).selectNative(context, Mode.PIN));
  }

  @Test public void allNativeLayoutsMustBePresentAndConfigurationChangesAreRevalidated() {
    provider.enabled = true;
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    resources.missing = true;
    assertFalse(bouncer.selectNative(context, Mode.PIN));
    resources.missing = false;
    assertTrue(bouncer.selectNative(context, Mode.PIN));
    resources.configuration.orientation = Configuration.ORIENTATION_LANDSCAPE;
    resources.changedRoot = true;
    assertFalse(bouncer.selectNative(context, Mode.Password));
    resources.changedRoot = false;
    assertTrue(bouncer.selectNative(context, Mode.Password));
    assertEquals(resources.opened, resources.closed);
  }

  @Test public void deniedSettingsNeverSelectNativeUntilAValidSettingCanBeRead() {
    provider.denied = true;
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    assertFalse(bouncer.selectNative(context, Mode.PIN));
    assertEquals(0, resources.opened);
    provider.denied = false; provider.enabled = true;
    assertTrue(bouncer.selectNative(context, Mode.PIN));
  }

  @Test public void nativeInflaterUsesTheLiveWindowDensityAndPreservesItsConfiguration() throws Exception {
    Context app = RuntimeEnvironment.getApplication();
    Configuration physical = new Configuration(app.getResources().getConfiguration());
    physical.densityDpi = 560;
    physical.fontScale = 1f;
    physical.screenWidthDp = 411;
    Context oem = app.createConfigurationContext(physical);
    NativeInflationContext source = new NativeInflationContext(oem);
    Configuration live = new Configuration(physical);
    live.densityDpi = 476;
    live.fontScale = 1.2f;
    live.screenWidthDp = 484;
    live.screenHeightDp = 1088;
    live.smallestScreenWidthDp = 484;
    live.orientation = Configuration.ORIENTATION_PORTRAIT;
    live.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_YES;
    FrameLayout parent = new FrameLayout(app.createConfigurationContext(live));
    Configuration originalSource = new Configuration(source.getResources().getConfiguration());
    Configuration originalWindow = new Configuration(parent.getResources().getConfiguration());
    assertEquals(560, source.getResources().getDisplayMetrics().densityDpi);
    assertEquals(476, parent.getResources().getDisplayMetrics().densityDpi);

    Method nativeContext = AospCredentialBouncer.class.getDeclaredMethod("nativeContext", Context.class, ViewGroup.class);
    nativeContext.setAccessible(true);
    Context result = (Context) nativeContext.invoke(new AospCredentialBouncer(null), source, parent);

    assertEquals(1, source.configurationCalls);
    assertNotSame(parent.getResources().getConfiguration(), source.receivedConfiguration);
    assertEquals(originalWindow, source.receivedConfiguration);
    assertEquals(originalWindow, result.getResources().getConfiguration());
    assertEquals(476, result.getResources().getDisplayMetrics().densityDpi);
    assertEquals(1.2f, result.getResources().getConfiguration().fontScale, 0f);
    assertEquals(484, result.getResources().getConfiguration().screenWidthDp);
    assertEquals(originalSource, source.getResources().getConfiguration());
    assertEquals(560, source.getResources().getDisplayMetrics().densityDpi);
    assertEquals(originalWindow, parent.getResources().getConfiguration());
    assertEquals(1f, parent.getScaleX(), 0f);
    assertEquals(1f, parent.getScaleY(), 0f);
    assertEquals(3, source.configuredResources.opened);
    assertEquals(source.configuredResources.opened, source.configuredResources.closed);
    TypedValue token = new TypedValue();
    assertTrue(result.getTheme().resolveAttribute(android.R.attr.colorAccent, token, true));
    assertNotEquals(TypedValue.TYPE_ATTRIBUTE, token.type);
  }

  @Test public void fixedPinModesRequireBothExactNamesAndOrdinals() {
    assertEquals(0, AospCredentialBouncer.fixedPinIndex(FixedMode.PINFour));
    assertEquals(1, AospCredentialBouncer.fixedPinIndex(FixedMode.PINSix));
    assertEquals(2, AospCredentialBouncer.modeIndex(FixedMode.PINFour));
    assertEquals(2, AospCredentialBouncer.modeIndex(FixedMode.PINSix));
    for (Object mode : new Object[]{null, "PINFour", FixedMode.PIN, FixedMode.SimPin,
        FixedMode.SimPuk, FixedMode.LOCK_DEAD, FixedMode.SECURE_LOCK, Mode.LOCK_DEAD,
        Mode.SECURE_LOCK, SwappedFixedMode.PINFour, SwappedFixedMode.PINSix,
        TruncatedFixedMode.PINFour}) {
      assertEquals(String.valueOf(mode), -1, AospCredentialBouncer.fixedPinIndex(mode));
    }
    assertEquals(-1, AospCredentialBouncer.modeIndex(SwappedFixedMode.PINFour));
    assertEquals(-1, AospCredentialBouncer.modeIndex(SwappedFixedMode.PINSix));
    assertEquals(-1, AospCredentialBouncer.modeIndex(TruncatedFixedMode.PINFour));
  }

  @Test public void bothFixedPinModesReplaceOnlyTheirTwoLayoutsAndRetainTheOriginalCall() throws Throwable {
    provider.enabled = true;
    for (FixedMode mode : new FixedMode[]{FixedMode.PINFour, FixedMode.PINSix}) {
      AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
      Object parent = new Object(), result = new Object();
      int firstLayout = mode == FixedMode.PINFour ? 4 : 6;
      AtomicInteger originalCalls = new AtomicInteger(), callbackCalls = new AtomicInteger();
      Runnable callback = callbackCalls::incrementAndGet;
      Object[] originalArguments = {mode, callback};
      // Fixed modes must not fall into the core flipper's PIN-only layout switch.
      assertFalse(bouncer.selectNative(context, mode));
      assertSame(result, bouncer.withFixedPin(context, mode, parent, () -> {
        originalCalls.incrementAndGet();
        assertFalse(bouncer.ownsNativeView(mode, NATIVE_PIN_VIEW));
        assertEquals(3, bouncer.fixedPinLayout(firstLayout, parent));
        assertEquals(3, bouncer.fixedPinLayout(firstLayout + 1, parent));
        assertTrue(bouncer.ownsNativeView(mode, NATIVE_PIN_VIEW));
        assertFalse(bouncer.ownsNativeView(FixedMode.PIN, NATIVE_PIN_VIEW));
        assertFalse(bouncer.ownsNativeView(mode, "com.oplus.keyguard.security.view.OplusKeyguardFixedPinView"));
        assertSame(mode, originalArguments[0]);
        assertSame(callback, originalArguments[1]);
        ((Runnable) originalArguments[1]).run();
        return result;
      }));
      assertEquals(1, originalCalls.get());
      assertEquals(1, callbackCalls.get());
      assertEquals(firstLayout, bouncer.fixedPinLayout(firstLayout, parent));
      assertTrue(bouncer.report(), bouncer.report().contains("selections=1"));
      assertTrue(bouncer.report(), bouncer.report().contains("fixedInflations=2"));
      assertTrue(bouncer.report(), bouncer.report().contains("mode=" + mode.name()));
    }
    assertEquals(resources.opened, resources.closed);
  }

  @Test public void wrongParentOrUnrelatedLayoutNeverSelectsAFixedPinController() throws Throwable {
    provider.enabled = true;
    for (FixedMode mode : new FixedMode[]{FixedMode.PINFour, FixedMode.PINSix}) {
      AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
      Object parent = new Object() {
        @Override public boolean equals(Object other) { return true; }
        @Override public int hashCode() { return 1; }
      };
      Object equalButDifferentParent = new Object();
      int firstLayout = mode == FixedMode.PINFour ? 4 : 6;
      int unrelatedFixedLayout = mode == FixedMode.PINFour ? 6 : 4;
      bouncer.withFixedPin(context, mode, parent, () -> {
        assertEquals(firstLayout, bouncer.fixedPinLayout(firstLayout, equalButDifferentParent));
        assertEquals(firstLayout, bouncer.fixedPinLayout(firstLayout, null));
        for (int layout : new int[]{0, 3, unrelatedFixedLayout, unrelatedFixedLayout + 1, 999})
          assertEquals(layout, bouncer.fixedPinLayout(layout, parent));
        assertFalse(bouncer.ownsNativeView(mode, NATIVE_PIN_VIEW));
        return null;
      });
      assertFalse(bouncer.ownsNativeView(mode, NATIVE_PIN_VIEW));
      assertTrue(bouncer.report(), bouncer.report().contains("selections=0"));
      assertTrue(bouncer.report(), bouncer.report().contains("fixedInflations=0"));
    }
  }

  @Test public void disabledUnavailableOrUnboundFixedPinCallsKeepOriginalInflation() throws Throwable {
    assertFixedFallback(FixedMode.PINFour, new Object());
    assertFixedFallback(FixedMode.PINSix, new Object());
    assertEquals(0, resources.opened);
    provider.empty = true;
    assertFixedFallback(FixedMode.PINFour, new Object());
    provider.empty = false; provider.denied = true;
    assertFixedFallback(FixedMode.PINSix, new Object());
    provider.denied = false; provider.enabled = true;
    assertFixedFallback(FixedMode.PINFour, null);
    assertFixedFallback(FixedMode.PINSix, null);
    assertEquals(0, resources.opened);
  }

  @Test public void missingOrChangedFixedPinLayoutFallsBackForEitherDialVariant() throws Throwable {
    provider.enabled = true;
    for (int layout = 4; layout <= 7; layout++) {
      FixedMode mode = layout < 6 ? FixedMode.PINFour : FixedMode.PINSix;
      resources.missingId = layout;
      assertFixedFallback(mode, new Object());
      resources.missingId = 0;
      resources.wrongRootId = layout;
      assertFixedFallback(mode, new Object());
      resources.wrongRootId = 0;
    }
    resources.missingId = 3;
    assertFixedFallback(FixedMode.PINFour, new Object());
    resources.missingId = 0; resources.wrongRootId = 3;
    assertFixedFallback(FixedMode.PINSix, new Object());
    assertEquals(resources.opened, resources.closed);
  }

  @Test public void mismatchedFixedPinEnumNeverOpensAReplacementScope() throws Throwable {
    provider.enabled = true;
    for (Object mode : new Object[]{SwappedFixedMode.PINFour, SwappedFixedMode.PINSix,
        TruncatedFixedMode.PINFour, Mode.LOCK_DEAD, Mode.SECURE_LOCK}) {
      assertFixedFallback(mode, new Object());
    }
    assertEquals(0, provider.calls);
    assertEquals(0, resources.opened);
  }

  @Test public void fixedPinScopeIsThreadLocalAndRemovedAfterAnOriginalFailure() throws Throwable {
    provider.enabled = true;
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    Object parent = new Object();
    RuntimeException failure = new RuntimeException("original inflation failed");
    AtomicInteger otherThreadLayout = new AtomicInteger();
    AtomicReference<Throwable> otherThreadFailure = new AtomicReference<>();
    try {
      bouncer.withFixedPin(context, FixedMode.PINFour, parent, () -> {
        assertEquals(3, bouncer.fixedPinLayout(4, parent));
        Thread other = new Thread(() -> {
          try { otherThreadLayout.set(bouncer.fixedPinLayout(4, parent)); }
          catch (Throwable thrown) { otherThreadFailure.set(thrown); }
        });
        other.start(); other.join(5000);
        assertFalse("other thread must finish while the original scope remains active", other.isAlive());
        assertNull(otherThreadFailure.get());
        assertEquals(4, otherThreadLayout.get());
        throw failure;
      });
      fail("original failure must propagate");
    } catch (RuntimeException actual) { assertSame(failure, actual); }
    assertEquals(4, bouncer.fixedPinLayout(4, parent));
    assertEquals(5, bouncer.fixedPinLayout(5, parent));
    // Ownership is retained for a view already queued by the original async inflater.
    assertTrue(bouncer.ownsNativeView(FixedMode.PINFour, NATIVE_PIN_VIEW));
    assertFalse(bouncer.ownsNativeView(FixedMode.PINSix, NATIVE_PIN_VIEW));
  }

  @Test public void nestedFixedPinScopesRestoreTheOuterModeEvenWhenTheInnerCallFails() throws Throwable {
    provider.enabled = true;
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    Object parent = new Object();
    RuntimeException failure = new RuntimeException("nested inflation failed");
    bouncer.withFixedPin(context, FixedMode.PINFour, parent, () -> {
      assertEquals(3, bouncer.fixedPinLayout(4, parent));
      try {
        bouncer.withFixedPin(context, FixedMode.PINSix, parent, () -> {
          assertEquals(4, bouncer.fixedPinLayout(4, parent));
          assertEquals(3, bouncer.fixedPinLayout(6, parent));
          throw failure;
        });
        fail("nested failure must propagate");
      } catch (RuntimeException actual) { assertSame(failure, actual); }
      assertEquals(6, bouncer.fixedPinLayout(6, parent));
      assertEquals(3, bouncer.fixedPinLayout(5, parent));
      return null;
    });
    assertEquals(4, bouncer.fixedPinLayout(4, parent));
    assertEquals(6, bouncer.fixedPinLayout(6, parent));
  }

  private void assertFixedFallback(Object mode, Object parent) throws Throwable {
    AospCredentialBouncer bouncer = new AospCredentialBouncer(null);
    Object result = new Object();
    AtomicInteger calls = new AtomicInteger();
    assertSame(result, bouncer.withFixedPin(context, mode, parent, () -> {
      calls.incrementAndGet();
      for (int layout = 4; layout <= 7; layout++) assertEquals(layout, bouncer.fixedPinLayout(layout, parent));
      return result;
    }));
    assertEquals(1, calls.get());
    assertFalse(bouncer.ownsNativeView(mode, NATIVE_PIN_VIEW));
    assertTrue(bouncer.report(), bouncer.report().contains("selections=0"));
  }

  private static final class NativeInflationContext extends ContextWrapper {
    final NativeResources sourceResources;
    NativeResources configuredResources;
    Configuration receivedConfiguration;
    int configurationCalls;
    NativeInflationContext(Context base) {
      super(base);
      sourceResources = new NativeResources(base.getResources());
    }
    @Override public Resources getResources() { return sourceResources; }
    @Override public Context createConfigurationContext(Configuration configuration) {
      configurationCalls++;
      receivedConfiguration = configuration;
      Context configured = getBaseContext().createConfigurationContext(configuration);
      NativeResources nativeResources = new NativeResources(configured.getResources());
      configuredResources = nativeResources;
      return new ContextWrapper(configured) {
        @Override public Resources getResources() { return nativeResources; }
      };
    }
  }

  static final class NativeResources extends Resources {
    final Configuration configuration;
    boolean missing, changedRoot;
    int opened, closed, missingId, wrongRootId;
    NativeResources(Resources base) {
      super(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration());
      configuration = new Configuration(base.getConfiguration());
    }
    @Override public Configuration getConfiguration() { return configuration == null ? super.getConfiguration() : configuration; }
    @Override public int getIdentifier(String name, String type, String pkg) {
      if (!Protocol.TARGET.equals(pkg) || missing) return 0;
      if ("style".equals(type) && "Theme.SystemUI".equals(name)) return android.R.style.Theme_Material;
      if ("attr".equals(type) && "couiColorSecondary".equals(name)) return android.R.attr.colorAccent;
      if (!"layout".equals(type)) return 0;
      int id = switch (name) {
        case "keyguard_pattern_motion_layout" -> 1;
        case "keyguard_password_motion_layout" -> 2;
        case "keyguard_pin_motion_layout" -> 3;
        case "kgd_security_pin_lockview_layout" -> 4;
        case "kgd_security_pin_view_layout" -> 5;
        case "kgd_security_pin_six_lockview_layout" -> 6;
        case "kgd_security_pin_six_view_layout" -> 7;
        default -> 0;
      };
      return id == missingId ? 0 : id;
    }
    @Override public XmlResourceParser getXml(int id) {
      try {
        String root = switch (id) {
          case 1 -> "com.android.keyguard.KeyguardPatternView";
          case 2 -> "com.android.keyguard.KeyguardPasswordView";
          case 3 -> NATIVE_PIN_VIEW;
          case 4, 5, 6, 7 -> "com.oplus.keyguard.security.view.OplusKeyguardFixedPinView";
          default -> throw new NotFoundException();
        };
        if (changedRoot || id == wrongRootId) root = "changed." + root;
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader("<" + root + "/>"));
        opened++;
        return (XmlResourceParser) Proxy.newProxyInstance(XmlResourceParser.class.getClassLoader(),
            new Class<?>[]{XmlResourceParser.class}, (proxy, method, arguments) -> switch (method.getName()) {
              case "next" -> parser.next();
              case "getName" -> parser.getName();
              case "getAttributeValue" -> parser.getAttributeValue((String) arguments[0], (String) arguments[1]);
              case "close" -> { closed++; yield null; }
              default -> throw new UnsupportedOperationException(method.getName());
            });
      } catch (Exception failure) { throw new IllegalStateException(failure); }
    }
  }

  public static final class Settings extends ContentProvider {
    boolean enabled, empty, denied;
    int calls;
    @Override public boolean onCreate() { return true; }
    @Override public Bundle call(String method, String arg, Bundle extras) {
      assertEquals(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, method);
      assertNull(arg); assertNull(extras); calls++;
      if (denied) throw new SecurityException("unavailable");
      if (empty) return null;
      Bundle result = new Bundle(); result.putBoolean(method, enabled); return result;
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { throw new AssertionError(); }
    @Override public Uri insert(Uri uri, ContentValues v) { throw new AssertionError(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new AssertionError(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new AssertionError(); }
  }
}
