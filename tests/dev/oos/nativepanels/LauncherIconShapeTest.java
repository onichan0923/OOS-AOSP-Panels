package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.ComponentName;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Process;
import android.view.View;
import android.widget.RadioButton;
import androidx.appcompat.app.AlertDialog;
import io.github.libxposed.api.XposedInterface;
import java.io.File;
import java.nio.file.Files;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LauncherIconShapeTest {
  private final Context app = RuntimeEnvironment.getApplication();

  private static Bitmap render(Drawable drawable) {
    Bitmap output = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
    drawable.setBounds(0, 0, 100, 100);
    drawable.draw(new Canvas(output));
    return output;
  }

  @Test public void presetsHaveDistinctMasksAndNoSystemOverride() {
    assertNull(LauncherIconShape.SYSTEM.mask());
    assertEquals(LauncherIconShape.SYSTEM, LauncherIconShape.parse("future"));
    assertEquals(LauncherIconShape.SYSTEM, LauncherIconShape.read(app));
    assertEquals(LauncherIconShape.values().length, app.getResources().getStringArray(R.array.launcher_shapes).length);
    List<Bitmap> previous = new ArrayList<>();
    AdaptiveIconDrawable original = new AdaptiveIconDrawable(new ColorDrawable(Color.RED), new ColorDrawable(Color.BLUE));
    for (LauncherIconShape shape : LauncherIconShape.values()) {
      if (shape == LauncherIconShape.SYSTEM) continue;
      Bitmap output = render(LauncherIconMask.apply(original, shape.mask()));
      assertEquals(shape.name(), Color.BLUE, output.getPixel(50, 50));
      assertEquals(shape.name(), shape == LauncherIconShape.SQUARE ? 255 : 0, Color.alpha(output.getPixel(0, 0)));
      for (Bitmap other : previous) assertFalse(shape.name(), other.sameAs(output));
      previous.add(output);
    }
    assertTrue(original.getBounds().isEmpty());
  }

  public static class IconConfig {
    final Path shared = LauncherIconShape.SQUARE.mask();
  }

  public static class LocalIcon extends AdaptiveIconDrawable {
    final IconConfig config;
    Path raw;
    Path scaled;

    public LocalIcon(Drawable background, Drawable foreground, IconConfig config) {
      super(background, foreground);
      this.config = config;
      raw = config.shared;
      scaled = new Path(raw);
    }

    @Override public Path getIconMask() { return raw; }
  }

  @Test public void nativeLauncherGetsItsOwnDrawableWithoutChangingTheSharedMask() {
    IconConfig config = new IconConfig();
    LocalIcon original = new LocalIcon(new ColorDrawable(Color.RED), null, config);
    LocalIcon shaped = (LocalIcon) LauncherIconMask.apply(original, LauncherIconShape.CIRCLE.mask());
    assertNotSame(original, shaped);
    assertNotSame(original.getBackground(), shaped.getBackground());
    assertSame(config, shaped.config);
    assertSame(config.shared, original.getIconMask());
    assertTrue(original.getIconMask().isRect(new RectF()));
    assertFalse(shaped.getIconMask().isRect(new RectF()));
  }

  // OPlus wraps even non-adaptive artwork. Its ConstantState carries the sizing policy
  // and its raw mask is mapped onto the icon when BitmapUtils sets the output bounds.
  private static final class ConfiguredIcon extends AdaptiveIconDrawable {
    final Path raw;
    final Path clip = new Path();
    final boolean shareMask;

    ConfiguredIcon(Path shared) {
      super(new ColorDrawable(Color.WHITE), new ColorDrawable(Color.RED));
      shareMask = shared != null;
      raw = shareMask ? shared : LauncherIconShape.SQUARE.mask();
    }

    @Override public Path getIconMask() { return raw; }
    @Override public ConstantState getConstantState() {
      return new ConstantState() {
        @Override public Drawable newDrawable() { return new ConfiguredIcon(shareMask ? raw : null); }
        @Override public int getChangingConfigurations() { return 0; }
      };
    }
    @Override protected void onBoundsChange(Rect bounds) {
      Matrix scale = new Matrix();
      scale.setScale(bounds.width() / LauncherIconShape.SIZE, bounds.height() / LauncherIconShape.SIZE);
      raw.transform(scale, clip);
      getBackground().setBounds(bounds);
      Rect art = new Rect(bounds);
      art.inset(bounds.width() / 5, bounds.height() / 4);
      getForeground().setBounds(art);
    }
    @Override public void draw(Canvas canvas) {
      int saved = canvas.save();
      canvas.clipPath(clip);
      getBackground().draw(canvas);
      getForeground().draw(canvas);
      canvas.restoreToCount(saved);
    }
  }

  @Test public void changingTheMaskPreservesConfiguredArtworkSizeAndPosition() {
    ConfiguredIcon original = new ConfiguredIcon(null);
    Bitmap before = render(original);
    for (LauncherIconShape shape : List.of(LauncherIconShape.CIRCLE, LauncherIconShape.SQUIRCLE)) {
      Drawable shaped = LauncherIconMask.apply(original, shape.mask());
      Bitmap after = render(shaped);
      assertEquals(0, Color.alpha(after.getPixel(0, 0)));
      for (int i = 0; i < 100; i++) {
        assertEquals(before.getPixel(i, 50) == Color.RED, after.getPixel(i, 50) == Color.RED);
        assertEquals(before.getPixel(50, i) == Color.RED, after.getPixel(50, i) == Color.RED);
      }
    }
    assertTrue(original.getIconMask().isRect(new RectF()));
    assertTrue(before.sameAs(render(original)));
  }

  @Test public void sharedVendorMasksAreLeftAlone() {
    ConfiguredIcon original = new ConfiguredIcon(LauncherIconShape.SQUARE.mask());
    assertSame(original, LauncherIconMask.apply(original, LauncherIconShape.CIRCLE.mask()));
    assertTrue(original.getIconMask().isRect(new RectF()));
  }

  @Test public void adaptiveArtworkKeepsFrameworkInsets() {
    AdaptiveIconDrawable original = new AdaptiveIconDrawable(new ColorDrawable(Color.WHITE),
        new InsetDrawable(new ColorDrawable(Color.RED), 45));
    Bitmap before = render(original);
    Bitmap after = render(LauncherIconMask.apply(original, LauncherIconShape.SQUARE.mask()));
    assertEquals(Color.WHITE, after.getPixel(0, 0));
    assertEquals(Color.RED, after.getPixel(50, 50));
    for (int x = 1; x < 99; x++) assertEquals(before.getPixel(x, 50), after.getPixel(x, 50));
  }

  @Test public void unknownLauncherDrawableKeepsItsOwnRenderer() {
    AdaptiveIconDrawable original = new AdaptiveIconDrawable(new ColorDrawable(Color.RED), null) {};
    assertSame(original, LauncherIconMask.apply(original, LauncherIconShape.CIRCLE.mask()));
  }

  private interface Next { Object invoke(Object[] args) throws Throwable; }

  private XposedInterface.Chain chain(Object arg, Next next) {
    return (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getArg" -> arg;
          case "getArgs" -> List.of(arg, 100, 100, false);
          case "proceed" -> next.invoke(args == null ? null : (Object[]) args[0]);
          default -> throw new AssertionError(method);
        });
  }

  @Test public void onlyAdaptiveActivityIconsInsideTheLoadAreReplaced() throws Throwable {
    LauncherIconSource source = new LauncherIconSource(app.getCacheDir());
    ComponentName component = new ComponentName("sample", "Main");
    Drawable flat = new ColorDrawable(Color.GREEN);
    Drawable adaptive = new AdaptiveIconDrawable(flat, null);
    var render = chain(adaptive, args -> args == null ? adaptive : args[0]);
    var load = chain(component, args -> source.renderIcon(render));
    assertSame(adaptive, source.loadIcon(load, app, Process.myUserHandle(), component, null));
    source.setShape(LauncherIconShape.CIRCLE, true);
    assertNotSame(adaptive, source.loadIcon(load, app, Process.myUserHandle(), component, null));
    assertSame(adaptive, source.renderIcon(render));
    var other = chain(component, args -> source.renderIcon(chain(flat, params -> params == null ? flat : params[0])));
    assertSame(flat, source.loadIcon(other, app, Process.myUserHandle(), component, null));
    source.setShape(LauncherIconShape.SYSTEM, true);
    assertSame(adaptive, source.loadIcon(load, app, Process.myUserHandle(), component, null));
  }

  private record UxConfig(int size, int foreground, Path mask, boolean platform, boolean adaptive) {
    public int getCustomIconSize() { return size; }
    public int getCustomIconFgSize() { return foreground; }
    public float getScalePercent() { return size / 180f; }
    public float getForegroundScalePercent() { return (float)foreground / size; }
    public boolean getIsPlatformDrawable() { return platform; }
    public boolean getIsAdaptiveIconDrawable() { return adaptive; }
  }

  private static final class UxExtension {
    UxConfig mConfig;
    boolean changeSize;
    UxExtension(UxConfig config) { mConfig = config; }
    public void buildAdaptiveIconDrawable(Resources res, int size, int fg, Path mask,
        boolean platform, boolean adaptive) {
      mConfig = new UxConfig(size, changeSize ? size : fg, mask, platform, adaptive);
    }
  }

  private interface Wrapped {
    UxExtension getAdaptiveIconDrawableExt();
    Wrapped getWrapper();
  }

  private static final class UxIcon extends AdaptiveIconDrawable implements Wrapped {
    @Override public Wrapped getWrapper() { return this; }
    @Override public UxExtension getAdaptiveIconDrawableExt() { return mIconDrawableExt; }
    final UxExtension mIconDrawableExt;
    UxIcon(UxConfig config) {
      super(new ColorDrawable(Color.WHITE), new ColorDrawable(Color.RED));
      mIconDrawableExt = new UxExtension(config);
    }
    @Override public ConstantState getConstantState() {
      return new ConstantState() {
        @Override public Drawable newDrawable() {
          UxIcon next = new UxIcon(mIconDrawableExt.mConfig);
          next.mIconDrawableExt.changeSize = mIconDrawableExt.changeSize;
          return next;
        }
        @Override public int getChangingConfigurations() { return 0; }
      };
    }
    @Override public Path getIconMask() { return new Path(mIconDrawableExt.mConfig.mask()); }
  }

  @Test public void uxRendererRebuildsTheCopyEvenWhenThePublicMaskIsASnapshot() throws Exception {
    var renderer = new OplusIconMask(UxIcon.class, UxExtension.class);
    var original = new UxConfig(135, 88, LauncherIconShape.SQUARE.mask(), true, false);
    var source = new UxIcon(original);
    Path mask = LauncherIconShape.CIRCLE.mask();
    UxIcon result = (UxIcon) renderer.copy(source, app.getResources(), mask);
    assertNotSame(source, result);
    UxConfig config = result.mIconDrawableExt.mConfig;
    assertEquals(135, config.size());
    assertEquals(88, config.foreground());
    assertTrue(config.platform());
    assertFalse(config.adaptive());
    assertNotSame(mask, config.mask());
    assertFalse(config.mask().isRect(new RectF()));
    assertSame(original, source.mIconDrawableExt.mConfig);
    assertTrue(original.mask().isRect(new RectF()));
    var wrapper = new OplusIconMask(Wrapped.class, UxExtension.class);
    assertNotNull(wrapper.copy(source, app.getResources(), mask));
    source.mIconDrawableExt.changeSize = true;
    assertNull(renderer.copy(source, app.getResources(), mask));
  }

  @Test public void classicPresetBitmapIsClippedOnceBeforeBadgesWithoutZoomOrEditingSource() throws Throwable {
    File choices = Files.createTempDirectory(app.getCacheDir().toPath(), "stock").toFile();
    String pkg = "com.android.settings";
    var source = new LauncherIconSource(choices, (res, component) -> pkg.equals(component.getPackageName()));
    Bitmap flat = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
    flat.setDensity(420);
    flat.eraseColor(Color.WHITE);
    flat.setPixel(26, 60, Color.RED);
    var tile = new BitmapDrawable(app.getResources(), flat);
    var render = chain(tile, args -> flat);
    ComponentName stock = new ComponentName(pkg, "Settings");
    ComponentName thirdParty = new ComponentName("other", "Activity");
    var load = chain(stock, args -> source.renderIcon(render));
    assertSame(flat, source.loadIcon(load, app, Process.myUserHandle(), stock, null));
    source.setShape(LauncherIconShape.CIRCLE, true);
    Bitmap result = (Bitmap) source.loadIcon(load, app, Process.myUserHandle(), stock, null);
    assertNotSame(flat, result);
    assertEquals(420, result.getDensity());
    assertEquals(120, result.getWidth());
    assertEquals(0, Color.alpha(result.getPixel(0, 0)));
    assertEquals(Color.RED, result.getPixel(26, 60));
    assertEquals(Color.WHITE, flat.getPixel(0, 0));
    assertTrue(source.setShape(LauncherIconShape.CIRCLE, false));
    assertSame(flat, source.loadIcon(load, app, Process.myUserHandle(), stock, null));
    assertTrue(source.setShape(LauncherIconShape.CIRCLE, true));
    assertSame(flat, source.renderIcon(render));
    assertSame(flat, source.loadIcon(load, app, Process.myUserHandle(), thirdParty, null));
    assertTrue(new File(choices, pkg + ".cfg").createNewFile());
    assertSame(flat, source.loadIcon(load, app, Process.myUserHandle(), stock, null));
    flat.setPixel(60, 0, 0);
    assertSame(flat, OplusIconMask.clipPreset(flat, LauncherIconShape.CIRCLE.mask()));
  }

  @Test public void excludingPresetsStillShapesAdaptiveThirdPartyAndIndividuallyEditedIcons() throws Throwable {
    File choices = Files.createTempDirectory(app.getCacheDir().toPath(), "preset").toFile();
    var stock = new ComponentName("com.android.settings", "Settings");
    var source = new LauncherIconSource(choices, (res, component) -> stock.equals(component));
    var icon = new AdaptiveIconDrawable(new ColorDrawable(Color.GREEN), null);
    var render = chain(icon, args -> args == null ? icon : args[0]);
    var load = chain(stock, args -> source.renderIcon(render));
    source.initialShape(LauncherIconShape.CIRCLE, false);
    assertSame(icon, source.loadIcon(load, app, Process.myUserHandle(), stock, null));
    assertNotSame(icon, source.loadIcon(load, app, Process.myUserHandle(), new ComponentName("other", "Main"), null));
    assertTrue(new File(choices, stock.getPackageName() + ".cfg").createNewFile());
    assertNotSame(icon, source.loadIcon(load, app, Process.myUserHandle(), stock, null));
  }

  @Test public void transparentPresetArtworkNeverGetsAnInventedBackground() throws Throwable {
    File choices = Files.createTempDirectory(app.getCacheDir().toPath(), "transparent").toFile();
    var source = new LauncherIconSource(choices, (res, component) -> true);
    var component = new ComponentName("com.oplus.camera", "Main");
    source.setShape(LauncherIconShape.COOKIE_7, true);
    for (int radius : new int[]{30, 60}) {
      Bitmap original = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888);
      new Canvas(original).drawCircle(60, 60, radius, new android.graphics.Paint());
      original.setPixel(60, 60, Color.TRANSPARENT);
      var tile = new BitmapDrawable(app.getResources(), original);
      var render = chain(tile, args -> original);
      var load = chain(component, args -> source.renderIcon(render));
      var result = (Bitmap) source.loadIcon(load, app, Process.myUserHandle(), component, null);
      assertEquals(0, Color.alpha(result.getPixel(60, 60)));
      assertEquals(0, Color.alpha(result.getPixel(3, 3)));
      if (radius == 30) assertSame(original, result);
    }
  }

  private static AlertDialog picker(MainActivity activity) {
    View row = activity.getWindow().getDecorView().findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE);
    assertTrue(row.isEnabled());
    row.performClick();
    return (AlertDialog)ShadowDialog.getLatestDialog();
  }

  private static void assertSelection(AlertDialog dialog, LauncherIconShape selected) {
    assertTrue(dialog.isShowing());
    assertEquals(selected == LauncherIconShape.SYSTEM, dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isSelected());
    String[] labels = dialog.getContext().getResources().getStringArray(R.array.launcher_shapes);
    for (LauncherIconShape shape : LauncherIconShape.values()) {
      if (shape == LauncherIconShape.SYSTEM) continue;
      RadioButton choice = dialog.getWindow().getDecorView().findViewWithTag(shape);
      assertEquals(labels[shape.ordinal()], choice.getContentDescription());
      assertEquals(shape == selected, choice.isChecked());
    }
  }

  @Test public void pickerWorksWithoutPaletteRefreshAndRestoresSystem() {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      screen.get().getWindow().getDecorView().findViewWithTag(SettingsPage.LAUNCHER).performClick();
      ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
      var presets = (android.widget.CompoundButton) screen.get().getWindow().getDecorView()
          .findViewWithTag(CombinedQsSettings.LAUNCHER_PRESETS);
      assertTrue(presets.isChecked());
      assertFalse(presets.isShown());
      for (LauncherIconShape shape : List.of(LauncherIconShape.SQUIRCLE, LauncherIconShape.SYSTEM, LauncherIconShape.ARCH)) {
        LauncherIconShape previous = LauncherIconShape.read(app);
        AlertDialog dialog = picker(screen.get());
        assertSelection(dialog, previous);
        if (shape == LauncherIconShape.SYSTEM) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        else dialog.getWindow().getDecorView().findViewWithTag(shape).performClick();
        assertSelection(dialog, shape);
        assertEquals(previous, LauncherIconShape.read(app));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertFalse(dialog.isShowing());
        assertEquals(shape != LauncherIconShape.SYSTEM, presets.isShown());
        assertEquals(shape != LauncherIconShape.SYSTEM, presets.isEnabled());
        if (shape == LauncherIconShape.SQUIRCLE) presets.performClick();
        assertFalse(presets.isChecked());
        assertFalse(CombinedQsSettings.enabled(app, CombinedQsSettings.LAUNCHER_PRESETS));
        assertFalse(CombinedQsSettings.enabled(app, CombinedQsSettings.SYSTEM_ICON_MASK));
        assertEquals(shape, LauncherIconShape.read(app));
        assertFalse(CombinedQsSettings.enabled(app, CombinedQsSettings.LAUNCHER_ICONS));
        assertEquals(shape == LauncherIconShape.SYSTEM,
            ((PanelApplication) app).launcherScope().state() == OptionalSettingsScope.State.OFF);
      }
    }
  }

  @Test public void cancelAndDismissDiscardAllPendingSelections() {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      AlertDialog dialog = picker(screen.get());
      for (LauncherIconShape shape : LauncherIconShape.values()) {
        if (shape == LauncherIconShape.SYSTEM) continue;
        dialog.getWindow().getDecorView().findViewWithTag(shape).performClick();
        assertSelection(dialog, shape);
      }
      dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(dialog.isShowing());
      dialog = picker(screen.get());
      assertSelection(dialog, LauncherIconShape.SYSTEM);
      dialog.getWindow().getDecorView().findViewWithTag(LauncherIconShape.ARCH).performClick();
      dialog.cancel();
      ShadowLooper.idleMainLooper();
      assertEquals(LauncherIconShape.SYSTEM, LauncherIconShape.read(app));
      assertEquals(OptionalSettingsScope.State.OFF, ((PanelApplication)app).launcherScope().state());
    }
  }

  @Test public void rotationKeepsOnlyThePendingChoiceUntilSaved() {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      picker(screen.get()).getWindow().getDecorView().findViewWithTag(LauncherIconShape.COOKIE_7).performClick();
      screen.recreate();
      ShadowLooper.idleMainLooper();
      AlertDialog restored = (AlertDialog)ShadowDialog.getLatestDialog();
      assertSelection(restored, LauncherIconShape.COOKIE_7);
      assertEquals(LauncherIconShape.SYSTEM, LauncherIconShape.read(app));
      restored.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertEquals(LauncherIconShape.COOKIE_7, LauncherIconShape.read(app));
    }
  }
}
