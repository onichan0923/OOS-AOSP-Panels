package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.color.MaterialColors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ReleaseDialogsTest {
  @Before @After public void resetReleaseFeed() {
    ShadowGitHubUpdates.reset();
  }

  private static void finishCheck(MainActivity activity) throws Exception {
    var check = new ViewModelProvider(activity).get(UpdateCheckDialog.Check.class);
    Thread worker = ReflectionHelpers.getField(check, "worker");
    assertNotNull(worker);
    worker.join(3000);
    assertFalse(worker.isAlive());
    ShadowLooper.idleMainLooper();
  }

  private static void installation(long first, long updated) throws Exception {
    var app = RuntimeEnvironment.getApplication();
    var info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
    info.firstInstallTime = first;
    info.lastUpdateTime = updated;
    shadowOf(app.getPackageManager()).installPackage(info);
  }

  private static HomeTitle title(MainActivity app) {
    return app.getWindow().getDecorView().findViewWithTag("home_title");
  }

  private static void assertGreetingDeferred(MainActivity app) {
    ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
    assertTrue(title(app).greetingPending());
  }

  @Test public void cnAndOlderTogetherShowOneWarningThenHelpThenTheUpdate() throws Exception {
    installation(1000, 1000);
    ShadowSystemProperties.override("ro.vendor.oplus.regionmark", "CN");
    ShadowSystemProperties.override("ro.build.version.oplusrom", "V16.0");
    var newer = new GitHubUpdates.Release(GitHubUpdates.Version.parse("1.2.0"), "v1.2.0");
    ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.AVAILABLE, newer);
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      assertEquals(ui.get().getString(R.string.intro_warning_message), message(dialog(ui.get(), IntroWarning.TAG)));
      assertGreetingDeferred(ui.get());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));

      ui.recreate().visible().windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertTrue(dialog(ui.get(), IntroWarning.TAG).isShowing());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
      var action = dialog(ui.get(), IntroWarning.TAG).getButton(AlertDialog.BUTTON_POSITIVE);
      assertEquals(ui.get().getString(R.string.intro_use_anyway), action.getText().toString());
      assertEquals(MaterialColors.getColor(action, androidx.appcompat.R.attr.colorError),
          action.getBackgroundTintList().getDefaultColor());
      assertEquals(MaterialColors.getColor(action, com.google.android.material.R.attr.colorOnError),
          action.getCurrentTextColor());
      action.performClick();
      ShadowLooper.idleMainLooper();
      ui.windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(IntroWarning.TAG));
      assertTrue(dialog(ui.get(), HelpDialog.TAG).isShowing());
      assertGreetingDeferred(ui.get());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));

      dialog(ui.get(), HelpDialog.TAG).dismiss();
      ShadowLooper.idleMainLooper();
      ui.windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      assertTrue(dialog(ui.get(), UpdateCheckDialog.TAG).isShowing());
      assertGreetingDeferred(ui.get());
      dialog(ui.get(), UpdateCheckDialog.TAG).dismiss();
      ShadowLooper.idleMainLooper();
      ui.windowFocusChanged(true);
      ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertFalse(title(ui.get()).greetingPending());
    }
    ShadowGitHubUpdates.reset();
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      assertFalse(title(ui.get()).greetingPending());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(IntroWarning.TAG));
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      ui.get().getWindow().getDecorView().findViewWithTag("help").performClick();
      assertTrue(dialog(ui.get(), HelpDialog.TAG).isShowing());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(IntroWarning.TAG));
    }
  }

  @Test public void backAtWarningExitsWithoutAcknowledgingOrOpeningOtherDialogs() throws Exception {
    installation(1000, 1000);
    ShadowSystemProperties.override("ro.vendor.oplus.regionmark", "EU");
    ShadowSystemProperties.override("ro.build.version.oplusrom", "V16.0");
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      AlertDialog warning = dialog(ui.get(), IntroWarning.TAG);
      assertEquals(ui.get().getString(R.string.intro_warning_message), message(warning));
      warning.onBackPressed();
      ShadowLooper.idleMainLooper();
      ui.windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertTrue(ui.get().isFinishing());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
    }
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      assertTrue(dialog(ui.get(), IntroWarning.TAG).isShowing());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
    }
  }

  @Test @Config(qualifiers = "zh-rCN")
  public void freshInstallOpensHelpOnlyOnceAndDefersAnAvailableUpdate() throws Exception {
    ShadowSystemProperties.override("ro.vendor.oplus.regionmark", "EU");
    ShadowSystemProperties.override("ro.build.version.oplusrom", "V17.0");
    installation(1000, 1000);
    var newer = new GitHubUpdates.Release(GitHubUpdates.Version.parse("1.2.0"), "v1.2.0");
    ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.AVAILABLE, newer);
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      assertTrue(dialog(ui.get(), HelpDialog.TAG).isShowing());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
      ui.recreate().visible().windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
      dialog(ui.get(), HelpDialog.TAG).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      ShadowLooper.idleMainLooper();
      ui.windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      assertTrue(dialog(ui.get(), UpdateCheckDialog.TAG).isShowing());
    }
    ShadowGitHubUpdates.reset();
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      ui.get().getWindow().getDecorView().findViewWithTag("help").performClick();
      assertTrue(dialog(ui.get(), HelpDialog.TAG).isShowing());
    }
  }

  @Test public void upgradeFromBeforeTheIntroDoesNotShowIt() throws Exception {
    installation(1000, 2000);
    ShadowSystemProperties.override("ro.vendor.oplus.regionmark", "CN");
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(HelpDialog.TAG));
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(IntroWarning.TAG));
      ui.windowFocusChanged(false);
      assertGreetingDeferred(ui.get());
      ui.windowFocusChanged(true);
      ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertFalse(title(ui.get()).greetingPending());
      ui.recreate().visible().windowFocusChanged(true);
      assertFalse(title(ui.get()).greetingPending());
    }
    // A subsequent build can have the same version name and code.
    installation(1000, 3000);
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      finishCheck(ui.get());
      assertTrue(title(ui.get()).greetingPending());
      ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertFalse(title(ui.get()).greetingPending());
    }
  }

  @Test public void startupChecksBeforeFocusAndDefersOnlyThePrompt() throws Exception {
    var release = new GitHubUpdates.Release(GitHubUpdates.Version.parse("1.1.0"), "v1.1.0");
    ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.AVAILABLE, release);
    try (var ui = Robolectric.buildActivity(MainActivity.class).create()) {
      MainActivity activity = ui.get();
      finishCheck(activity);
      assertEquals(1, ShadowGitHubUpdates.calls.get());
      assertNull(activity.getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
      ui.start().resume().visible().windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      AlertDialog prompt = dialog(activity, UpdateCheckDialog.TAG);
      assertEquals(activity.getString(R.string.update_available, "1.1", GitHubUpdates.INSTALLED_LABEL),
          message(prompt));
      prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      ui.recreate().visible().windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertEquals(1, ShadowGitHubUpdates.calls.get());
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
    }
  }

  @Test public void supportOpensKoFiOnlyOnTapAndKeepsTheChooserOpen() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity app = ui.get();
      finishCheck(app);
      button(app, R.string.support_title).performClick();
      AlertDialog chooser = dialog(app, SupportDialog.TAG);
      assertNull(shadowOf(app).getNextStartedActivity());
      chooser.findViewById(R.id.support_kofi).performClick();
      ShadowLooper.idleMainLooper();
      Intent link = shadowOf(app).getNextStartedActivity();
      assertEquals(Intent.ACTION_VIEW, link.getAction());
      assertEquals("https://ko-fi.com/yurei_oni", link.getDataString());
      assertTrue(chooser.isShowing());
      assertNull(app.getSupportFragmentManager().findFragmentByTag(SupportDialog.IMAGE_TAG));
    }
  }

  @Test public void updateWaitsForSupportImageToCloseEvenAfterRecreation() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible().windowFocusChanged(true)) {
      MainActivity app = ui.get();
      finishCheck(app);
      button(app, R.string.support_title).performClick();
      var release = new GitHubUpdates.Release(GitHubUpdates.Version.parse("1.3.0"), "v1.3.0");
      var check = new ViewModelProvider(app).get(UpdateCheckDialog.Check.class);
      check.result.setValue(new GitHubUpdates.Result(GitHubUpdates.Status.AVAILABLE, release));
      ShadowLooper.idleMainLooper();
      assertNull(app.getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
      dialog(app, SupportDialog.TAG).findViewById(R.id.support_wechat).performClick();
      ShadowLooper.idleMainLooper();
      ui.recreate().visible().windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
      AlertDialog image = dialog(ui.get(), SupportDialog.IMAGE_TAG);
      assertEquals(ui.get().getString(R.string.support_wechat),
          image.findViewById(R.id.support_image).getContentDescription());
      image.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      ui.windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertTrue(dialog(ui.get(), UpdateCheckDialog.TAG).isShowing());
    }
  }

  @Test public void helpOpensOnlyTheChosenCommunityAndSurvivesRecreation() {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = ui.get();
      View help = activity.getWindow().getDecorView().findViewWithTag("help");
      help.performClick();
      help.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog first = dialog(activity, HelpDialog.TAG);
      assertTrue(first.isShowing());
      assertNull(shadowOf(activity).getNextStartedActivity());
      assertCommunityLink(activity, first, R.id.help_myfc, "https://t.me/+6AnXLj3reLI3ZWRl");
      ui.recreate().visible();
      ShadowLooper.idleMainLooper();
      AlertDialog restored = dialog(ui.get(), HelpDialog.TAG);
      assertCommunityLink(ui.get(), restored, R.id.help_coe, "https://t.me/couiexpressive");
      assertCommunityLink(ui.get(), restored, R.id.help_coloros_notify_icon, "https://t.me/XiaofangInternet");
      restored.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(restored.isShowing());
    }
  }

  private static void assertCommunityLink(MainActivity activity, AlertDialog dialog, int id, String url) {
    TextView button = dialog.findViewById(id);
    assertEquals(activity.getString(R.string.help_telegram, button.getText()), button.getContentDescription());
    button.performClick();
    Intent link = shadowOf(activity).getNextStartedActivity();
    assertEquals(Intent.ACTION_VIEW, link.getAction());
    assertEquals(url, link.getDataString());
    assertTrue(dialog.isShowing());
  }

  @Test public void projectLinkIsLastInAboutAndOpensTheRepositoryWithoutCheckingForUpdates() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity app = ui.get();
      finishCheck(app);
      int requests = ShadowGitHubUpdates.calls.get();
      View project = button(app, R.string.github_project);
      View card = (View)project.getParent();
      var list = (android.view.ViewGroup)card.getParent();
      assertSame(card, list.getChildAt(list.getChildCount() - 1));
      assertSame(button(app, R.string.license_title).getParent(), list.getChildAt(list.getChildCount() - 2));
      project.performClick();
      Intent link = shadowOf(app).getNextStartedActivity();
      assertEquals(Intent.ACTION_VIEW, link.getAction());
      assertEquals("https://github.com/onichan0923/OOS-AOSP-Panels", link.getDataString());
      assertEquals(requests, ShadowGitHubUpdates.calls.get());
    }
  }

  @Test public void homeOpensSummaryAndBundledGplOffline() {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity activity = ui.get();
      button(activity, R.string.license_title).performClick();
      AlertDialog summary = dialog(activity, "license");
      assertEquals(activity.getString(R.string.license_summary), message(summary));
      summary.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog full = dialog(activity, "license-full");
      assertTrue(message(full).contains("GNU GENERAL PUBLIC LICENSE"));
      assertTrue(message(full).contains("END OF TERMS AND CONDITIONS"));
      assertEquals(activity.getString(R.string.close), full.getButton(AlertDialog.BUTTON_POSITIVE).getText());
      full.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(full.isShowing());
    }
  }

  @Test public void singleCloseActionReplacesRetryWhenTheInstalledVersionIsCurrent() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity app = ui.get();
      finishCheck(app);
      ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.FAILED, null);
      button(app, R.string.check_updates).performClick();
      finishCheck(app);
      AlertDialog prompt = dialog(app, UpdateCheckDialog.TAG);
      var action = prompt.getButton(AlertDialog.BUTTON_POSITIVE);
      assertEquals(app.getString(R.string.update_retry), action.getText());
      assertEquals(View.VISIBLE, prompt.getButton(AlertDialog.BUTTON_NEGATIVE).getVisibility());
      ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.CURRENT, null);
      action.performClick();
      finishCheck(app);
      assertEquals(app.getString(R.string.close), action.getText());
      assertEquals(View.GONE, prompt.getButton(AlertDialog.BUTTON_NEGATIVE).getVisibility());
      int requests = ShadowGitHubUpdates.calls.get();
      action.performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(prompt.isShowing());
      assertEquals(requests, ShadowGitHubUpdates.calls.get());
    }
  }

  @Test public void checkResultSurvivesRotationAndOpensTheMatchingRelease() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity initial = ui.get();
      var release = new GitHubUpdates.Release(GitHubUpdates.Version.parse("1.1.1"), "v1.1.1");
      finishCheck(initial);
      ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.AVAILABLE, release);
      button(initial, R.string.check_updates).performClick();
      finishCheck(initial);
      assertEquals(2, ShadowGitHubUpdates.calls.get());
      assertTrue(message(dialog(initial, "updates")).contains("1.1.1"));
      ui.recreate();
      ShadowLooper.idleMainLooper();
      AlertDialog updates = dialog(ui.get(), "updates");
      assertTrue(message(updates).contains("1.1.1"));
      updates.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      assertEquals(release.page(), shadowOf(ui.get()).getNextStartedActivity().getDataString());
    }
  }

  @Test public void rateLimitLinksToAllReleasesInsteadOfRetryingTheApi() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity app = ui.get();
      finishCheck(app);
      ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.FAILED, null);
      button(app, R.string.check_updates).performClick();
      finishCheck(app);
      AlertDialog prompt = dialog(app, UpdateCheckDialog.TAG);
      var action = prompt.getButton(AlertDialog.BUTTON_POSITIVE);
      assertEquals(app.getString(R.string.update_retry), action.getText().toString());
      ShadowGitHubUpdates.response = new GitHubUpdates.Result(GitHubUpdates.Status.RATE_LIMIT, null);
      action.performClick();
      finishCheck(app);
      assertEquals(app.getString(R.string.update_rate_limit), message(prompt));
      assertEquals(app.getString(R.string.update_view_release), action.getText().toString());
      assertNull(shadowOf(app).getNextStartedActivity());
      int requests = ShadowGitHubUpdates.calls.get();
      action.performClick();
      ShadowLooper.idleMainLooper();
      Intent link = shadowOf(app).getNextStartedActivity();
      assertEquals(Intent.ACTION_VIEW, link.getAction());
      assertEquals("https://github.com/onichan0923/OOS-AOSP-Panels/releases", link.getDataString());
      assertEquals(requests, ShadowGitHubUpdates.calls.get());
      assertFalse(prompt.isShowing());
    }
  }

  @Test public void onlyAnAvailableStartupResultPromptsAndItIsConsumedAcrossRecreation() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = ui.get();
      var check = new ViewModelProvider(activity).get(UpdateCheckDialog.Check.class);
      finishCheck(activity);
      ui.windowFocusChanged(true);
      for (var status : new GitHubUpdates.Status[] {GitHubUpdates.Status.CURRENT, GitHubUpdates.Status.EMPTY,
          GitHubUpdates.Status.RATE_LIMIT, GitHubUpdates.Status.FAILED}) {
        check.result.setValue(new GitHubUpdates.Result(status, null));
        ShadowLooper.idleMainLooper();
        assertNull(activity.getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
      }
      var release = new GitHubUpdates.Release(GitHubUpdates.Version.parse("1.1.0"), "v1.1.0");
      check.result.setValue(new GitHubUpdates.Result(GitHubUpdates.Status.AVAILABLE, release));
      ShadowLooper.idleMainLooper();
      dialog(activity, UpdateCheckDialog.TAG).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      ui.recreate().visible().windowFocusChanged(true);
      ShadowLooper.idleMainLooper();
      assertTrue(check.promptHandled);
      assertNull(ui.get().getSupportFragmentManager().findFragmentByTag(UpdateCheckDialog.TAG));
    }
  }

  private static View button(MainActivity activity, int text) {
    View about = activity.getWindow().getDecorView().findViewWithTag(SettingsPage.ABOUT);
    if (about.isShown()) {
      about.performClick();
      ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
    }
    java.util.ArrayList<View> matches = new java.util.ArrayList<>();
    activity.getWindow().getDecorView().findViewsWithText(matches, activity.getString(text), View.FIND_VIEWS_WITH_TEXT);
    return matches.get(0);
  }

  private static AlertDialog dialog(MainActivity activity, String tag) {
    DialogFragment fragment = (DialogFragment) activity.getSupportFragmentManager().findFragmentByTag(tag);
    return (AlertDialog) fragment.requireDialog();
  }

  private static String message(AlertDialog dialog) {
    return ((TextView) dialog.findViewById(android.R.id.message)).getText().toString();
  }
}
