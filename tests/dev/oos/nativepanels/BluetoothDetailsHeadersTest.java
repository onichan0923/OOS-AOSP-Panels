package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public class BluetoothDetailsHeadersTest {
  private final Activity activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
  private final LinearLayout page = new LinearLayout(activity);
  private final BluetoothDetailsHeaders headers = new BluetoothDetailsHeaders();
  private final Screen screen = new Screen();
  private final Map<String, Integer> ids = new HashMap<>();
  private int id(String name) { return ids.computeIfAbsent(name, key -> View.generateViewId()); }

  // LayoutPreference retains its root even when RecyclerView detaches the row.
  public static final class Screen {
    private final Map<String, Preference> preferences = new HashMap<>();
    public Preference findPreference(CharSequence key) { return preferences.get(key.toString()); }
  }

  public record Preference(View root) {
    public View findViewById(int id) { return root.findViewById(id); }
  }

  public static final class SubDevice extends LinearLayout {
    int battery = -1;
    Drawable image;
    SubDevice(Activity activity) { super(activity); }
    public int getBatteryLevel() { return battery; }
    public Drawable getImage() { return image; }
  }

  private <T extends View> T add(LinearLayout parent, T view, String name) {
    view.setId(id(name));
    parent.addView(view);
    return view;
  }

  private LinearLayout preference(String key) {
    LinearLayout header = add(page, new LinearLayout(activity), "entity_header");
    header.setOrientation(LinearLayout.VERTICAL);
    screen.preferences.put(key, new Preference(header));
    return header;
  }

  private void bind() {
    headers.bind(screen, this::id);
    activity.setContentView(page);
  }

  private void draw() {
    page.getViewTreeObserver().dispatchOnPreDraw();
  }

  @Test public void generalHidesOnlyTheRepeatedEmptyIconAndTracksConnectionChanges() {
    LinearLayout header = preference("general_bluetooth_device_header");
    header.setPadding(16, 24, 16, 16);
    ImageView main = add(header, new ImageView(activity), "bt_header_icon");
    main.setLayoutParams(new LinearLayout.LayoutParams(72, 72));
    TextView summary = add(header, new TextView(activity), "bt_header_connection_summary");
    ImageView empty = add(header, new ImageView(activity), "bt_header_icon");
    ImageView loaded = add(header, new ImageView(activity), "bt_header_icon");
    loaded.setImageDrawable(new ColorDrawable(0xff123456));
    TextView other = add(header, new TextView(activity), "other");
    other.setText("Hidden by Settings");
    other.setVisibility(View.GONE);
    Space space = add(page, new Space(activity), "hearing_aid_space_layout");
    space.setLayoutParams(new LinearLayout.LayoutParams(-1, 8));
    bind();

    assertEquals(View.VISIBLE, main.getVisibility());
    assertEquals(72, main.getLayoutParams().width);
    assertEquals(24, header.getPaddingTop());
    assertEquals(8, space.getLayoutParams().height);
    assertEquals(View.GONE, empty.getVisibility());
    assertEquals(View.VISIBLE, loaded.getVisibility());
    assertEquals(View.GONE, other.getVisibility());
    assertEquals(View.GONE, summary.getVisibility());
    summary.setText("接続済み");
    assertEquals(View.VISIBLE, summary.getVisibility());
    summary.setText((CharSequence)null);
    assertEquals(View.GONE, summary.getVisibility());
    summary.setText("Connected");
    assertEquals(View.VISIBLE, summary.getVisibility());
    assertEquals(View.GONE, empty.getVisibility());
  }

  @Test public void leAudioAndOtherPreferencesKeepTheirOwnVisibilityAndSizes() {
    LinearLayout header = preference("le_audio_bluetooth_device_header");
    ImageView icon = add(header, new ImageView(activity), "entity_header_icon");
    icon.setLayoutParams(new LinearLayout.LayoutParams(72, 72));
    TextView status = add(header, new TextView(activity), "entity_header_summary");
    bind();
    assertEquals(72, icon.getLayoutParams().width);
    assertEquals(View.VISIBLE, status.getVisibility());
  }

  @Test public void advancedSupportsLateInflationSingleEarZeroPercentAndReconnect() {
    LinearLayout header = preference("advanced_bluetooth_device_header");
    TextView status = add(header, new TextView(activity), "entity_header_summary");
    LinearLayout row = add(header, new LinearLayout(activity), "bluetooth_entities_container");
    bind();
    LinearLayout slots = new LinearLayout(activity);
    row.addView(slots);
    SubDevice left = add(slots, new SubDevice(activity), "layout_left");
    SubDevice middle = add(slots, new SubDevice(activity), "layout_middle");
    SubDevice right = add(slots, new SubDevice(activity), "layout_right");
    left.setVisibility(View.GONE);
    right.setVisibility(View.GONE);
    draw();
    assertEquals(View.GONE, status.getVisibility());
    assertEquals(View.GONE, row.getVisibility());

    status.setText("有効");
    assertEquals(View.VISIBLE, status.getVisibility());
    draw();
    assertEquals(View.GONE, row.getVisibility());
    left.setVisibility(View.VISIBLE);
    left.battery = 0;
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
    middle.battery = 72;
    right.battery = 80;
    right.setVisibility(View.VISIBLE);
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());

    status.setText("");
    left.setVisibility(View.GONE);
    right.setVisibility(View.GONE);
    middle.battery = -1;
    middle.image = new ColorDrawable(0xff555555);
    middle.setAlpha(.5f); // Pending artwork from the previous connection.
    draw();
    assertEquals(View.GONE, row.getVisibility());
    assertEquals(View.GONE, status.getVisibility());
    middle.setAlpha(1f);
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
    middle.image = null;
    draw();
    assertEquals(View.GONE, row.getVisibility());
    right.setVisibility(View.VISIBLE);
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());

    right.setVisibility(View.GONE);
    draw();
    assertEquals(View.GONE, row.getVisibility());
    row.removeAllViews();
    row.addView(new View(activity));
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
  }

  @Test public void legacyUsesVisibleBatteryAndImageContentAndRebindsOnReattach() {
    LinearLayout header = preference("advanced_bluetooth_device_header");
    TextView status = add(header, new TextView(activity), "entity_header_summary");
    LinearLayout row = add(header, new LinearLayout(activity), "bluetooth_entities_container");
    LinearLayout slots = new LinearLayout(activity);
    row.addView(slots);
    for (String name : new String[]{"layout_left", "layout_middle", "layout_right"}) {
      LinearLayout slot = add(slots, new LinearLayout(activity), name);
      add(slot, new ImageView(activity), "header_icon");
      add(slot, new TextView(activity), "bt_battery_summary");
      add(slot, new View(activity), "battery_ring").setVisibility(View.GONE);
    }
    bind();
    assertEquals(View.GONE, row.getVisibility());
    TextView battery = row.findViewById(id("bt_battery_summary"));
    battery.setText("82%");
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
    battery.setVisibility(View.GONE);
    View ring = row.findViewById(id("battery_ring"));
    ring.setVisibility(View.VISIBLE);
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
    ring.setVisibility(View.GONE);
    draw();
    assertEquals(View.GONE, row.getVisibility());
    page.removeView(header);
    status.setText("Connected");
    ImageView icon = row.findViewById(id("header_icon"));
    icon.setImageDrawable(new ColorDrawable(0xff123456));
    draw();
    assertEquals(View.GONE, row.getVisibility());
    assertEquals(View.GONE, status.getVisibility());
    headers.bind(screen, this::id);
    page.addView(header);
    assertEquals(View.VISIBLE, status.getVisibility());
    assertEquals(View.VISIBLE, row.getVisibility());
  }

  @Test public void nativeHiddenBatteryRowStaysHiddenEvenWhenCharged() {
    LinearLayout header = preference("advanced_bluetooth_device_header");
    add(header, new TextView(activity), "entity_header_summary");
    LinearLayout row = add(header, new LinearLayout(activity), "bluetooth_entities_container");
    LinearLayout slots = new LinearLayout(activity);
    row.addView(slots);
    for (String name : new String[]{"layout_left", "layout_middle", "layout_right"})
      add(slots, new SubDevice(activity), name).battery = 75;
    row.setVisibility(View.GONE);
    bind();
    draw();
    assertEquals(View.GONE, row.getVisibility());
  }

  @Test public void reorderedPartialSlotsAndSpacersWorkWithoutASummary() {
    LinearLayout header = preference("advanced_bluetooth_device_header");
    LinearLayout row = add(header, new LinearLayout(activity), "bluetooth_entities_container");
    row.addView(new Space(activity));
    LinearLayout group = new LinearLayout(activity);
    row.addView(group);
    add(group, new SubDevice(activity), "layout_right");
    group.addView(new Space(activity));
    SubDevice left = add(group, new SubDevice(activity), "layout_left");
    bind();
    draw();
    assertEquals(View.GONE, row.getVisibility());
    group.removeView(left);
    SubDevice replacement = add(group, new SubDevice(activity), "layout_left");
    replacement.battery = 0;
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
    replacement.battery = -1;
    draw();
    assertEquals(View.GONE, row.getVisibility());
    TextView extra = new TextView(activity);
    extra.setText("Charging");
    group.addView(extra);
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
  }

  @Test public void unknownSlotLayoutKeepsTheStockBatteryRow() {
    LinearLayout header = preference("advanced_bluetooth_device_header");
    add(header, new TextView(activity), "entity_header_summary");
    LinearLayout row = add(header, new LinearLayout(activity), "bluetooth_entities_container");
    row.addView(new View(activity));
    bind();
    draw();
    assertEquals(View.VISIBLE, row.getVisibility());
  }
}
