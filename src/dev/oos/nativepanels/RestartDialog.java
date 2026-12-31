package dev.oos.nativepanels;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textview.MaterialTextView;
import dev.oos.nativepanels.RootRestart.Host;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Manual restarts are independent of the inline reminders for newly granted scopes. */
final class RestartDialog {
  static Map<Integer, Set<Host>> choices(List<String> granted, PermissionControllerHost controller) {
    var rows = new LinkedHashMap<Integer, Set<Host>>();
    // Preserve the recovery shortcut when System UI or the LSPosed connection is down.
    rows.put(R.string.scope_ui, Set.of(Host.UI));
    rows.put(R.string.scope_launcher, scoped(granted, Host.LAUNCHER));
    rows.put(R.string.scope_screenshot, scoped(granted, Host.SCREENSHOT));
    rows.put(R.string.scope_share, scoped(granted, Host.SHARE));
    rows.put(R.string.scope_settings, scoped(granted, Host.SETTINGS, Host.WIRELESS));
    rows.put(R.string.scope_permission, controller == null ? Set.of() : scoped(granted,
        controller == PermissionControllerHost.GOOGLE ? Host.GOOGLE_PERMISSION : Host.ANDROID_PERMISSION));
    rows.put(R.string.scope_network, scoped(granted, Host.NETWORK));
    return rows;
  }

  private static Set<Host> scoped(List<String> granted, Host... candidates) {
    var hosts = EnumSet.noneOf(Host.class);
    for (Host host : candidates) if (granted.contains(host.process)) hosts.add(host);
    return hosts;
  }

  static void show(Context context, List<String> granted, PermissionControllerHost controller,
      Consumer<Set<Host>> restart) {
    var builder = new MaterialAlertDialogBuilder(context);
    Context themed = builder.getContext();
    float density = themed.getResources().getDisplayMetrics().density;
    ScrollView scroll = new ScrollView(themed);
    LinearLayout list = new LinearLayout(themed);
    list.setOrientation(LinearLayout.VERTICAL);
    int inset = Math.round(24 * density);
    list.setPadding(inset, inset / 2, inset, inset / 2);
    scroll.addView(list);
    var all = EnumSet.noneOf(Host.class);
    var dialog = builder.setTitle(R.string.restart_scopes).setView(scroll)
        // The trailing filled action is the safe way out. A batch restart runs immediately.
        .setNegativeButton(R.string.restart_all, (d, which) -> restart.accept(all))
        .setPositiveButton(R.string.cancel, null)
        .create();
    choices(granted, controller).forEach((name, hosts) -> {
      all.addAll(hosts);
      MaterialButton button = new MaterialButton(themed, null,
          com.google.android.material.R.attr.materialButtonOutlinedStyle);
      button.setText(name);
      button.setAllCaps(false);
      MainActivity.wrapText(button);
      button.setIconResource(R.drawable.ic_refresh);
      button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
      button.setMinHeight(Math.round(52 * density));
      button.setEnabled(!hosts.isEmpty());
      button.setOnClickListener(v -> {
        dialog.dismiss();
        restart.accept(hosts);
      });
      list.addView(button, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    });
    MaterialTextView note = new MaterialTextView(themed);
    note.setText(R.string.restart_scopes_note);
    MainActivity.wrapText(note);
    note.setPadding(0, inset / 2, 0, 0);
    list.addView(note);
    dialog.show();
  }

  private RestartDialog() {}
}
