package dev.oos.nativepanels;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Keep the OPlus UX icon renderer in charge of layer bounds and platform artwork insets. */
final class OplusIconMask {
  private interface Extension {
    Object get(AdaptiveIconDrawable icon) throws ReflectiveOperationException;
  }
  private final Extension extension;
  private final Field config;
  private final Method size, foregroundSize, platform, adaptive, scale, foregroundScale, build;

  OplusIconMask(ClassLoader loader) throws ReflectiveOperationException {
    this(AdaptiveIconDrawable.class, loader.loadClass("android.graphics.drawable.AdaptiveIconDrawableExtImpl"));
  }

  OplusIconMask(Class<?> drawable, Class<?> implementation) throws ReflectiveOperationException {
    Field direct = Reflect.optionalField(drawable, "mIconDrawableExt");
    if (direct != null) {
      extension = direct::get;
    } else {
      Method wrapper = Reflect.method(drawable, "getWrapper");
      Method getExt = Reflect.method(wrapper.getReturnType(), "getAdaptiveIconDrawableExt");
      extension = icon -> getExt.invoke(wrapper.invoke(icon));
    }
    config = Reflect.field(implementation, "mConfig");
    Class<?> type = config.getType();
    size = Reflect.method(type, "getCustomIconSize");
    foregroundSize = Reflect.method(type, "getCustomIconFgSize");
    platform = Reflect.method(type, "getIsPlatformDrawable");
    adaptive = Reflect.method(type, "getIsAdaptiveIconDrawable");
    scale = Reflect.method(type, "getScalePercent");
    foregroundScale = Reflect.method(type, "getForegroundScalePercent");
    build = Reflect.method(implementation, "buildAdaptiveIconDrawable", Resources.class,
        int.class, int.class, Path.class, boolean.class, boolean.class);
  }

  Drawable copy(AdaptiveIconDrawable icon, Resources resources, Path mask) {
    try {
      Object original = extension.get(icon);
      if (!config.getDeclaringClass().isInstance(original)) return null;
      Object settings = config.get(original);
      if (settings == null) return null;
      // getIconMask() can expose a shared or already scaled path. Supply the new
      // 150-unit path to the vendor builder before the copy receives its bounds.
      Drawable.ConstantState state = icon.getConstantState();
      if (state == null || !(state.newDrawable(resources) instanceof AdaptiveIconDrawable result)
          || result == icon || result.getClass() != icon.getClass()
          || (icon.getBackground() != null && result.getBackground() == icon.getBackground())
          || (icon.getForeground() != null && result.getForeground() == icon.getForeground())) return null;
      Object target = extension.get(result);
      if (target == original || !config.getDeclaringClass().isInstance(target)) return null;
      build.invoke(target, resources, size.invoke(settings), foregroundSize.invoke(settings),
          new Path(mask), platform.invoke(settings), adaptive.invoke(settings));
      Object rebuilt = config.get(target);
      if (rebuilt == null || rebuilt == settings
          || !scale.invoke(settings).equals(scale.invoke(rebuilt))
          || !foregroundScale.invoke(settings).equals(foregroundScale.invoke(rebuilt))) return null;
      return result;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      return null;
    }
  }

  // Some preset redraws arrive as a single bitmap. Mask the finished tile before
  // badging, with a 1:1 shader so the artwork and transparent corners stay intact.
  static Bitmap clipPreset(Bitmap bitmap, Path mask) {
    if (bitmap == null || bitmap.isRecycled() || bitmap.getConfig() == Bitmap.Config.HARDWARE
        || bitmap.getWidth() != bitmap.getHeight()) return bitmap;
    int side = bitmap.getWidth();
    if (bitmap.hasAlpha()) {
      // Leave unbacked glyphs and inset illustrations alone.
      int middle = side / 2;
      if (Color.alpha(bitmap.getPixel(0, middle)) != 255 || Color.alpha(bitmap.getPixel(side - 1, middle)) != 255
          || Color.alpha(bitmap.getPixel(middle, 0)) != 255 || Color.alpha(bitmap.getPixel(middle, side - 1)) != 255)
        return bitmap;
    }
    Bitmap result = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
    result.setDensity(bitmap.getDensity());
    Matrix transform = new Matrix();
    transform.setScale(side / LauncherIconShape.SIZE, side / LauncherIconShape.SIZE);
    Path clip = new Path();
    mask.transform(transform, clip);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setShader(new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
    new Canvas(result).drawPath(clip, paint);
    return result;
  }
}
