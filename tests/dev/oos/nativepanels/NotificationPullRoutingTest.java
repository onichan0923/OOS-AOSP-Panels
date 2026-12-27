package dev.oos.nativepanels;

import static dev.oos.nativepanels.ShadePullMotion.Pane.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import android.app.Activity;
import android.app.Fragment;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "port")
public class NotificationPullRoutingTest {
  public static class QsFragment extends Fragment {
    public boolean isEditing() { return false; }
  }
  static class Controller {
    QsFragment fragment = new QsFragment();
    Stack listController;
    int bar;
    float transition;
    boolean policy = true, split, dozing;
  }
  static class Stack extends FrameLayout {
    Stack(Context context) { super(context); }
    Stack panel = this;
    Controller panelQs;
    boolean bouncer, fromHeadsUp, pinned, headsUpAway;
    boolean mIsExpanded, mIsBeingDragged, mLaunchingNotification;
    View mForcedScroll;
    final Scroller mScroller = new Scroller();
    Extension mExt = new Extension();
    int ownScrollY, resets;
    int getOwnScrollY() { return ownScrollY; }
    void resetScrollPosition() { ownScrollY = 0; mScroller.running = false; resets++; }
    Stack getView() { return this; }
    boolean isHeadsUpTransition() { return false; }
  }
  static class Scroller {
    boolean running;
    boolean isFinished() { return !running; }
  }
  static class Extension {
    boolean stackAlpha = true;
    private boolean getShouldNsslAlphaAnimation() { return stackAlpha; }
  }
  static class UnavailableExtension extends Extension {
    private boolean getShouldNsslAlphaAnimation() { throw new IllegalStateException("Not initialized"); }
  }

  final Controller qs = new Controller();
  Stack stack;
  ShadePullMotion motion;
  ShadeDecor decor;
  ShadeLayout layout;

  @Before public void setUp() throws Exception {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    FrameLayout frame = new FrameLayout(activity);
    FrameLayout panel = new FrameLayout(activity);
    activity.setContentView(panel);
    panel.addView(frame);
    stack = new Stack(activity);
    panel.addView(stack);
    qs.listController = stack;
    stack.panelQs = qs;
    PanelRuntime runtime = new PanelRuntime(null, getClass().getClassLoader());
    layout = runtime.combinedQs.layout;
    layout.select(qs.fragment);
    decor = new ShadeDecor(frame, layout, runtime);
    Reflect.field(ShadeLayout.class, "decor").set(layout, new WeakReference<>(decor));
    Reflect.field(ShadeLayout.class, "editing").set(layout, Reflect.method(QsFragment.class, "isEditing"));
    motion = new ShadePullMotion(runtime);
    motion.bindRowAnimation(Stack.class, Extension.class);
    bind(Controller.class, "fragment", "bar", "transition", "policy", "split", "dozing", "listController");
    bind(Stack.class, "panel", "panelQs", "bouncer", "fromHeadsUp", "pinned", "headsUpAway");
    Reflect.field(ShadePullMotion.class, "listView").set(motion, Reflect.method(Stack.class, "getView"));
    Reflect.field(ShadePullMotion.class, "headsUp").set(motion, Reflect.method(Stack.class, "isHeadsUpTransition"));
  }

  private void bind(Class<?> type, String... names) throws Exception {
    for (String name : names) Reflect.field(ShadePullMotion.class, name).set(motion, Reflect.field(type, name));
  }

