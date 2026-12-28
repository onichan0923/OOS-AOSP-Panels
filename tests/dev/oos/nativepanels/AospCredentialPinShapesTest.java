package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AospCredentialPinShapesTest {
  private static final class Adapter {
    List<String> shapes = List.of("flower", "star", "square");
  }

  private static final class Controller {
    long mPinLength = -1;
  }

  @Test public void autoConfirmRequiresAnOwnedControllerAndKnownEligibleLength() throws Exception {
    var feature = new AospPinAutoConfirm();
    Reflect.field(AospPinAutoConfirm.class, "length").set(feature, Reflect.field(Controller.class, "mPinLength"));
    feature.ready = true;
    Controller controller = new Controller();
    controller.mPinLength = 6;
    assertFalse(feature.eligible(controller));
    feature.track(controller);
    for (int length : new int[]{-1, 0, 4, 5, 6, 7, 8}) {
      controller.mPinLength = length;
      assertEquals(length >= 6, feature.eligible(controller));
    }
    assertFalse(feature.eligible(new Object()));
  }

  private static final class Regular extends View {
    final Adapter mPinShapeAdapter = new Adapter();
    Regular(Activity activity) { super(activity); }
  }

  private final AospPinShapes rotation = new AospPinShapes();
  private Activity activity;
  private FrameLayout entry;
  private Regular regular;

  @Before public void prepare() throws Exception {
    activity = Robolectric.buildActivity(Activity.class).setup().visible().get();
    entry = new FrameLayout(activity);
    regular = new Regular(activity);
    entry.addView(regular);
    activity.setContentView(entry);
    rotation.resolve(Regular.class, Adapter.class);
    rotation.track(entry);
  }

  private Object draw(Adapter target, int position) throws Throwable {
    return rotation.lookup((XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getThisObject" -> target;
          case "proceed" -> {
            int index = args == null ? position : (int) ((Object[]) args[0])[0];
            yield target.shapes.get(index);
          }
          default -> throw new AssertionError(method);
        }));
  }

  @Test public void reusingAPositionAdvancesThroughTheExistingShuffleAndWraps() throws Throwable {
    Adapter adapter = regular.mPinShapeAdapter;
    assertEquals("flower", draw(adapter, 0));
    assertEquals("star", draw(adapter, 0));
    rotation.track(entry);
    assertEquals("square", draw(adapter, 1));
    assertEquals("flower", draw(adapter, 1));
    assertEquals(List.of("flower", "star", "square"), adapter.shapes);
  }

  @Test public void hintingAndOtherScreensKeepTheirPositionsWithoutConsumingAShape() throws Throwable {
    Adapter adapter = regular.mPinShapeAdapter;
    assertEquals("flower", draw(adapter, 0));
    Adapter unrelated = new Adapter();
    assertEquals("square", draw(unrelated, 2));
    entry.removeAllViews();
    entry.addView(new View(activity));
    assertEquals("flower", draw(adapter, 0));
    assertEquals("flower", draw(adapter, 0));
    entry.removeAllViews();
    entry.addView(regular);
    entry.setVisibility(View.GONE);
    assertEquals("flower", draw(adapter, 0));
    entry.setVisibility(View.VISIBLE);
    assertEquals("star", draw(adapter, 0));
  }
}
