package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.shape.ShapeAppearanceModel;
import com.google.android.material.shape.ShapeAppearancePathProvider;

/** Keep child ripples inside the current settings group outline. */
final class SettingsCard extends MaterialCardView {
  private static final ShapeAppearancePathProvider PATHS = new ShapeAppearancePathProvider();
  private final RectF bounds = new RectF();
  private final Path clip = new Path();
  private ShapeAppearanceModel clippedShape;

  SettingsCard(Context context) {
    super(context);
  }

  @Override protected void dispatchDraw(Canvas canvas) {
    // MaterialCardView disables outline clipping when the corner radii differ.
    if (getClipToOutline() && canvas.isHardwareAccelerated()) {
      super.dispatchDraw(canvas);
      return;
    }
    ShapeAppearanceModel shape = getShapeAppearanceModel();
    if (shape != clippedShape || bounds.right != getWidth() || bounds.bottom != getHeight()) {
      bounds.set(0, 0, getWidth(), getHeight());
      PATHS.calculatePath(shape, 1f, bounds, clip);
      clippedShape = shape;
    }
    int save = canvas.save();
    canvas.clipPath(clip);
    super.dispatchDraw(canvas);
    canvas.restoreToCount(save);
  }
}
