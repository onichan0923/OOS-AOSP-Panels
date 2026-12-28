package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.RectF;
import androidx.graphics.shapes.Shapes_androidKt;
import com.google.android.material.shape.MaterialShapes;

/** Stable preference names. The preview and the launcher's mask use the same geometry. */
enum LauncherIconShape {
  SYSTEM, CIRCLE, ROUNDED_SQUARE, SQUIRCLE, SQUARE, COOKIE_4, COOKIE_7, ARCH, GHOSTISH;

  // OPlus Launcher maps a 150-unit source mask onto the icon's configured bounds.
  static final float SIZE = 150f;

  static LauncherIconShape parse(Object value) {
    for (LauncherIconShape shape : values()) if (shape.name().equals(value)) return shape;
    return SYSTEM;
  }

  static LauncherIconShape read(Context context) {
    return parse(CombinedQsSettings.settings(context).getString(CombinedQsSettings.LAUNCHER_SHAPE, null));
  }

  String cacheKey() {
    return switch (this) {
      case COOKIE_4, COOKIE_7, ARCH, GHOSTISH -> name() + "_contour";
      default -> name();
    };
  }

  boolean save(Context context) {
    var edit = CombinedQsSettings.settings(context).edit().putString(CombinedQsSettings.LAUNCHER_SHAPE, name());
    if (this == SYSTEM) edit.putBoolean(CombinedQsSettings.SYSTEM_ICON_MASK, false);
    if (!edit.commit()) return false;
    CombinedQsSettings.notifyLauncher(context);
    return true;
  }

  Path mask() {
    Path path = new Path();
    float half = SIZE / 2;
    switch (this) {
      case SYSTEM -> { return null; }
      case CIRCLE -> path.addCircle(half, half, half, Path.Direction.CW);
      case ROUNDED_SQUARE -> path.addRoundRect(0, 0, SIZE, SIZE, 33, 33, Path.Direction.CW);
      case SQUARE -> path.addRect(0, 0, SIZE, SIZE, Path.Direction.CW);
      case SQUIRCLE -> {
        // Four symmetric cubic arcs approximate a fourth-power superellipse.
        float inset = half * .09f;
        float far = SIZE - inset;
        path.moveTo(half, 0);
        path.cubicTo(far, 0, SIZE, inset, SIZE, half);
        path.cubicTo(SIZE, far, far, SIZE, half, SIZE);
        path.cubicTo(inset, SIZE, 0, far, 0, half);
        path.cubicTo(0, inset, inset, 0, half, 0);
        path.close();
      }
      default -> {
        path = Shapes_androidKt.toPath(switch (this) {
          case COOKIE_4 -> MaterialShapes.COOKIE_4;
          case COOKIE_7 -> MaterialShapes.COOKIE_7;
          case ARCH -> MaterialShapes.ARCH;
          case GHOSTISH -> MaterialShapes.GHOSTISH;
          default -> throw new AssertionError(this);
        });
        // computeBounds includes off-curve control points and shrinks some cookie shapes.
        float[] points = path.approximate(.00025f);
        RectF bounds = new RectF(points[1], points[2], points[1], points[2]);
        for (int i = 4; i < points.length; i += 3) bounds.union(points[i], points[i + 1]);
        Matrix fit = new Matrix();
        fit.setRectToRect(bounds, new RectF(0, 0, SIZE, SIZE), Matrix.ScaleToFit.CENTER);
        path.transform(fit);
      }
    }
    return path;
  }
}
