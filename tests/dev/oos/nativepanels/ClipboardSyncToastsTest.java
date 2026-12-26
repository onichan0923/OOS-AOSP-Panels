package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.graphics.Rect;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "ja-rJP")
public class ClipboardSyncToastsTest {
  private final Context context = RuntimeEnvironment.getApplication();
  private static final String BROKER = "com.microsoftsdk.crossdeviceservicebroker";

  private void install(String pkg, String label) {
    PackageInfo info = new PackageInfo();
    info.packageName = pkg;
    info.applicationInfo = new ApplicationInfo();
    info.applicationInfo.packageName = pkg;
    info.applicationInfo.nonLocalizedLabel = label;
    info.applicationInfo.uid = 10345;
    shadowOf(context.getPackageManager()).installPackage(info);
  }

  private String toast(String label) {
    return context.getString(context.getResources().getIdentifier("pasted_from_clipboard", "string", "android"), label);
  }

  @Test public void exactFrameworkNoticesOnly() {
    install("com.oplus.appplatform", "アプリサービス");
    install(BROKER, BROKER);
    String target = toast("アプリサービス");
    assertTrue(ClipboardSyncToasts.matches(context, "android", target));
    assertTrue(ClipboardSyncToasts.matches(context, "android", toast(BROKER)));
    assertFalse(ClipboardSyncToasts.matches(context, "android", toast("Chrome")));
    assertFalse(ClipboardSyncToasts.matches(context, "android", toast("アプリサービス Pro")));
    assertFalse(ClipboardSyncToasts.matches(context, "android", target + "!"));
    assertFalse(ClipboardSyncToasts.matches(context, "android", "アプリサービス"));
    assertFalse(ClipboardSyncToasts.matches(context, BROKER, target));
    assertFalse(ClipboardSyncToasts.matches(context, "com.example", target));
  }

  @Test @Config(qualifiers = "zh-rTW")
  public void usesLocalizedLabelAndDoesNotGuessAMissingPackage() {
    install(BROKER, "連結至 Windows");
    assertTrue(ClipboardSyncToasts.matches(context, "android", toast("連結至 Windows")));
    assertFalse(ClipboardSyncToasts.matches(context, "android", toast("アプリサービス")));
    assertFalse(ClipboardSyncToasts.matches(context, "android", toast("應用程式服務")));
  }

  @Test public void hostFadeInCannotRevealTheMatchedToastAndOtherViewsAreUnchanged() {
    View target = new View(context), other = new View(context);
    ClipboardSyncToasts.hide(target);
    assertEquals(View.INVISIBLE, target.getVisibility());
    target.setVisibility(View.VISIBLE);
    target.setAlpha(1);
    target.layout(0, 0, 420, 80);
    assertEquals(new Rect(), target.getClipBounds());
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, target.getImportantForAccessibility());
    assertNull(other.getClipBounds());
    assertEquals(View.VISIBLE, other.getVisibility());
  }
}
