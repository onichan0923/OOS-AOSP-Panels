package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.view.InflateException;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import com.android.permissioncontroller.permission.ui.widget.SecureButton;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PermissionGrantInflaterTest {
  private static final String PACKAGE = "com.android.permissioncontroller";
  private static final String PREFIX = PACKAGE + ":layout/";
  private static final int REQUESTED = 100, TARGET = 200;

  @Test public void onlyTheGrantRootHasANativeCounterpart() {
    for (String suffix : new String[]{"", "_expressive", "_material3", "_new_location_design"}) {
      String entry = "grant_permissions" + suffix;
      assertEquals(entry, PermissionGrantInflater.nativeLayout(PREFIX + "oplus_" + entry));
      assertEquals(entry, PermissionGrantInflater.nativeLayout(PREFIX + entry));
    }
    assertNull(PermissionGrantInflater.nativeLayout(PREFIX + "oplus_grant_permission_header_layout"));
    assertNull(PermissionGrantInflater.nativeLayout(PREFIX + "oplus_grant_permissions_unknown"));
    assertNull(PermissionGrantInflater.nativeLayout("other:layout/oplus_grant_permissions"));
    assertNull(PermissionGrantInflater.nativeLayout(PACKAGE + ":id/grant_permissions"));
  }

  @Test public void onlyTheAndroidActivityGetsTheLayoutAdapter() throws Throwable {
    Context app = RuntimeEnvironment.getApplication();
    PermissionDialogInflation scope = new PermissionDialogInflation();
    for (PermissionControllerHost host : PermissionControllerHost.values()) {
      Context activity = new ContextWrapper(app) {
        @Override public String getPackageName() { return host.packageName; }
      };
      LayoutInflater original = LayoutInflater.from(app).cloneInContext(activity);
      LayoutInflater selected = (LayoutInflater)scope.run(activity, app, () -> scope.select(activity, original));
      assertSame(app, selected.getContext());
      assertEquals(host == PermissionControllerHost.ANDROID, selected instanceof PermissionGrantInflater);
      assertSame(original, scope.select(activity, original));
    }
  }

  @Test public void sameButtonIdsAndLocationDesignAreRequiredBeforeBinding() {
    Fixture fixture = new Fixture();
    assertSame(fixture.root, fixture.inflate());
    assertEquals(0, fixture.original.calls);
    fixture.res.entry = "grant_permissions_new_location_design";
    assertSame(fixture.fallback, fixture.inflate());
    fixture.add("permission_location_accuracy_radio_group", new RadioGroup(fixture.context));
    for (String name : new String[]{"fine", "coarse"}) {
      String key = "permission_location_accuracy_" + name + "_only";
      fixture.root.removeView(fixture.root.findViewById(fixture.res.ids.get(key)));
      fixture.add(key, new RadioButton(fixture.context));
    }
    assertSame(fixture.root, fixture.inflate());
    assertEquals(1, fixture.original.calls);
  }

  @Test public void missingOrNonSecureActionsKeepTheOriginalDialog() {
    Fixture fixture = new Fixture();
    String extra = "permission_new_choice_button";
    fixture.res.buttons[2] = fixture.res.id(extra);
    assertSame(fixture.fallback, fixture.inflate());
    fixture.add(extra, new Button(fixture.context));
    assertSame(fixture.fallback, fixture.inflate());
    assertEquals(2, fixture.original.calls);
  }

  @Test public void missingResourcesFailuresAndAttachedInflationsUseTheOriginalOnce() {
    Fixture fixture = new Fixture();
    fixture.res.entry = "unknown";
    assertSame(fixture.fallback, fixture.inflate());
    fixture.res.entry = "grant_permissions_expressive";
    fixture.isolated.result = null;
    assertSame(fixture.fallback, fixture.inflate());
    assertSame(fixture.fallback, fixture.adapter.inflate(REQUESTED, fixture.root, true));
    assertEquals(1, fixture.isolated.calls);
    assertEquals(3, fixture.original.calls);
    fixture.original.result = null;
    assertThrows(InflateException.class, fixture::inflate);
    assertEquals(4, fixture.original.calls);
  }

  private static final class Fixture {
    final Context app = RuntimeEnvironment.getApplication();
    final GrantResources res = new GrantResources(app.getResources());
    final Context context = new ContextWrapper(app) {
      @Override public Resources getResources() { return res; }
    };
    final LinearLayout root = new LinearLayout(context);
    final View fallback = new View(context);
    final FakeInflater original = new FakeInflater(fallback, REQUESTED);
    final FakeInflater isolated = new FakeInflater(root, TARGET);
    final LayoutInflater adapter = new PermissionGrantInflater(original, isolated);

    Fixture() {
      add("grant_singleton", new LinearLayout(context));
      add("grant_dialog", new LinearLayout(context));
      add("permission_icon", new ImageView(context));
      add("permission_rationale_container", new LinearLayout(context));
      for (String key : new String[]{"permission_message", "permission_rationale_message", "detail_message"})
        add(key, new TextView(context));
      add("permission_location_accuracy", new LinearLayout(context));
      add("permission_location_accuracy_radio_container", new RadioGroup(context));
      for (String name : new String[]{"fine", "coarse"}) {
        add("permission_location_accuracy_radio_" + name, new RadioButton(context));
        add("permission_location_accuracy_" + name + "_only", new ImageView(context));
      }
      for (int id : res.buttons) add(id, new SecureButton(context, null));
    }

    void add(String name, View child) { add(res.id(name), child); }
    void add(int id, View child) { child.setId(id); root.addView(child); }
    View inflate() { return adapter.inflate(REQUESTED, null); }
  }

  private static final class FakeInflater extends LayoutInflater {
    final int expected;
    int calls;
    View result;
    FakeInflater(View result, int expected) {
      super(result.getContext());
      this.result = result;
      this.expected = expected;
    }
    @Override public LayoutInflater cloneInContext(Context context) { throw new AssertionError(); }
    @Override public View inflate(int id, ViewGroup parent, boolean attach) {
      assertEquals(expected, id);
      calls++;
      if (result == null) throw new InflateException("unavailable");
      return result;
    }
  }

  private static final class GrantResources extends Resources {
    final Map<String, Integer> ids = new HashMap<>();
    final int[] buttons = {id("permission_allow_button"), id("permission_deny_button"),
        id("permission_allow_one_time_button")};
    String entry = "grant_permissions_expressive";

    GrantResources(Resources base) {
      super(base.getAssets(), base.getDisplayMetrics(), base.getConfiguration());
    }
    int id(String name) { return ids.computeIfAbsent(name, key -> ids.size() + 1); }
    @Override public String getResourceName(int id) { return PREFIX + "oplus_" + entry; }
    @Override public int getIdentifier(String name, String type, String pkg) {
      if (!PACKAGE.equals(pkg)) return 0;
      if ("layout".equals(type)) return entry.equals(name) ? TARGET : 0;
      return ids.getOrDefault(name, 0);
    }
    @Override public XmlResourceParser getLayout(int id) {
      assertEquals(REQUESTED, id);
      int[] index = {-1};
      return (XmlResourceParser)Proxy.newProxyInstance(XmlResourceParser.class.getClassLoader(),
          new Class<?>[]{XmlResourceParser.class}, (proxy, method, args) -> switch (method.getName()) {
            case "next" -> ++index[0] < buttons.length
                ? XmlResourceParser.START_TAG : XmlResourceParser.END_DOCUMENT;
            case "getEventType" -> XmlResourceParser.START_TAG;
            case "getName" -> "com.oplusos.permissioncontroller.permission.ui.widget.OplusSecureButton";
            case "getAttributeResourceValue" -> {
              assertEquals("http://schemas.android.com/apk/res/android", args[0]);
              assertEquals("id", args[1]);
              yield buttons[index[0]];
            }
            case "close" -> null;
            default -> throw new AssertionError(method);
          });
    }
  }
}
