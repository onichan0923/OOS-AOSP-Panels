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
  private record OverrideIcon(ComponentName component, Drawable drawable, Path mask, Resources resources) {}
  private OplusIconMask uxMask;
  private LauncherIconRefresh.OosIcons icons;
  interface Presets { boolean matches(Resources resources, ComponentName component) throws ReflectiveOperationException; }
  private Presets presets;
  private volatile Path mask;
  private LauncherIconShape shape = LauncherIconShape.SYSTEM;
  private record Target(UserHandle user, ComponentName component) {}
  private volatile String palette;
  private volatile Set<Target> evictions;

  LauncherIconSource(File choices) { this(choices, null); }
  LauncherIconSource(File choices, Presets presets) { this.choices = choices; this.presets = presets; }

  LauncherIconShape shape() { return shape; }

  void initialShape(LauncherIconShape next) {
    mask = next.mask();
    shape = next;
  }

  boolean setShape(LauncherIconShape next) {
    if (shape == next) return false;
    // OPlus retains the source drawable separately from Launcher3's bitmap cache.
    // Evict only on a live change, not on every cold start with the same mask.
    evictions = new HashSet<>();
    initialShape(next);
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
    this.icons = icons;
    Method load = Reflect.method(loader.loadClass("com.android.launcher3.icons.OplusLauncherActivityCachingLogic"),
        "loadIcon", Context.class, LauncherActivityInfo.class);
    Method getActivityIcon = Reflect.method(loader.loadClass("android.app.ApplicationPackageManager"),
        "getActivityIcon", ComponentName.class);
    Method clear = Reflect.method(loader.loadClass("com.oplus.icon.OplusUxIconManager"),
        "clearCachedIconForActivity", PackageManager.class, ComponentName.class);
    module.deoptimize(load);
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
    module.hook(getActivityIcon).setId("native-panels:edited-launcher-icon").intercept(this::activityIcon);
    module.hook(load).setId("native-panels:launcher-icon-source").intercept(chain -> {
      LauncherActivityInfo info = (LauncherActivityInfo) chain.getArg(1);
      if (info == null) return chain.proceed();
      return loadIcon(chain, (Context) chain.getArg(0), info.getUser(), info.getComponentName(), clear);
    });
  }

  Object activityIcon(XposedInterface.Chain chain) throws Throwable {
    OverrideIcon edited = drawing.get();
    if (edited != null && edited.drawable != null && edited.component.equals(chain.getArg(0))) return edited.drawable;
    return chain.proceed();
  }

  Object renderIcon(XposedInterface.Chain chain) throws Throwable {
    OverrideIcon current = drawing.get();
    if (current == null || current.mask == null) return chain.proceed();
    Object original = chain.getArg(0);
    Object rendered;
    if (original instanceof AdaptiveIconDrawable icon) {
      Drawable shaped = uxMask == null || current.resources == null ? null
          : uxMask.copy(icon, current.resources, current.mask);
      if (shaped == null) shaped = LauncherIconMask.apply(icon, current.mask);
      if (shaped == icon) rendered = chain.proceed();
      else {
        Object[] args = chain.getArgs().toArray();
        args[0] = shaped;
        rendered = chain.proceed(args);
      }
    } else rendered = chain.proceed();
    if (!(rendered instanceof Bitmap bitmap) || current.drawable != null
        || current.component == null || current.resources == null) return rendered;
    try {
      // The camera's flattened or partially transparent artwork can survive an
      // adaptive mask. COE then treats it as a free-standing glyph and adds a disk.
      if ("com.oplus.camera".equals(current.component.getPackageName())
          && !choiceFile(current.component).isFile()
          && (icons == null || icons.pack(current.resources.getConfiguration()) == null))
        return OplusIconMask.cameraPlate(bitmap, current.mask, current.resources);
      if (original instanceof BitmapDrawable && presets != null
          && presets.matches(current.resources, current.component) && !choiceFile(current.component).isFile())
        return OplusIconMask.clipPreset(bitmap, current.mask);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // Keep the launcher's own bitmap on unrecognized themes or firmware.
    }
    return rendered;
  }

  Object loadIcon(XposedInterface.Chain chain, Context context, UserHandle user, ComponentName component,
      Method clear) throws Throwable {
    Set<Target> current = evictions;
    Drawable replacement = null;
    if (current != null && component != null && context != null && clear != null) {
      Target target = new Target(user, component);
      // OplusLauncherModel.onAppIconUpdated evicts this framework cache before binding.
      try {
        synchronized (current) {
          if (!current.contains(target)) {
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
    Path currentMask = mask;
    if (previous == null && replacement == null && currentMask == null) return chain.proceed();
    drawing.set(new OverrideIcon(component, replacement, currentMask,
        context == null || currentMask == null ? null : context.getResources()));
    try { return chain.proceed(); }
    finally {
      if (previous == null) drawing.remove();
      else drawing.set(previous);
    }
  }
}
