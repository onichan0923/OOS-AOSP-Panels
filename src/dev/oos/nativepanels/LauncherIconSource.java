package dev.oos.nativepanels;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Process;
import android.os.UserHandle;
import io.github.libxposed.api.XposedInterface;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

/** Supplies fresh input to the launcher's existing bitmap sizing, masking and badging code. */
final class LauncherIconSource {
  private static final ComponentName DIALER = ComponentName.unflattenFromString("com.android.contacts/.DialtactsActivityAlias");
  private final File choices;
  private final ThreadLocal<OverrideIcon> drawing = new ThreadLocal<>();
  // A load can cross a preference change. Keep the path and its scope in the same snapshot.
  private record Mask(LauncherIconShape shape, Path path, boolean includePresets) {}
  private record OverrideIcon(ComponentName component, Drawable drawable, Mask mask, Resources resources) {}
  private OplusIconMask uxMask;
  interface Presets { boolean matches(Resources resources, ComponentName component) throws ReflectiveOperationException; }
  private Presets presets;
  private volatile Mask mask = new Mask(LauncherIconShape.SYSTEM, null, true);
  private record Target(UserHandle user, ComponentName component) {}
  private volatile String palette;
  private volatile Set<Target> evictions;

  LauncherIconSource(File choices) { this(choices, null); }
  LauncherIconSource(File choices, Presets presets) { this.choices = choices; this.presets = presets; }

  LauncherIconShape shape() { return mask.shape; }

  String bitmapKey() {
    Mask current = mask;
    if (current.shape == LauncherIconShape.SYSTEM) return current.shape.cacheKey();
    // Keep existing cache entries for users who already shaped preset icons.
    return current.shape.cacheKey() + (current.includePresets ? "_ux_mask" : "_ux_mask_no_presets");
  }

  void initialShape(LauncherIconShape next, boolean includePresets) {
    mask = new Mask(next, next.mask(), includePresets);
  }

  boolean setShape(LauncherIconShape next, boolean includePresets) {
    if (mask.shape == next && (next == LauncherIconShape.SYSTEM || mask.includePresets == includePresets))
      return false;
    // OPlus retains the source drawable separately from Launcher3's bitmap cache.
    // Evict only on a live change, not on every cold start with the same mask.
    evictions = new HashSet<>();
    initialShape(next, includePresets);
    return true;
  }

  void setPalette(String signature) {
    if (java.util.Objects.equals(signature, palette)) return;
    palette = signature;
    if (signature != null) evictions = new HashSet<>();
  }

  boolean hasEdits() {
    String[] files = choices.list((dir, name) -> name.endsWith(".cfg"));
    return files != null && files.length != 0;
  }

  Drawable edited(Context context, ComponentName component) {
    // OOS saves both a flattened PNG and the original pack/resource pair.
    File file = choiceFile(component);
    if (!file.isFile()) return null;
    Properties choice = new Properties();
    try (FileInputStream in = new FileInputStream(file)) {
      choice.load(in);
      String pack = choice.getProperty("chosse_icon_pack_name", "");
      String resource = choice.getProperty("choose_drawable_res_name", "");
      if (pack.isEmpty() || resource.isEmpty()) return null;
      Context packContext = context.createPackageContext(pack, 0);
      Resources res = packContext.getResources();
      int id = res.getIdentifier(resource, "drawable", pack);
      if (id == 0 || !pack.equals(res.getResourcePackageName(id))
          || !"drawable".equals(res.getResourceTypeName(id))) return null;
      return res.getDrawable(id, packContext.getTheme());
    } catch (IOException | PackageManager.NameNotFoundException | RuntimeException missingChoice) {
      return null;
    }
  }

  private File choiceFile(ComponentName component) {
    String name = (DIALER.equals(component) ? "dialer_" : "") + component.getPackageName();
    return new File(choices, name + ".cfg");
  }

