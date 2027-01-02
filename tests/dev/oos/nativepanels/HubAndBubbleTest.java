package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Process;
import java.util.List;
import java.util.Set;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class HubAndBubbleTest {
  @Test public void acceptOnlyLauncherBroadcastWithMatchingIdentity() {
    String launcher = CombinedQsSettings.LAUNCHER_PACKAGE;
    int uid = Process.myUid();
    assertTrue(AppBubbles.trusted(launcher, uid, uid));
    assertFalse(AppBubbles.trusted("other", uid, uid));
    assertFalse(AppBubbles.trusted(null, uid, uid));
    assertFalse(AppBubbles.trusted(launcher, uid + 1, uid));
    assertFalse(AppBubbles.trusted(launcher, -1, -1));
  }

  private enum Edit { STARTING, SHOWING }

  @Test public void onlyRestoreTheIncomingHubBlurAfterEditing() {
    assertTrue(LockscreenWidgets.returningToHub(1, true, Edit.SHOWING));
    assertFalse(LockscreenWidgets.returningToHub(0, true, Edit.SHOWING));
    assertFalse(LockscreenWidgets.returningToHub(1, true, Edit.STARTING));
    assertFalse(LockscreenWidgets.returningToHub(1, true, null));
    assertFalse(LockscreenWidgets.returningToHub(1, false, Edit.SHOWING));
  }

  @Test public void refreshOnlyRetriesLoadingPlaceholdersAndThrottlesPerPackage() {
    var context = RuntimeEnvironment.getApplication();
    var placeholder = new FrameLayout(context);
    var spinner = new android.widget.ProgressBar(context);
    var caption = new android.widget.TextView(context);
    caption.setText("読み込み中…");
    placeholder.addView(spinner);
    placeholder.addView(caption);
    assertTrue(HubWidgetRefresh.loading(placeholder));
    var content = new android.widget.ImageView(context);
    placeholder.addView(content);
    assertFalse(HubWidgetRefresh.loading(placeholder));
    content.setVisibility(View.GONE);
    assertTrue(HubWidgetRefresh.loading(placeholder));
    caption.setVisibility(View.GONE);
    var clock = new android.widget.TextClock(context);
    placeholder.addView(clock);
    assertFalse(HubWidgetRefresh.loading(placeholder));
    clock.setVisibility(View.GONE);
    spinner.setVisibility(View.GONE);
    assertFalse(HubWidgetRefresh.loading(placeholder));
    var refresh = new HubWidgetRefresh();
    assertTrue(refresh.allow("clock", 1));
    assertFalse(refresh.allow("clock", 3000));
    assertTrue(refresh.allow("weather", 3001));
    assertTrue(refresh.allow("clock", 30001));
  }

  @Test public void taskRequestsExpireAndNeverAcceptFutureTimestamps() {
    var request = new BubbleTasks.Request(53, "sample", null, 100);
    assertTrue(request.fresh(100));
    assertTrue(request.fresh(100 + AppBubbles.MAX_AGE));
    assertFalse(request.fresh(99));
    assertFalse(request.fresh(101 + AppBubbles.MAX_AGE));
    assertFalse(new BubbleTasks.Request(-1, "sample", null, 100).fresh(100));
    assertFalse(new BubbleTasks.Request(53, "sample", null, -1).fresh(100));
  }

  @Test public void bubbleHandoffRecognisesOplusWindowsAndPreviouslyConvertedTasks() {
    assertTrue(BubbleTasks.acceptsMode(false, 1, false, false));
    assertFalse(BubbleTasks.acceptsMode(false, 5, false, false));
    assertTrue(BubbleTasks.acceptsMode(true, 5, false, false));
    assertFalse(BubbleTasks.acceptsMode(true, 1, false, false));
    assertTrue(BubbleTasks.acceptsMode(true, 1, true, false));
    assertTrue(BubbleTasks.acceptsMode(true, 6, true, false));
    assertFalse(BubbleTasks.acceptsMode(true, 6, false, false));
    assertFalse(BubbleTasks.acceptsMode(true, 2, true, false));
    assertTrue(BubbleTasks.acceptsMode(false, 6, false, true));
    assertTrue(BubbleTasks.acceptsMode(true, 6, false, true));
  }

  @Test public void conversionOnlyUsesTheChangingOrForegroundTaskWithTheSameToken() {
    Object token = new Object();
    assertTrue(BubbleConversion.matches(3, token, token));
    assertTrue(BubbleConversion.matches(6, token, token));
    assertFalse(BubbleConversion.matches(6, token, new Object()));
    assertFalse(BubbleConversion.matches(4, token, token));
    assertFalse(BubbleConversion.matches(3, null, null));
  }

  @Test public void taskHandoffChecksLiveAppBeforeReusingOrConverting() {
    var recents = new BubbleTasks.Request(53, "sample", new android.graphics.Rect(10, 20, 60, 120), 100);
    var window = new BubbleTasks.Request(53, "sample", null, 100);
    var task = new android.app.ActivityManager.RunningTaskInfo();
    task.taskId = 53;
    task.baseActivity = new ComponentName("sample", "sample.Main");
    task.topActivity = new ComponentName("sample", "sample.Detail");
    assertTrue(BubbleTasks.matches(recents, task));
    assertTrue(BubbleTasks.matches(window, task));
    task.taskId = 54;
    assertFalse(BubbleTasks.matches(recents, task));
    task.taskId = 53;
    task.topActivity = new ComponentName("other", "other.Main");
    assertFalse(BubbleTasks.matches(window, task));
    task.topActivity = null;
    assertFalse(BubbleTasks.matches(recents, task));
  }

  @Test public void embeddedPickerIsAboveTheDialogBeforeItIsAttached() throws Exception {
    var surface = WidgetPickerSurface.inputSurface(RuntimeEnvironment.getApplication());
    assertFalse(surface.isAttachedToWindow());
    assertEquals(true, Reflect.method(android.view.SurfaceView.class, "isZOrderedOnTop").invoke(surface));
  }

  @Test public void pickerReplyCrossesTheProcessBoundaryAsAFrameworkClass() {
    var received = new java.util.concurrent.atomic.AtomicInteger();
    var callback = new android.os.ResultReceiver(null) {
      @Override protected void onReceiveResult(int code, android.os.Bundle result) {
        received.set(code);
      }
    };
    var channel = WidgetPickerSurface.channel(callback);
    assertEquals(android.os.ResultReceiver.class, channel.getClass());
    // Robolectric's send() shadow calls the wrapper locally and skips its parcelled binder.
    org.robolectric.shadow.api.Shadow.directlyOn(channel, android.os.ResultReceiver.class, "send",
        org.robolectric.util.ReflectionHelpers.ClassParameter.from(int.class, WidgetPickerSurface.CHOSEN),
        org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.os.Bundle.class, null));
    assertEquals(WidgetPickerSurface.CHOSEN, received.get());
  }

  @Test public void neverListProvidersThatOptOutOfTheLockScreen() {
    assertTrue(HubWidgetPicker.eligible(1, 3, ~8));
    assertTrue(HubWidgetPicker.eligible(2, 3, ~8));
    assertFalse(HubWidgetPicker.eligible(1 | 8, 3, ~8));
    assertFalse(HubWidgetPicker.eligible(4, 3, ~8));
    assertFalse(HubWidgetPicker.eligible(1, 2, ~8));
  }

  @Test public void exitingHubRestoresOnlyOurTransitionAndKeepsCurrentLockScreenAlpha() {
    var root = new FrameLayout(RuntimeEnvironment.getApplication());
    View sibling = new View(root.getContext()), hub = new View(root.getContext());
    root.addView(sibling);
    root.addView(hub);
    assertTrue(LockscreenWidgets.Layers.ancestor(root, hub));
    assertFalse(LockscreenWidgets.Layers.ancestor(sibling, hub));
    var layers = new LockscreenWidgets.Layers();
    sibling.setTransitionAlpha(.8f);
    layers.hide(sibling);
    assertEquals(0f, sibling.getTransitionAlpha(), 0f);
    sibling.setAlpha(.5f);
    layers.restore();
    assertEquals(.5f, sibling.getAlpha(), 0f);
    assertEquals(.8f, sibling.getTransitionAlpha(), 0f);
    layers.hide(sibling);
    sibling.setTransitionAlpha(.25f);
    layers.restore();
    assertEquals(.25f, sibling.getTransitionAlpha(), 0f);
  }

  @Test public void shellRequiresAnExplicitPackageEvenForAnActivityAlias() {
    var alias = new ComponentName("sample.weather", "sample.weather.Alias");
    assertNull(Intent.makeMainActivity(alias).getPackage());
    Intent launch = AppBubbles.launchIntent(alias);
    assertEquals(alias.getPackageName(), launch.getPackage());
    assertEquals(alias, launch.getComponent());
    assertEquals(Intent.ACTION_MAIN, launch.getAction());
    assertTrue(launch.hasCategory(Intent.CATEGORY_LAUNCHER));
    assertNull(launch.getData());
    assertNull(launch.getExtras());
  }

  @Test public void launcherShortcutsOfferOneRestartEvenWithAnExistingGrant() {
    var app = RuntimeEnvironment.getApplication();
    var launcher = List.of(LauncherIconRefresh.PACKAGE);
    var scope = new OptionalSettingsScope(app, CombinedQsSettings.LAUNCHER_ICONS,
        launcher, (allowed, result) -> fail("No automatic restart"), false);
    scope.bind(new OptionalSettingsScope.Backend() {
      public List<String> scope() { return launcher; }
      public void request(List<String> missing, OptionalSettingsScope.Result result) { fail(); }
    });
    String bubble = CombinedQsSettings.APP_BUBBLES, edit = CombinedQsSettings.WIDGET_EDIT;
    assertFalse(scope.needsRestart());
    assertFalse(CombinedQsSettings.enabled(app, edit));
    assertTrue(CombinedQsSettings.setEnabled(app, bubble, true));
    scope.launcherChanged(bubble, true);
    assertTrue(scope.needsRestart());
    scope.refresh();
    assertTrue(scope.needsRestart());
    assertTrue(CombinedQsSettings.setEnabled(app, edit, true));
    scope.launcherChanged(edit, true);
    assertTrue(CombinedQsSettings.setEnabled(app, bubble, false));
    scope.launcherChanged(bubble, false);
    assertTrue(scope.needsRestart());
    scope.appliedManually(Set.copyOf(launcher));
    scope.refresh();
    assertFalse(scope.needsRestart());
    assertTrue(CombinedQsSettings.setEnabled(app, bubble, true));
    scope.launcherChanged(bubble, true);
    assertTrue(scope.needsRestart());
    assertTrue(CombinedQsSettings.setEnabled(app, bubble, false));
    scope.launcherChanged(bubble, false);
    assertFalse(scope.needsRestart());
  }

  private static final class WidgetContainer extends FrameLayout {
    AppWidgetHostView current;
    WidgetContainer() { super(RuntimeEnvironment.getApplication()); }
    AppWidgetHostView curWidgetView() { return current; }
  }

  @Test public void editUsesTheCurrentWidgetEvenWhenOplusWrapsItForLongPress() throws Exception {
    var wrapper = new WidgetContainer();
    var widget = new AppWidgetHostView(wrapper.getContext());
    widget.setAppWidget(27, null);
    var preview = new AppWidgetHostView(wrapper.getContext());
    preview.setAppWidget(28, null);
    wrapper.addView(preview);
    wrapper.addView(widget);
    wrapper.current = widget;
    assertSame(widget, LauncherWidgetEdit.hostFor(widget, 27));
    assertSame(widget, LauncherWidgetEdit.hostFor(wrapper, 27));
    assertNull(LauncherWidgetEdit.hostFor(wrapper, 28));
    assertNull(LauncherWidgetEdit.hostFor(widget, 28));
    wrapper.current = preview;
    assertNull(LauncherWidgetEdit.hostFor(wrapper, 27));
    wrapper.removeView(preview);
    assertNull(LauncherWidgetEdit.hostFor(wrapper, 28));
  }

  @Test public void editCanUseTheBaseContainerTargetButDoesNotSearchArbitraryChildren() throws Exception {
    var container = new FrameLayout(RuntimeEnvironment.getApplication()) {
      public View getTargetView() { return getChildAt(0); }
    };
    var widget = new AppWidgetHostView(container.getContext());
    widget.setAppWidget(31, null);
    container.addView(widget);
    assertSame(widget, LauncherWidgetEdit.hostFor(container, 31));
    container.removeView(widget);
    var other = new FrameLayout(container.getContext());
    other.addView(widget);
    assertNull(LauncherWidgetEdit.hostFor(other, 31));
  }

  @Test public void onlyReconfigurableWidgetsGetAnEditAction() {
    AppWidgetProviderInfo info = new AppWidgetProviderInfo();
    assertFalse(LauncherWidgetEdit.reconfigurable(null));
    info.widgetFeatures = AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE;
    assertFalse(LauncherWidgetEdit.reconfigurable(info));
    info.configure = new ComponentName("weather", "weather.Configure");
    assertTrue(LauncherWidgetEdit.reconfigurable(info));
    info.widgetFeatures = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL;
    assertFalse(LauncherWidgetEdit.reconfigurable(info));
    info.widgetFeatures |= AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE;
    assertTrue(LauncherWidgetEdit.reconfigurable(info));
  }

  @Test public void pickerDistinguishesIdenticalNamesAndClearsRecycledThumbnails() {
    var context = RuntimeEnvironment.getApplication();
    var small = new AppWidgetProviderInfo();
    small.targetCellWidth = 4;
    small.targetCellHeight = 1;
    small.minHeight = 80;
    small.minWidth = 400;
    var tall = new AppWidgetProviderInfo();
    tall.targetCellWidth = 4;
    tall.targetCellHeight = 3;
    var row = new HubWidgetList.Row(context);
    row.bind(new HubWidgetList.Choice(small, "Weather", "Forecast"));
    assertEquals("Weather · 4 × 1", row.detail.getText());
    row.preview.setImageResource(android.R.drawable.ic_dialog_info);
    row.bind(new HubWidgetList.Choice(tall, "Weather", "Forecast"));
    assertEquals("Weather · 4 × 3", row.detail.getText());
    assertNull(row.preview.getDrawable());
    small.targetCellHeight = 0;
    assertEquals("200 × 40 dp", HubWidgetList.size(small, 2f));
  }

  @Test public void initialSpanUsesProviderHeightAndActualGridIncludingSpacing() {
    var info = new AppWidgetProviderInfo();
    var grid = new HubWidgetSizing.Grid(3, 240, 16);
    info.targetCellHeight = 4; // Home screen cells are not Hub rows.
    info.minHeight = 360;
    assertEquals(1, grid.initialSpan(info, 2));
    info.minHeight = 992;
    assertEquals(2, grid.initialSpan(info, 2));
    info.minHeight++;
    assertEquals(3, grid.initialSpan(info, 2));
    info.minHeight = 10000;
    assertEquals(3, grid.initialSpan(info, 2));
    assertEquals(1, new HubWidgetSizing.Grid(1, 300, 12).initialSpan(info, 2));
    assertEquals(1, new HubWidgetSizing.Grid(3, 0, 0).initialSpan(info, 2));
    info.minHeight = 700;
    info.minResizeHeight = 220;
    info.maxResizeHeight = 800;
    info.resizeMode = AppWidgetProviderInfo.RESIZE_VERTICAL;
    assertEquals(1, grid.initialSpan(info, 2));
    info.minResizeHeight = 510;
    assertEquals(2, grid.initialSpan(info, 2));
  }

  @Test public void separateFingerprintWindowCanDetachWithoutRestoringTheHub() {
    try (var controller = org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible()) {
      var activity = controller.get();
      var host = activity.getWindow().getDecorView();
      org.robolectric.Shadows.shadowOf(host.getDisplay()).setState(android.view.Display.STATE_ON);
      var dialog = new android.app.Dialog(activity);
      var icon = new View(activity);
      icon.setTransitionAlpha(.75f);
      dialog.setContentView(icon);
      var layers = new LockscreenWidgets.Layers();
      org.robolectric.util.ReflectionHelpers.setField(layers, "host", host);
      var sibling = new View(activity);
      layers.hide(sibling);
      layers.trackFingerprint(icon);
      dialog.show();
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(50, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(icon.isAttachedToWindow());
      assertEquals(android.view.Display.STATE_ON, host.getDisplay().getState());
      assertNotSame(host, icon.getRootView());
      assertEquals(0f, icon.getTransitionAlpha(), 0f);
      dialog.dismiss();
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(50, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertFalse(icon.isAttachedToWindow());
      assertEquals(.75f, icon.getTransitionAlpha(), 0f);
      assertEquals(0f, sibling.getTransitionAlpha(), 0f);
      layers.restore();
      assertEquals(1f, sibling.getTransitionAlpha(), 0f);
    }
  }
}
