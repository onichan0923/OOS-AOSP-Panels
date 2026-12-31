package dev.oos.nativepanels;

import static dev.oos.nativepanels.PermissionControllerHost.ANDROID;
import static dev.oos.nativepanels.PermissionControllerHost.GOOGLE;
import static org.junit.Assert.*;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import dev.oos.nativepanels.PermissionDialogHook.Binding;
import org.junit.Test;

public class PermissionGrantHandlerTest {
  static class Named {
    private Activity mActivity, other;
    public View createView() { return null; }
    public View another() { return null; }
  }

  static class Renamed {
    private Activity c;
    static Activity shared;
    public View f() { return null; }
    public View f(boolean update) { return null; }
    private View helper() { return null; }
    public static View singleton() { return null; }
  }

  static class RenamedMethod {
    private Activity mActivity;
    public ViewGroup anotherName() { return null; }
  }

  static class GrantActivity extends Activity {}

  static class RenamedField {
    GrantActivity owner;
    public View createView() { return null; }
  }

  static class TwoFields {
    Activity a, b;
    public View createView() { return null; }
  }

  static class TwoMethods {
    Activity a;
    public View x() { return null; }
    public View y() { return null; }
  }

  static class WrongSignature {
    Activity mActivity;
    public static View createView() { return null; }
  }

  @Test public void namesTakePrecedenceForBothPackages() throws Exception {
    for (PermissionControllerHost host : PermissionControllerHost.values()) {
      Binding match = Binding.resolve(host, Named.class, Activity.class);
      assertEquals("mActivity", match.activity().getName());
      assertEquals("createView", match.createView().getName());
    }
  }

  @Test public void androidFindsRenamedMembersIndependently() throws Exception {
    Binding match = Binding.resolve(ANDROID, Renamed.class, Activity.class);
    assertEquals("c", match.activity().getName());
    assertEquals(Renamed.class.getDeclaredMethod("f"), match.createView());
    assertNull(match.activity().get(new Renamed()));
    assertEquals("anotherName", Binding.resolve(ANDROID, RenamedMethod.class, Activity.class)
        .createView().getName());
    assertEquals("owner", Binding.resolve(ANDROID, RenamedField.class, GrantActivity.class)
        .activity().getName());
    assertThrows(NoSuchFieldException.class,
        () -> Binding.resolve(ANDROID, RenamedField.class, Activity.class));
  }

  @Test public void googleNeverGuessesAtRenamedTargets() {
    assertThrows(NoSuchFieldException.class, () -> Binding.resolve(GOOGLE, Renamed.class, Activity.class));
    assertThrows(NoSuchMethodException.class, () -> Binding.resolve(GOOGLE, RenamedMethod.class, Activity.class));
  }

  @Test public void ambiguousOrStaticTargetsAreRejected() {
    assertThrows(NoSuchFieldException.class, () -> Binding.resolve(ANDROID, TwoFields.class, Activity.class));
    assertThrows(NoSuchMethodException.class, () -> Binding.resolve(ANDROID, TwoMethods.class, Activity.class));
    assertThrows(NoSuchMethodException.class, () -> Binding.resolve(ANDROID, WrongSignature.class, Activity.class));
  }
}
