package one.dot.couiexpressive.hooks.systemui;

import android.text.Editable;
import android.text.TextWatcher;
import java.util.Map;
import java.util.WeakHashMap;

/** Test double for the runtime surface exposed through COE's section label. */
public class NotificationHook {
  public final Map<Object, DrawState> drawStates = new WeakHashMap<>();
  public record DrawState(float[] getCornerRadii) {}

  public boolean enableCustomNotificationMonetBackground = true;
  public String notificationLightMonetColor = "system_accent2_100";
  public String notificationDarkMonetColor = "system_accent3_800";
  public int notificationLightSurfaceAlpha = 155, notificationDarkSurfaceAlpha = 210;

  public class HeaderWatcher implements TextWatcher {
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
    public void onTextChanged(CharSequence s, int start, int before, int count) {}
    public void afterTextChanged(Editable s) {}
    public NotificationHook owner() { return NotificationHook.this; }
  }
}
