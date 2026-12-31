package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Application;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Parcel;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.view.HapticFeedbackConstants;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ChannelPanelTest {
  @Test public void peopleClassificationMatchesTheThreeSystemUiLayouts() {
    assertEquals("notification_2025_info", NotificationControls.kind(0).layout);
    assertEquals("notification_2025_partial_conversation_info", NotificationControls.kind(1).layout);
    assertEquals("notification_2025_conversation_info", NotificationControls.kind(2).layout);
    assertSame(NotificationControls.kind(2), NotificationControls.kind(3));
    assertNull(NotificationControls.kind(-1));
    assertNull(NotificationControls.kind(4));
  }

  @Test public void revealOriginBelongsToTheSameEntryAndCurrentRowBounds() {
    View row = new Row();
    row.layout(0, 0, 120, 70);
    Object entry = new Object();
    var press = new NotificationControls.Press(new java.lang.ref.WeakReference<>(entry), 90, 50);
    assertTrue(press.matches(entry, row));
    assertFalse(press.matches(new Object(), row));
    row.layout(0, 0, 120, 44);
    assertFalse(press.matches(entry, row));
    row.layout(0, 0, 120, 70);
    press.entry().clear();
    assertFalse(press.matches(entry, row));
  }

  static final class Guts {
    final Row row = new Row();
    final Object item = new Object();
    int calls;
    boolean openGuts(View source, int x, int y, Object selected) {
      assertSame(row, source);
      assertSame(item, selected);
      assertEquals(42, x);
      assertEquals(27, y);
      return ++calls == 1;
    }
  }

  @Test public void inlineRequestUsesTheSystemEntryPointOnceAndPreservesRefusal() throws Throwable {
    var manager = new Guts();
    Method open = Reflect.method(Guts.class, "openGuts", View.class, int.class, int.class, Object.class);
    var request = new NotificationControls.Request(manager, open, manager.item, 42, 27, "NotificationInfo");
    assertTrue(request.show(manager.row));
    assertFalse(request.show(manager.row));
    assertEquals(2, manager.calls);
  }

  @Test public void groupUsesTheCurrentExpandActionAndOneOplusLongPress() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.preferences.edit().putBoolean("channels", true).putBoolean(Protocol.OPLUS_HAPTICS, true).apply();
      Row row = new Row();
      android.provider.Settings.System.putInt(row.getContext().getContentResolver(),
          android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
      row.summary = true;
      row.entry = new Entry(false, android.os.Process.myUserHandle());
      int[] expansions = {0};
      row.mExpandClickListener = source -> {
        assertSame(row, source);
        expansions[0]++;
      };
      for (boolean enabled : new boolean[] {false, true}) {
        row.setHapticFeedbackEnabled(enabled);
        assertTrue(host.runtime.channels.tryShow(row));
        assertTrue(host.runtime.channels.report().contains("last=expand-group"));
      }
      assertEquals(2, expansions[0]);
      assertEquals(2, row.haptics);
      android.provider.Settings.System.putInt(row.getContext().getContentResolver(),
          android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 0);
      for (boolean oplus : new boolean[]{true, false}) {
        host.preferences.edit().putBoolean(Protocol.OPLUS_HAPTICS, oplus).apply();
        assertTrue(host.runtime.channels.tryShow(row));
        assertEquals(2, row.haptics);
      }
      assertEquals(4, expansions[0]);
      row.mExpandClickListener = null;
      assertFalse(host.runtime.channels.tryShow(row));
      assertEquals(2, row.haptics);
    }
  }

  @Test public void onlySuccessfulDirectOpensOnMutedRowsNeedFallbackFeedback() throws Throwable {
    try (var host = new TestSystemUiReceiver()) {
      for (boolean enabled : new boolean[] {false, true}) {
        var manager = new Guts();
        android.provider.Settings.System.putInt(manager.row.getContext().getContentResolver(),
            android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        manager.row.setHapticFeedbackEnabled(enabled);
        Method open = Reflect.method(Guts.class, "openGuts", View.class, int.class, int.class, Object.class);
        var request = new NotificationControls.Request(manager, open, manager.item, 42, 27, "NotificationInfo");
        assertTrue(host.runtime.channels.openInline(manager.row, request));
        assertEquals(enabled ? 0 : 1, manager.row.haptics);
        assertFalse(host.runtime.channels.openInline(manager.row, request));
        assertEquals(enabled ? 0 : 1, manager.row.haptics);
      }
    }
  }

  @Test public void incompleteSessionStillResolvesThePostedAction() throws Exception {
    var sessions = new ChannelOverlay(new PanelRuntime(null, getClass().getClassLoader()));
    assertEquals(ChannelPanel.popupAction(Menu.class, Row.class),
        ChannelPanel.route(sessions, Menu.class, Row.class));
    assertThrows(NoSuchMethodException.class, () -> ChannelPanel.route(sessions, Ambiguous.class, Row.class));
  }

  static class Menu {
    Object overlayMenuSession;
    static class $ExternalSyntheticLambda8 { Object invoke() { return this; } }
    static class $ExternalSyntheticLambda9 { Object invoke(int value) { return value; } }

    static Object $r8$lambda$changed(Row row, Menu menu, boolean show, $ExternalSyntheticLambda8 done) {
      return done.invoke();
    }
    static void $r8$lambda$other(Row row, Menu menu, boolean show, $ExternalSyntheticLambda9 invalid) {}
    static void tryShowPopupMenu(Row row, Menu menu, boolean show, $ExternalSyntheticLambda8 done) {}
    static void $r8$lambda$wrong(View row, Menu menu, boolean show, $ExternalSyntheticLambda8 done) {}
  }

  static class Reordered {
    static class $ExternalSyntheticLambda3 { Object invoke() { return this; } }
    static void tryShowPopupMenu$lambda$2(Reordered menu, $ExternalSyntheticLambda3 done,
        Row row, boolean show) {}
  }

  @Test public void readsEachCaptureFromItsOwnArgumentAfterReordering() throws Exception {
    var binding = ChannelPanel.popupAction(Reordered.class, Row.class);
    assertEquals(2, binding.row());
    assertEquals(3, binding.longPress());
    assertEquals(1, binding.completion());
  }

  static class Ambiguous {
    static class $ExternalSyntheticLambda0 { Object invoke() { return this; } }
    static void $r8$lambda$a(Row row, Ambiguous menu, boolean show, $ExternalSyntheticLambda0 done) {}
    static void $r8$lambda$b(Row row, Ambiguous menu, boolean show, $ExternalSyntheticLambda0 done) {}
  }

  @Test public void acceptsRenamedActionAndRenumberedCompletionOnly() throws Exception {
    var binding = ChannelPanel.popupAction(Menu.class, Row.class);
    Method action = binding.method();
    assertEquals(0, binding.row());
    assertEquals(2, binding.longPress());
    assertEquals(3, binding.completion());
    assertEquals("$r8$lambda$changed", action.getName());
    Menu.$ExternalSyntheticLambda8 completion = new Menu.$ExternalSyntheticLambda8();
    assertSame(completion, action.invoke(null, null, new Menu(), true, completion));
  }

  @Test public void neverGuessesBetweenUnknownOrAmbiguousPopupActions() {
    var missing = assertThrows(NoSuchMethodException.class, () -> ChannelPanel.popupAction(Menu.class, Object.class));
    assertTrue(missing.getMessage().contains("tryShowPopupMenu(Row,Menu,boolean,"));
    var ambiguous = assertThrows(NoSuchMethodException.class, () -> ChannelPanel.popupAction(Ambiguous.class, Row.class));
    assertTrue(ambiguous.getMessage().contains("$r8$lambda$a("));
    assertTrue(ambiguous.getMessage().contains("$r8$lambda$b("));
  }

  @Test public void missingEntrypointReportsTheInstallErrorAndPreservesPreviousChoice() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.preferences.edit().putBoolean("channels", true).apply();
      ChannelPanel panel = host.runtime.channels;
      panel.installFailed(new NoSuchMethodException("No compatible notification pop-up action"));
      assertTrue(panel.report().contains("hook=unavailable enabled=true presses=0"));
      assertTrue(panel.report().contains("NoSuchMethodException: No compatible notification pop-up action"));
      Intent set = new Intent().putExtra("command", "set").putExtra("feature", "channels");
      var reply = host.runtime.handleCommand(set.putExtra("enabled", true));
      assertEquals(Protocol.UNAVAILABLE, reply.code());
      assertFalse(reply.values().getBundle(Protocol.AVAILABLE).getBoolean("channels"));
      assertTrue(reply.values().getBoolean("channels"));
      assertEquals(1, host.runtime.handleCommand(set.putExtra("enabled", false)).code());
      assertFalse(host.preferences.getBoolean("channels", true));
    }
  }

  static class Row extends View {
    boolean mShowingPublic, summary, stale, mIsBundle;
    View.OnClickListener mExpandClickListener;
    Object entry;
    int entryReads, haptics;
    Row() { super(RuntimeEnvironment.getApplication()); }
    @Override public boolean performHapticFeedback(int effect, int flags) {
      assertEquals(HapticFeedbackConstants.LONG_PRESS, effect);
      assertEquals(HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING, flags);
      haptics++;
      return true;
    }
    @Override public boolean isAttachedToWindow() { return true; }
    boolean isSummaryWithChildren() { return summary; }
    Object getEntry() {
      entryReads++;
      if (stale) throw new IllegalStateException("stale notification");
      return entry;
    }
  }

  static final class Entry {
    final boolean mBlockable;
    final StatusBarNotification sbn;
    Entry(boolean blockable, UserHandle user) {
      mBlockable = blockable;
      Application app = RuntimeEnvironment.getApplication();
      sbn = new StatusBarNotification(app.getPackageName(), app.getPackageName(), 1, null,
          app.getApplicationInfo().uid, 0, 0, new Notification(), user, 0);
    }
    StatusBarNotification getSbn() { return sbn; }
    NotificationChannel getChannel() {
      return new NotificationChannel("test", "test", NotificationManager.IMPORTANCE_DEFAULT);
    }
  }

  @Test public void restrictedPostsReachInlineControlsButNeverTheStandaloneEditor() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.preferences.edit().putBoolean("channels", true).apply();
      var provider = new Object() {
        int requests;
        final Object mListContainer = null; // This ROM cannot open inline controls.
        Object get() { requests++; return this; }
      };
      host.runtime.graph = new Object() { final Object notificationGutsManagerProvider = provider; };
      ChannelPanel panel = host.runtime.channels;
      Row row = new Row();
      row.entry = new Entry(false, android.os.Process.myUserHandle());
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report(), panel.report().contains("last=restricted"));
      assertEquals(1, provider.requests);

      Parcel parcel = Parcel.obtain();
      parcel.writeInt(-1); // UserHandle.ALL
      parcel.setDataPosition(0);
      row.entry = new Entry(true, new UserHandle(parcel));
      parcel.recycle();
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report(), panel.report().contains("last=restricted"));
      assertEquals(2, provider.requests);

      row.entry = new Entry(false, UserHandle.getUserHandleForUid(1000000));
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report(), panel.report().contains("last=user mismatch"));
      assertEquals(2, provider.requests);
    }
  }

  @Test public void protectedRowsAndDisabledFeatureRemainWithOos() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      ChannelPanel panel = host.runtime.channels;
      Row row = new Row();
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=disabled"));
      host.preferences.edit().putBoolean("channels", true).apply();
      KeyguardManager keyguard = row.getContext().getSystemService(KeyguardManager.class);
      Shadows.shadowOf(keyguard).setKeyguardLocked(true);
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=locked"));
      Shadows.shadowOf(keyguard).setKeyguardLocked(false);
      row.mShowingPublic = true;
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=redacted"));
      assertEquals(0, row.entryReads);
      row.mShowingPublic = false;
      row.summary = true;
      row.entry = new Entry(true, android.os.Process.myUserHandle());
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=summary"));
      assertEquals(1, row.entryReads);
    }
  }

  @Test public void aTransientFailureFallsBackWithoutSwitchingOffLaterPresses() throws Exception {
    Application app = RuntimeEnvironment.getApplication();
    SharedPreferences prefs = app.getSharedPreferences("test-channels", Context.MODE_PRIVATE);
    prefs.edit().putBoolean("channels", true).apply();
    ModuleEntry module = new ModuleEntry();
    module.attachFramework((XposedInterface) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.class}, (proxy, method, args) -> {
          assertEquals("log", method.getName());
          return null;
        }), () -> {});
    PanelRuntime runtime = new PanelRuntime(module, getClass().getClassLoader());
    Reflect.field(PanelRuntime.class, "app").set(runtime, app);
    Reflect.field(PanelRuntime.class, "prefs").set(runtime, prefs);
    Row row = new Row();
    row.stale = true;
    assertFalse(runtime.channels.tryShow(row));
    assertTrue(runtime.channels.report().contains("fallback IllegalStateException"));
    assertTrue(prefs.getBoolean("channels", false));
    row.stale = false;
    assertFalse(runtime.channels.tryShow(row));
    assertTrue(runtime.channels.report().contains("last=missing entry"));
    assertEquals(2, row.entryReads);
  }
}