  private XposedInterface.Chain chain(XposedInterface.Hooker original, Object... arguments) {
    return (XposedInterface.Chain)Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getThisObject" -> stack;
          case "getArg" -> arguments[(Integer)args[0]];
          case "proceed" -> original.intercept((XposedInterface.Chain)proxy);
          default -> throw new AssertionError(method);
        });
  }

  private void expandStack(boolean expanded) throws Throwable {
    motion.openingScrollHook(Stack.class).intercept(chain(c -> {
      stack.mIsExpanded = expanded;
      return null;
    }, expanded));
  }

  @Test public void rowsUseFooterAlphaOnOpenCloseAndReversalWithoutAnExtraShowAnimation() throws Throwable {
    stack.mExt.stackAlpha = false;
    // SystemUI passes the already interpolated content alpha followed by the raw expansion.
    for (float alpha : new float[]{0f, .28f, .93f, 1f, .65f, .08f, .46f, 1f, .18f, 0f}) {
      Object result = motion.applyRowPass(chain(c -> {
        assertEquals(true, motion.disableRowShowHideAnimation(chain(original -> false)));
        return motion.notificationAlpha(chain(original -> 1f, alpha, .6f));
      }), motion.listPane(stack));
      assertEquals(alpha, (float)result, 0f);
    }
    assertEquals(false, motion.disableRowShowHideAnimation(chain(c -> false)));
    assertEquals(1f, motion.notificationAlpha(chain(c -> 1f, .4f, .5f)));
  }

  @Test public void nestedStackUpdateRestoresBothAnimationDecisionsEvenOnFailure() throws Throwable {
    stack.mExt.stackAlpha = false;
    XposedInterface.Chain disable = chain(c -> false);
    XposedInterface.Chain alpha = chain(c -> 1f, .25f, .5f);
    assertThrows(IllegalStateException.class, () -> motion.applyRowPass(chain(c -> {
      stack.pinned = true;
      motion.applyRowPass(chain(nested -> {
        assertEquals(false, motion.disableRowShowHideAnimation(disable));
        assertEquals(1f, motion.notificationAlpha(alpha));
        return null;
      }), motion.listPane(stack));
      assertEquals(true, motion.disableRowShowHideAnimation(disable));
      assertEquals(.25f, motion.notificationAlpha(alpha));
      throw new IllegalStateException("cancel update");
    }), motion.listPane(stack)));
    assertEquals(false, motion.disableRowShowHideAnimation(disable));
    assertEquals(1f, motion.notificationAlpha(alpha));
  }

  private void assertSystemRowAnimation() throws Throwable {
    for (boolean disabled : new boolean[]{true, false}) {
      assertEquals(disabled, motion.applyRowPass(chain(c ->
          motion.disableRowShowHideAnimation(chain(original -> disabled))), motion.listPane(stack)));
    }
  }

  @Test public void wholeStackKeyguardAndUnknownExtensionsKeepSystemAnimationPolicy() throws Throwable {
    assertSystemRowAnimation();
    stack.mExt.stackAlpha = false;
    qs.split = true;
    assertEquals(PORTRAIT, motion.listPane(stack)); // Stale split flag after rotating to portrait.
    qs.split = false;
    qs.bar = CombinedQsExpansion.KEYGUARD;
    assertSystemRowAnimation();
    qs.bar = CombinedQsExpansion.SHADE;
    stack.mExt = null;
    assertSystemRowAnimation();
  }

  @Test public void newPullRevealsCompactQsAndMediaAfterLongListWasScrolled() throws Throwable {
    // The ROM's closing setter can leave the previous scroll offset in place.
    stack.mIsExpanded = true;
    stack.ownScrollY = 1188;
    expandStack(false);
    assertEquals(1188, stack.ownScrollY);
    expandStack(true);
    assertEquals(0, stack.ownScrollY);
    assertEquals(STOCK, motion.listPane(stack));
    assertEquals(" portraitNotifAlpha=stack openingListScroll(before/after)=1188/0", motion.notificationPullReport());
    stack.ownScrollY = 420;
    expandStack(true); // another height update in the same pull
    assertEquals(420, stack.ownScrollY);
    expandStack(false);
    expandStack(true);
    assertEquals(2, stack.resets);
    expandStack(false);
    expandStack(true); // a short list already starts at the top
    assertEquals(2, stack.resets);
  }

  @Test public void preservesIntentionalScrollAndExcludedShadeTransitions() throws Throwable {
    stack.ownScrollY = 800;
    stack.mForcedScroll = stack;
    expandStack(true);
    expandStack(false);
    stack.mForcedScroll = null;
    stack.mIsBeingDragged = true;
    expandStack(true);
    expandStack(false);
    stack.mIsBeingDragged = false;
    stack.mLaunchingNotification = true;
    expandStack(true);
    expandStack(false);
    stack.mLaunchingNotification = false;
    stack.pinned = true;
    expandStack(true);
    expandStack(false);
    stack.pinned = false;
    qs.bar = CombinedQsExpansion.KEYGUARD;
    expandStack(true);
    expandStack(false);
    qs.bar = CombinedQsExpansion.SHADE;
    assertEquals(800, stack.ownScrollY);
    assertEquals(0, stack.resets);
    qs.split = true; // A stale flag must not prevent the next portrait scroll reset.
    expandStack(true);
    assertEquals(0, stack.ownScrollY);
    assertEquals(1, stack.resets);
  }

  @Test public void scrollRecoveryAlsoWorksWithRowAlphaAndWithAnUnknownAnimationMode() throws Throwable {
    stack.mExt.stackAlpha = false;
    assertEquals(PORTRAIT, motion.listPane(stack));
    expandStack(true);
    assertEquals(0, stack.resets);
    expandStack(false);
    stack.ownScrollY = 200;
    expandStack(true);
    assertEquals(0, stack.ownScrollY);
    expandStack(false);
    motion.bindRowAnimation(Stack.class, Object.class);
    stack.ownScrollY = 300;
    assertEquals(STOCK, motion.listPane(stack));
    expandStack(true);
    assertEquals(0, stack.ownScrollY);
    assertEquals(2, stack.resets);
  }

  @Test public void unfinishedScrollAtZeroCannotAdvanceTheNextPull() throws Throwable {
    stack.mScroller.running = true;
    expandStack(true);
    assertEquals(1, stack.resets);
    assertFalse(stack.mScroller.running);
  }

  @Test public void wholeListAnimationKeepsSystemShowAndHideWhileQsKeepsItsOwnMotion() throws Exception {
    for (int visibility : new int[]{View.VISIBLE, View.INVISIBLE, View.VISIBLE}) {
      decor.frame.setVisibility(visibility);
      assertEquals(STOCK, motion.listPane(stack));
      assertEquals(PORTRAIT, motion.pane(qs));
    }
    qs.split = true;
    assertEquals(PORTRAIT, motion.pane(qs));
    assertEquals(STOCK, motion.listPane(stack));
  }

  @Test public void rowAnimationKeepsClassicMotionAndRespectsHeadsUpAndKeyguard() throws Exception {
    stack.mExt.stackAlpha = false;
    assertEquals(PORTRAIT, motion.listPane(stack));
    stack.pinned = true;
    assertEquals(STOCK, motion.listPane(stack));
    stack.pinned = false;
    qs.bar = CombinedQsExpansion.KEYGUARD;
    assertEquals(STOCK, motion.listPane(stack));
    qs.bar = CombinedQsExpansion.SHADE;
    assertEquals(PORTRAIT, motion.listPane(stack));
  }

  @Test public void followsCurrentExtensionAndAnimationModeOnTheSameDevice() throws Exception {
    assertEquals(STOCK, motion.listPane(stack));
    stack.mExt.stackAlpha = false;
    assertEquals(PORTRAIT, motion.listPane(stack));
    stack.mExt = null;
    assertEquals(STOCK, motion.listPane(stack));
    stack.mExt = new Extension();
    assertEquals(STOCK, motion.listPane(stack));
    stack.mExt.stackAlpha = false;
    assertEquals(PORTRAIT, motion.listPane(stack));
  }

  @Test public void absentOrFailingAnimationQueryPreservesSystemMotion() throws Exception {
    stack.mExt.stackAlpha = false;
    motion.bindRowAnimation(Stack.class, Object.class);
    assertEquals(STOCK, motion.listPane(stack));
    stack.mExt = new UnavailableExtension();
    motion.bindRowAnimation(Stack.class, UnavailableExtension.class);
    assertEquals(STOCK, motion.listPane(stack));
    assertEquals(" portraitNotifAlpha=unknown", motion.notificationPullReport());
  }

  @Test @Config(qualifiers = "land")
  public void landscapeUsesSameGeometryForRowsHeaderAndScrim() throws Throwable {
    View root = decor.frame.getRootView();
    root.layout(0, 0, 2000, 1000);
    qs.split = true;
    layout.notificationScrim.bind(qs, true);
    Reflect.field(NotificationStackScrim.class, "stack").set(layout.notificationScrim, stack);
    decor.frame.layout(599, 0, 1399, 1000);
    stack.layout(635, 0, 1435, 1000);
    stack.setTranslationX(900); // A temporary animation must not split the centred column.
    stack.ownScrollY = 800;
    expandStack(true);
    assertEquals(800, stack.ownScrollY);
    assertEquals(false, decor.splitLayout());
    assertEquals(PORTRAIT, motion.listPane(stack));
    assertSystemRowAnimation();
    stack.setTranslationX(0);
    decor.frame.layout(0, 0, 960, 1000);
    stack.layout(1040, 0, 2000, 1000);
    for (boolean flag : new boolean[]{true, false}) {
      qs.split = flag;
      layout.notificationScrim.bind(qs, flag);
      Reflect.field(NotificationStackScrim.class, "stack").set(layout.notificationScrim, stack);
      assertEquals(true, decor.splitLayout());
      assertEquals(SPLIT, motion.listPane(stack));
      assertSystemRowAnimation();
    }
    stack.layout(0, 0, 2000, 1000);
    assertEquals(SPLIT, motion.listPane(stack));
    stack.layout(0, 0, 0, 0);
    assertEquals(SPLIT, motion.listPane(stack));
  }
}
