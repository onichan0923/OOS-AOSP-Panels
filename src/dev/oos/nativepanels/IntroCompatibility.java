package dev.oos.nativepanels;

import android.os.Build;
import java.lang.reflect.Method;
import java.util.regex.Pattern;

/** First-run guidance only. Never use the selected language or SIM to identify a ROM. */
final class IntroCompatibility {
  private static final Pattern VERSION = Pattern.compile(
      "(?i)^(?:(?:ColorOS|OxygenOS)\\s*)?V?(\\d{1,2})(?:[.\\s-]|$)");
  private static final Pattern BUILD_VERSION = Pattern.compile("_(\\d{1,2})\\.\\d+\\.");
  private static final Pattern CHINA_BUILD = Pattern.compile("(?i)\\(CN\\d*\\)");

  static boolean needsWarning() {
    String region = "", rom = "", ota = "";
    try {
      Method get = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
      region = first(get, "ro.vendor.oplus.regionmark", "ro.vendor.oppo.regionmark", "ro.boot.regionmark");
      rom = first(get, "ro.build.version.oplusrom", "ro.build.version.opporom", "ro.build.version.oplusrom.display");
      ota = first(get, "ro.build.version.ota");
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Third-party apps may have access only to public Build fields.
    }
    return needsWarning(region, rom, ota, Build.DISPLAY, Build.VERSION.RELEASE);
  }

  private static String first(Method get, String... keys) throws ReflectiveOperationException {
    for (String key : keys) {
      String value = (String) get.invoke(null, key);
      if (value != null && !value.trim().isEmpty() && !"unknown".equalsIgnoreCase(value)) return value.trim();
    }
    return "";
  }

  static boolean needsWarning(String region, String rom, String ota, String display, String release) {
    if ("CN".equalsIgnoreCase(region) || "CHINA".equalsIgnoreCase(region)
        || (region.isEmpty() && (CHINA_BUILD.matcher(ota).find() || CHINA_BUILD.matcher(display).find())))
      return true;
    // The vendor OS version can differ from the underlying Android release.
    int major = major(VERSION, rom);
    if (major == 0) major = major(BUILD_VERSION, ota);
    if (major == 0) major = major(BUILD_VERSION, display);
    if (major == 0) major = major(VERSION, release);
    return major > 0 && major < 17;
  }

  private static int major(Pattern pattern, String value) {
    var match = pattern.matcher(value);
    return match.find() ? Integer.parseInt(match.group(1)) : 0;
  }

  private IntroCompatibility() {}
}
