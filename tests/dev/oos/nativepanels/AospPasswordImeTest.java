package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ViewFlipper;
import java.time.Duration;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AospPasswordImeTest {
  static final class Host {
    final Host mKeyguardViewController = this, mNotificationShadeWindowController = this;
    final Host mCurrentState = this, mKeyguardUpdateMonitor = this;
    final Host mPrimaryBouncerInteractor = this, repository = this;
    boolean mTracking;
    float remaining;
    Host getPanelExpansionAmount() { return this; }
    float getValue() { return remaining; }
    View mWindowRootView;
    EditText mPasswordEntry;
    boolean bouncerShowing, keyguardNeedsInput, oplus = true, fail;
    int updates;
    boolean useOplusBiometricUnlock() { return oplus; }
    void apply(Host state) {
      assertSame(this, state);
      updates++;
      if (fail) throw new IllegalStateException();
    }
  }

  final Host host = new Host();
  boolean exiting;
  final AospPasswordIme ime = new AospPasswordIme(view -> exiting);
  ViewFlipper flipper;
  FrameLayout screen;
  boolean focused = true, visible;
  InputMethodManager manager;

  @Before public void prepare() {
    Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    host.mWindowRootView = flipper = new ViewFlipper(activity);
    screen = new FrameLayout(activity);
    manager = activity.getSystemService(InputMethodManager.class);
    host.mPasswordEntry = new EditText(activity) {
      @Override public boolean hasWindowFocus() { return focused; }
      @Override public WindowInsets getRootWindowInsets() {
        return new WindowInsets.Builder().setVisible(WindowInsets.Type.ime(), visible).build();
      }
    };
    screen.addView(host.mPasswordEntry);
    flipper.addView(screen);
    flipper.addView(new View(activity));
    activity.setContentView(flipper);
  }

  private void frame() {
    flipper.getViewTreeObserver().dispatchOnGlobalLayout();
    flipper.getViewTreeObserver().dispatchOnPreDraw();
  }

  @Test public void enablesInputOnlyAfterEntranceAndShowsOnceAfterWindowFocus() {
    ime.attach(screen, host);
    frame();
    assertFalse(host.keyguardNeedsInput);
    focused = false;
    host.bouncerShowing = true;
    frame();
    assertTrue(host.keyguardNeedsInput);
    frame();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    focused = true;
    frame();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(host.mPasswordEntry.isFocused());
    assertTrue(shadowOf(manager).isSoftInputVisible());
    assertTrue(ime.report(), ime.report().contains("requested/1/1/0"));
    visible = true;
    frame();
    assertTrue(ime.report(), ime.report().contains("visible/1/1/1"));
    manager.hideSoftInputFromWindow(host.mPasswordEntry.getWindowToken(), 0);
    visible = false;
    frame();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    assertFalse(shadowOf(manager).isSoftInputVisible());
    assertTrue(ime.report(), ime.report().contains("visible/1/1/1"));
    host.bouncerShowing = false;
    frame();
    assertFalse(host.keyguardNeedsInput);
    assertEquals(2, host.updates);
    host.bouncerShowing = true;
    frame();
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(shadowOf(manager).isSoftInputVisible());
    assertTrue(ime.report(), ime.report().contains("requested/2/2/1"));
  }

  @Test public void swipeWaitsUntilSettledWhileProgrammaticEntryAllowsTheLastQuarter() {
    host.bouncerShowing = host.mTracking = true;
    host.remaining = .6f;
    ime.attach(screen, host);
    frame();
    assertTrue(host.keyguardNeedsInput);
    host.mTracking = false;
    host.remaining = .2f;
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    host.remaining = 0f;
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(shadowOf(manager).isSoftInputVisible());
    host.bouncerShowing = false;
    frame();
    manager.hideSoftInputFromWindow(host.mPasswordEntry.getWindowToken(), 0);
    host.bouncerShowing = true;
    host.remaining = .26f;
    frame();
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    host.remaining = .25f;
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(shadowOf(manager).isSoftInputVisible());
  }

  @Test public void retriesOnlyOnceWhenTheWindowNeverReportsAVisibleKeyboard() {
    host.bouncerShowing = true;
    ime.attach(screen, host);
    frame();
    frame();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    frame();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    assertTrue(ime.report(), ime.report().contains("requested/1/2/0"));
  }

  @Test public void cancelsDelayedRequestOnBouncerExit() {
    host.bouncerShowing = true;
    ime.attach(screen, host);
    frame();
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(ime.report(), ime.report().contains("requested/1/1/0"));
    host.bouncerShowing = false;
    frame();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    assertTrue(ime.report(), ime.report().endsWith("/1/1/0"));
    assertFalse(host.keyguardNeedsInput);
  }

  @Test public void committedBackBlocksThePostedRequestAndRetryBeforeTheHostIsHidden() {
    host.bouncerShowing = true;
    ime.attach(screen, host);
    frame();
    frame();
    exiting = true;
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    assertFalse(shadowOf(manager).isSoftInputVisible());
    frame();
    assertTrue(ime.report(), ime.report().endsWith("/1/0/0"));
    host.bouncerShowing = false;
    frame();
    assertFalse(host.keyguardNeedsInput);
    exiting = false;
    host.bouncerShowing = true;
    frame();
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(ime.report(), ime.report().endsWith("/2/1/0"));
    exiting = true;
    frame();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    assertTrue(ime.report(), ime.report().endsWith("/2/1/0"));
  }

  @Test public void switchingToAnotherModeAndDetachingRestoreWindowPolicy() {
    host.bouncerShowing = true;
    ime.attach(screen, host);
    frame();
    assertTrue(host.keyguardNeedsInput);
    frame();
    flipper.setDisplayedChild(1);
    // A mode change can land after global layout but before the pending IME request.
    flipper.getViewTreeObserver().dispatchOnPreDraw();
    assertFalse(host.keyguardNeedsInput);
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    flipper.setDisplayedChild(0);
    frame();
    assertTrue(host.keyguardNeedsInput);
    flipper.removeView(screen);
    assertFalse(host.keyguardNeedsInput);
    frame();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    assertFalse(shadowOf(manager).isSoftInputVisible());
  }

  @Test public void neverReopensAnAlreadyVisibleImeOrFocusesADisabledEntry() {
    host.bouncerShowing = true;
    host.mPasswordEntry.setEnabled(false);
    ime.attach(screen, host);
    frame();
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    host.mPasswordEntry.setEnabled(true);
    visible = true;
    frame();
    visible = false;
    frame();
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    assertTrue(ime.report(), ime.report().contains("visible/1/0/1"));
  }

  @Test public void preservesExistingWindowRequestsAndOtherImplementations() {
    host.bouncerShowing = true;
    host.oplus = false;
    ime.attach(screen, host);
    frame();
    assertFalse(host.keyguardNeedsInput);
    host.oplus = true;
    host.keyguardNeedsInput = true;
    ime.attach(screen, host);
    frame();
    flipper.removeView(screen);
    assertTrue(host.keyguardNeedsInput);
    assertEquals(0, host.updates);
  }

  @Test public void otherWindowsAndFailedUpdatesCannotLeaveInputEnabled() {
    host.bouncerShowing = true;
    host.mWindowRootView = new View(screen.getContext());
    ime.attach(screen, host);
    frame();
    assertEquals(0, host.updates);
    host.mWindowRootView = flipper;
    host.fail = true;
    ime.attach(screen, host);
    frame();
    assertFalse(host.keyguardNeedsInput);
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(shadowOf(manager).isSoftInputVisible());
    assertTrue(ime.report(), ime.report().contains("unavailable"));
    int attempts = host.updates;
    frame();
    assertEquals(attempts, host.updates);
  }
}
