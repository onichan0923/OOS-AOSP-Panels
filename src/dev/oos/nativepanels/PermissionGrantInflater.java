package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.io.IOException;
import org.xmlpull.v1.XmlPullParserException;

/** Some Android hosts select an explicit OPlus layout before calling LayoutInflater.from(). */
final class PermissionGrantInflater extends LayoutInflater {
  private static final String PACKAGE = PermissionControllerHost.ANDROID.packageName;
  private static final String SECURE_BUTTON = "com.android.permissioncontroller.permission.ui.widget.SecureButton";
  private final LayoutInflater original;
  private final LayoutInflater isolated;

  PermissionGrantInflater(LayoutInflater original, LayoutInflater isolated) {
    super(isolated, isolated.getContext());
    this.original = original;
    this.isolated = isolated;
  }

  @Override public LayoutInflater cloneInContext(Context context) {
    return original.cloneInContext(context);
  }

  @Override public View inflate(int resource, ViewGroup parent, boolean attach) {
    // Only replace a detached grant root. The caller must never see two attached
    // trees or have to rerun the handler if its APK lacks compatible resources.
    if (parent == null && !attach) {
      try {
        Resources res = getContext().getResources();
        Resources source = original.getContext().getResources();
        String name = source.getResourceName(resource);
        String target = nativeLayout(name);
        if (target != null) {
          int id = res.getIdentifier(target, "layout", PACKAGE);
          if (id != 0) {
            View root = isolated.inflate(id, null, false);
            if (compatible(root, source, resource, target)) return root;
          }
        }
      } catch (IOException | XmlPullParserException | RuntimeException | LinkageError unavailable) {
        // Fall through to the exact original inflater, layout and theme.
      }
    }
    return original.inflate(resource, parent, attach);
  }

  static String nativeLayout(String name) {
    String prefix = PACKAGE + ":layout/";
    if (!name.startsWith(prefix)) return null;
    String entry = name.substring(prefix.length());
    if (entry.startsWith("oplus_")) entry = entry.substring("oplus_".length());
    return switch (entry) {
      case "grant_permissions", "grant_permissions_expressive", "grant_permissions_material3",
          "grant_permissions_new_location_design" -> entry;
      default -> null;
    };
  }

  private static View find(View root, String name) {
    int id = root.getResources().getIdentifier(name, "id", PACKAGE);
    return id == 0 ? null : root.findViewById(id);
  }

  private static boolean compatible(View root, Resources source, int requested, String target)
      throws IOException, XmlPullParserException {
    if (!(root instanceof ViewGroup)
        || !(find(root, "grant_singleton") instanceof LinearLayout)
        || !(find(root, "grant_dialog") instanceof ViewGroup)
        || !(find(root, "permission_message") instanceof TextView)
        || !(find(root, "detail_message") instanceof TextView)
        || !(find(root, "permission_icon") instanceof ImageView)
        || find(root, "permission_rationale_container") == null
        || !(find(root, "permission_rationale_message") instanceof TextView)
        || !secure(find(root, "permission_allow_button"))
        || !secure(find(root, "permission_deny_button"))) return false;

    // The two location designs use different classes for the same view IDs.
    boolean location = target.equals("grant_permissions_new_location_design");
    Class<?> single = location ? RadioButton.class : ImageView.class;
    if (find(root, "permission_location_accuracy") == null
        || find(root, "permission_location_accuracy_radio_container") == null
        || !(find(root, location ? "permission_location_accuracy_radio_group"
            : "permission_location_accuracy_radio_container") instanceof RadioGroup)
        || !(find(root, "permission_location_accuracy_radio_fine") instanceof RadioButton)
        || !(find(root, "permission_location_accuracy_radio_coarse") instanceof RadioButton)
        || !single.isInstance(find(root, "permission_location_accuracy_fine_only"))
        || !single.isInstance(find(root, "permission_location_accuracy_coarse_only"))) return false;

    // Use the host's actual button IDs, including any new grant choices. Read the
    // original XML without constructing a second set of views or listeners.
    try (XmlResourceParser xml = source.getLayout(requested)) {
      int buttons = 0;
      while (xml.next() != XmlResourceParser.END_DOCUMENT) {
        if (xml.getEventType() != XmlResourceParser.START_TAG || !xml.getName().endsWith("SecureButton"))
          continue;
        int id = xml.getAttributeResourceValue("http://schemas.android.com/apk/res/android", "id", 0);
        if (id == 0 || !secure(root.findViewById(id))) return false;
        buttons++;
      }
      return buttons > 0;
    }
  }

  private static boolean secure(View button) {
    return button instanceof Button && SECURE_BUTTON.equals(button.getClass().getName());
  }
}
