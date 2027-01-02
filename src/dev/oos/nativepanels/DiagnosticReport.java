package dev.oos.nativepanels;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** App-side formatting for both the live response and the most recent offline snapshot. */
final class DiagnosticReport {
  static String render(Context context, String payload) {
    if (!payload.startsWith(DiagnosticSnapshot.PREFIX)) return payload; // Legacy plain text.
    String title = context.getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME + "\n";
    try {
      JSONObject data = new JSONObject(payload.substring(DiagnosticSnapshot.PREFIX.length()));
      if (data.has("failure"))
        return title + context.getString(R.string.unreadable) + " · " + data.getString("failure");

      StringBuilder out = new StringBuilder(title);
      out.append(context.getString(R.string.status_header, context.getString(
          data.getBoolean("graph") ? R.string.available : R.string.missing))).append('\n');
      out.append(format(context, R.string.status_hooks, data.getJSONArray("hooks"))).append('\n');
      String controls = data.getString("channels");
      String oldLabel = "Notification channels: ";
      if (controls.startsWith(oldLabel)) controls = controls.substring(oldLabel.length());
      out.append(context.getString(R.string.channels)).append(": ").append(controls).append('\n');
      if (data.has("notificationPrefs"))
        out.append("SystemUI prefs: ").append(data.getString("notificationPrefs")).append('\n');
      for (String key : new String[] {"clipboard", "toasts", "overflow"})
        out.append(data.getString(key)).append('\n');
      if (data.has("hubWidgets")) out.append("Hub widgets: ").append(data.getString("hubWidgets")).append('\n');
      if (data.has("appBubbles")) out.append("App bubbles: ").append(data.getString("appBubbles")).append('\n');
      if (data.has("credentials")) out.append(context.getString(R.string.aosp_credential_bouncer))
          .append(": ").append(data.getString("credentials")).append('\n');
      out.append(context.getString(R.string.combined_qs)).append(" · ")
          .append(context.getString(data.getInt("panel"))).append('\n')
          .append("QS setting: ").append(data.getString("setting")).append('\n')
          .append("Notification footer: ").append(data.getString("footer")).append('\n');
      if (data.has("expansion")) {
        // Localize the haptics source when reading the snapshot, leaving SystemUI's token intact.
        String layout = data.getString("layout").replace(" haptics=AOSP ",
            " haptics=" + context.getString(R.string.status_native_haptics) + " ");
        out.append(data.getString("expansion")).append(layout).append('\n')
            .append(data.getString("editor")).append('\n');
      }
      out.append(context.getString(R.string.home_battery)).append(": ")
          .append(data.getString("battery")).append('\n').append(data.getString("recording")).append('\n');
      if (data.has("error")) out.append(data.getString("error")).append('\n');

      JSONArray events = data.getJSONArray("events");
      String latest = context.getString(R.string.not_tested);
      StringBuilder history = new StringBuilder();
      for (int i = events.length() - 1; i >= 0; i--) {
        JSONArray event = events.getJSONArray(i);
        latest = format(context, event.getInt(0), event.getJSONArray(1));
        history.append(latest).append('\n');
        if (event.length() > 2) history.append(event.getString(2)).append('\n');
      }
      out.append(context.getString(R.string.last_result, latest)).append("\n\n").append(history);
      if (data.has("ime")) {
        String value = data.isNull("ime") ? context.getString(R.string.unreadable) : data.getString("ime");
        out.append('\n').append(context.getString(R.string.ime_status, value));
      }
      return out.toString();
    } catch (JSONException | RuntimeException invalid) {
      // A damaged snapshot or mismatched translation must not interrupt a settings write.
      return title + context.getString(R.string.unreadable) + " · " + invalid.getClass().getSimpleName();
    }
  }

  private static String format(Context context, int id, JSONArray arguments) throws JSONException {
    Object[] values = new Object[arguments.length()];
    for (int i = 0; i < values.length; i++) {
      Object arg = arguments.get(i);
      if (arg instanceof Boolean on) {
        values[i] = context.getString(on ? R.string.enabled_label : R.string.disabled_label);
      } else if (arg instanceof JSONArray label) {
        values[i] = context.getString(label.getInt(0));
      } else {
        values[i] = arg;
      }
    }
    return context.getString(id, values);
  }
}
