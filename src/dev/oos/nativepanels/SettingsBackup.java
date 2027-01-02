package dev.oos.nativepanels;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

/** Only module choices cross the document boundary. Keep host diagnostics and grants private. */
final class SettingsBackup {
  private static final String FORMAT = "shirasagi-settings-v1";
  private static final String SHAPE = CombinedQsSettings.LAUNCHER_SHAPE;
  private static final int LIMIT = 65536;

  static Bundle capture(Context context) {
    Bundle copy = new Bundle();
    SharedPreferences choices = CombinedQsSettings.settings(context);
    for (String key : SettingsPublisher.KEYS) copy.putBoolean(key, CombinedQsSettings.read(choices, key));
    for (String key : Protocol.KEYS) copy.putBoolean(key, CombinedQsSettings.read(choices, key));
    copy.putString(SHAPE, LauncherIconShape.read(context).name());
    return copy;
  }

  static void write(Bundle copy, OutputStream out) throws IOException {
    try (JsonWriter json = new JsonWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8))) {
      json.setIndent("  ");
      json.beginObject().name("format").value(FORMAT);
      for (String key : SettingsPublisher.KEYS) json.name(key).value(copy.getBoolean(key));
      for (String key : Protocol.KEYS) json.name(key).value(copy.getBoolean(key));
      json.name(SHAPE).value(copy.getString(SHAPE)).endObject();
    }
  }

  static Bundle read(InputStream stream) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    byte[] buffer = new byte[4096];
    for (int count; (count = stream.read(buffer)) != -1;) {
      if (bytes.size() + count > LIMIT) throw new IOException("Oversized backup");
      bytes.write(buffer, 0, count);
    }
    try (JsonReader json = new JsonReader(new InputStreamReader(
        new ByteArrayInputStream(bytes.toByteArray()), StandardCharsets.UTF_8.newDecoder()))) {
      Bundle copy = new Bundle();
      boolean version = false;
      var retired = new HashSet<String>();
      json.beginObject();
      while (json.hasNext()) {
        String key = json.nextName();
        if (copy.containsKey(key)) throw new IOException("Duplicate preference");
        if ("format".equals(key)) {
          if (version || !FORMAT.equals(json.nextString())) throw new IOException("Unknown format");
          version = true;
        } else if ("notification_cards".equals(key) || "qs_battery_estimate".equals(key)) {
          // Validate flags from older v1 backups without restoring retired settings.
          if (!retired.add(key)) throw new IOException("Duplicate preference");
          json.nextBoolean();
        } else if (SHAPE.equals(key)) {
          String shape = json.nextString();
          if (!LauncherIconShape.parse(shape).name().equals(shape)) throw new IOException("Unknown shape");
          copy.putString(key, shape);
        } else if (SettingsPublisher.KEYS.contains(key) || Protocol.isFeature(key)) {
          copy.putBoolean(key, json.nextBoolean());
        } else throw new IOException("Unknown preference");
      }
      json.endObject();
      if (!copy.containsKey(Protocol.MEDIA_OUTPUT_MYFC))
        copy.putBoolean(Protocol.MEDIA_OUTPUT_MYFC, false);
      if (!copy.containsKey(Protocol.OPLUS_HAPTICS))
        copy.putBoolean(Protocol.OPLUS_HAPTICS, false);
      for (String key : new String[]{CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT, CombinedQsSettings.LOCK_WIDGETS})
        if (!copy.containsKey(key)) copy.putBoolean(key, false);
      if (!copy.containsKey(Protocol.QS_HIDE_ESTIMATE))
        copy.putBoolean(Protocol.QS_HIDE_ESTIMATE, false);
      if (!copy.containsKey(Protocol.LOCK_CAPSULE_TEXT))
        copy.putBoolean(Protocol.LOCK_CAPSULE_TEXT, false);
      if (!copy.containsKey(Protocol.PIN_AUTO_CONFIRM))
        copy.putBoolean(Protocol.PIN_AUTO_CONFIRM, false);
      if (!copy.containsKey(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER))
        copy.putBoolean(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, false);
      if (!copy.containsKey(VpnSuggestionHook.KEY))
        copy.putBoolean(VpnSuggestionHook.KEY, false);
      if (!copy.containsKey(AppInfoOpenSettingsProvider.KEY))
        copy.putBoolean(AppInfoOpenSettingsProvider.KEY, false);
      if (!copy.containsKey(CombinedQsSettings.SHARE_SHEET))
        copy.putBoolean(CombinedQsSettings.SHARE_SHEET, false);
      if (!copy.containsKey(CombinedQsSettings.LAUNCHER_PRESETS))
        copy.putBoolean(CombinedQsSettings.LAUNCHER_PRESETS, true);
      // A v1 backup made before framework masks only opted in to the launcher.
      if (!copy.containsKey(CombinedQsSettings.SYSTEM_ICON_MASK)
          || LauncherIconShape.SYSTEM.name().equals(copy.getString(SHAPE)))
        copy.putBoolean(CombinedQsSettings.SYSTEM_ICON_MASK, false);
      if (!version || copy.size() != SettingsPublisher.KEYS.size() + Protocol.KEYS.length + 1
          || json.peek() != JsonToken.END_DOCUMENT) throw new IOException("Incomplete backup");
      return copy;
    } catch (IllegalStateException | IllegalArgumentException invalid) {
      throw new IOException("Malformed backup", invalid);
    }
  }

  static Bundle systemUi(Bundle copy) {
    Bundle host = new Bundle();
    for (String key : Protocol.KEYS) host.putBoolean(key, copy.getBoolean(key));
    return host;
  }

  static boolean saveLocal(Context context, Bundle copy, Bundle applied) {
    if (!Protocol.hasLiveState(applied)) return false;
    SharedPreferences.Editor editor = CombinedQsSettings.settings(context).edit();
    // A partial restore can reject unavailable hooks. Save only values the host accepted.
    for (String key : SystemUiSwitches.KEYS) editor.putBoolean(key, applied.getBoolean(key));
    if (applied.getBundle(Protocol.AVAILABLE).getBoolean("ime"))
      editor.putBoolean("ime", applied.getBoolean("ime"));
    for (String key : SettingsPublisher.KEYS) editor.putBoolean(key, copy.getBoolean(key));
    if (!editor.putString(SHAPE, copy.getString(SHAPE)).commit()) return false;
    CombinedQsSettings.notifyLauncher(context);
    return true;
  }
}