  void install(ModuleEntry module, ClassLoader loader, LauncherIconRefresh.OosIcons icons)
      throws ReflectiveOperationException {
    Method load = Reflect.method(loader.loadClass("com.android.launcher3.icons.OplusLauncherActivityCachingLogic"),
        "loadIcon", Context.class, LauncherActivityInfo.class);
    Method clear = cacheEviction(loader);
    try { module.deoptimize(load); }
    catch (RuntimeException | LinkageError ignored) { /* Still hook the actual load method. */ }
    module.installPart("launcher-ux-mask", () -> uxMask = new OplusIconMask(loader));
    module.installPart("launcher-preset-icons", () -> {
      Method preset = Reflect.method(loader.loadClass("android.app.OplusUxIconAppCheckUtils"),
          "isPresetApp", Resources.class, String.class);
      Method dynamic = Reflect.method(loader.loadClass("com.android.launcher3.shortcuts.NoBadgeShortcutHelper"),
          "isDynamicComponent", ComponentName.class);
      presets = (res, component) -> icons.classic(res.getConfiguration())
          && Boolean.TRUE.equals(preset.invoke(null, res, component.getPackageName()))
          && Boolean.FALSE.equals(dynamic.invoke(null, component));
    });
    module.installPart("launcher-icon-shape", () -> {
      Method render = Reflect.method(loader.loadClass("com.oplus.basecommon.util.BitmapUtils"),
          "drawable2Bitmap", Drawable.class, int.class, int.class, boolean.class);
      module.hook(render).setId("native-panels:launcher-icon-shape").intercept(this::renderIcon);
    });
    module.installPart("edited-launcher-icon", () -> {
      Method getActivityIcon = Reflect.method(loader.loadClass("android.app.ApplicationPackageManager"),
          "getActivityIcon", ComponentName.class);
      module.hook(getActivityIcon).setId("native-panels:edited-launcher-icon").intercept(this::activityIcon);
    });
    module.hook(load).setId("native-panels:launcher-icon-source").intercept(chain -> {
      LauncherActivityInfo info = (LauncherActivityInfo) chain.getArg(1);
      if (info == null) return chain.proceed();
      return loadIcon(chain, (Context) chain.getArg(0), info.getUser(), info.getComponentName(), clear);
    });
  }

  private static Method cacheEviction(ClassLoader loader) {
    try {
      return Reflect.optionalMethod(loader.loadClass("com.oplus.icon.OplusUxIconManager"),
          "clearCachedIconForActivity", PackageManager.class, ComponentName.class);
    } catch (ClassNotFoundException | LinkageError absent) { return null; }
  }

  Object activityIcon(XposedInterface.Chain chain) throws Throwable {
    OverrideIcon edited = drawing.get();
    if (edited != null && edited.drawable != null && edited.component.equals(chain.getArg(0))) return edited.drawable;
    return chain.proceed();
  }

  private boolean isPreset(OverrideIcon current) {
    if (presets == null || current.component == null || current.resources == null || current.drawable != null)
      return false;
    try {
      return presets.matches(current.resources, current.component) && !choiceFile(current.component).isFile();
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      return false;
    }
  }

  Object renderIcon(XposedInterface.Chain chain) throws Throwable {
    OverrideIcon current = drawing.get();
    if (current == null || current.mask.path == null) return chain.proceed();
    Path path = current.mask.path;
    if (!(chain.getArg(0) instanceof AdaptiveIconDrawable icon)) {
      Object rendered = chain.proceed();
      if (current.mask.includePresets && chain.getArg(0) instanceof BitmapDrawable
          && rendered instanceof Bitmap bitmap && isPreset(current)) {
        try { return OplusIconMask.clipPreset(bitmap, path); }
        catch (RuntimeException | LinkageError unavailable) { /* Keep the launcher's bitmap. */ }
      }
      return rendered;
    }
    if (!current.mask.includePresets && isPreset(current)) return chain.proceed();
    Drawable shaped = uxMask == null || current.resources == null ? null
        : uxMask.copy(icon, current.resources, path);
    if (shaped == null) shaped = LauncherIconMask.apply(icon, path);
    if (shaped == icon) return chain.proceed();
    Object[] args = chain.getArgs().toArray();
    args[0] = shaped;
    return chain.proceed(args);
  }

  Object loadIcon(XposedInterface.Chain chain, Context context, UserHandle user, ComponentName component,
      Method clear) throws Throwable {
    Set<Target> current = evictions;
    Drawable replacement = null;
    if (current != null && component != null && context != null) {
      Target target = new Target(user, component);
      // OplusLauncherModel.onAppIconUpdated evicts this framework cache before binding.
      try {
        synchronized (current) {
          if (clear != null && !current.contains(target)) {
            clear.invoke(null, context.getPackageManager(), component);
            current.add(target);
          }
        }
      } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
        // A saved pack selection can still supply a fresh drawable.
      }
      if (palette != null && Process.myUserHandle().equals(user)) {
        replacement = edited(context, component);
      }
    }
    OverrideIcon previous = drawing.get();
    Mask currentMask = mask;
    if (previous == null && replacement == null && currentMask.path == null) return chain.proceed();
    drawing.set(new OverrideIcon(component, replacement, currentMask,
        context == null || currentMask.path == null ? null : context.getResources()));
    try { return chain.proceed(); }
    finally {
      if (previous == null) drawing.remove();
      else drawing.set(previous);
    }
  }
}
