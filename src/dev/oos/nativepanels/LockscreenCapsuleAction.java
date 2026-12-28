package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

/** Recolors the end action on the isolated OOS mini-card layer. Never changes a live view. */
final class LockscreenCapsuleAction {
  // MediaLiveAlertController / FlashlightTip service IDs, independent of locale and player.
  static final String MEDIA = "268452006", FLASHLIGHT = "268451919";
  // LockScreenStatisticUtil.isMediaSeedlingCard also accepts the local SystemUI template.
  private static final String LOCAL_MEDIA = "default_com.android.systemui_" + MEDIA;
  private final BooleanSupplier torchOn;
  private final Method entry, row, serviceId, miniCard, clipPath;
  private final Matrix transform = new Matrix();
  private final Rect bounds = new Rect();
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private volatile int mediaDraws, flashlightDraws, mediaCards;

  static LockscreenCapsuleAction create(PanelRuntime runtime, Class<?> item, Class<?> provider) {
    if (Build.VERSION.SDK_INT < 34) return null;
    try {
      return new LockscreenCapsuleAction(item, provider,
          runtime.type("com.oplus.systemui.notification.lockscreen.seedling.CapsuleSeedingData"),
          runtime.flashlight::isTorchOn);
    } catch (ReflectiveOperationException unavailable) { return null; }
  }

  LockscreenCapsuleAction(Class<?> item, Class<?> provider, Class<?> data, BooleanSupplier torchOn)
      throws NoSuchMethodException {
    this.torchOn = torchOn;
    entry = item.getMethod("getEntry");
    row = data.getMethod("getCustomRowEntry");
    serviceId = row.getReturnType().getMethod("getServiceId");
    miniCard = data.getMethod("getMiniCardView");
    clipPath = provider.getMethod("getClipPath");
  }

  void draw(Canvas canvas, View item, Object shape, boolean dark) {
    try {
      Object data = entry.invoke(item);
      if (!row.getDeclaringClass().isInstance(data)) return;
      Object customRow = row.invoke(data);
      if (customRow == null) return;
      Object service = serviceId.invoke(customRow);
      boolean media = MEDIA.equals(service) || LOCAL_MEDIA.equals(service);
      if (!media && !FLASHLIGHT.equals(service)) return;
      if (media) mediaCards++;
      if (!(miniCard.invoke(data) instanceof ViewGroup card) || card.getWidth() <= card.getHeight()) return;
      View button = findAction(card, card);
      if (button == null) return;
      float alpha = 1f;
      for (View v = button; v != item; ) {
        if (v.getVisibility() != View.VISIBLE || !(v.getParent() instanceof View parent)) return;
        alpha *= v.getAlpha();
        v = parent;
      }
      if (alpha <= 0 || !(clipPath.invoke(shape) instanceof Path clip)) return;
      Context context = item.getContext();
      boolean accent = media || torchOn.getAsBoolean();
      int fill = context.getColor(accent
          ? (dark ? android.R.color.system_primary_dark : android.R.color.system_primary_light)
          : (dark ? android.R.color.system_surface_variant_dark : android.R.color.system_surface_variant_light));
      int glyph = context.getColor(accent
          ? (dark ? android.R.color.system_on_primary_dark : android.R.color.system_on_primary_light)
          : (dark ? android.R.color.system_on_surface_variant_dark : android.R.color.system_on_surface_variant_light));
      if (fill == glyph) return;
      // drawChild has already restored its clip. Reapply the native handle mask
      // and follow all transforms, including a swipe reversed halfway through.
      int save = canvas.save();
      try {
        if (!canvas.clipPath(clip)) return;
        transform.reset();
        button.transformMatrixToGlobal(transform);
        item.transformMatrixToLocal(transform);
        canvas.concat(transform);
        canvas.translate(button.getWidth() * .5f, button.getHeight() * .5f);
        drawRound(canvas, Math.min(button.getWidth(), button.getHeight()) * .5f,
            media, fill, glyph, alpha);
        if (media) mediaDraws++; else flashlightDraws++;
      } finally { canvas.restoreToCount(save); }
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep the OOS card. */ }
  }

  // The plugin can put the click listener on the image or a square wrapper.
  // Exclude the leading cover, inline badges, text and the whole-card click.
  private View findAction(ViewGroup card, ViewGroup group) {
    int height = card.getHeight(), width = card.getWidth();
    for (int i = group.getChildCount() - 1; i >= 0; i--) {
      View child = group.getChildAt(i);
      if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0) continue;
      int w = child.getWidth(), h = child.getHeight();
      if ((child instanceof ImageView || (child.isClickable() && !(child instanceof TextView)))
          && h * 3 >= height && h <= height && Math.abs(w - h) <= h / 5) {
        bounds.set(0, 0, w, h);
        card.offsetDescendantRectToMyCoords(child, bounds);
        int end = card.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
            ? bounds.centerX() : width - bounds.centerX();
        if (end > 0 && end <= height && end < width / 3
            && Math.abs(bounds.centerY() - height / 2) <= height / 5) return child;
      }
      if (child instanceof ViewGroup nested) {
        View action = findAction(card, nested);
        if (action != null) return action;
      }
    }
    return null;
  }

  private void drawRound(Canvas canvas, float radius, boolean media, int fill, int glyph, float alpha) {
    paint.setStyle(Paint.Style.FILL);
    if (media) {
      // Preserve the actual play/pause Lottie frame, including its alpha.
      paint.setBlendMode(BlendMode.SRC_IN);
      paint.setColor(glyph);
      canvas.drawCircle(0, 0, radius, paint);
    }
    // The torch asset includes its own opaque grey disk and power symbol.
    paint.setBlendMode(media ? BlendMode.DST_OVER : BlendMode.SRC);
    paint.setColor(fill);
    paint.setAlpha(Math.round(255 * alpha));
    canvas.drawCircle(0, 0, radius, paint);
    if (media) return;
    paint.setBlendMode(BlendMode.SRC_OVER);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeWidth(radius * .11f);
    paint.setColor(glyph);
    paint.setAlpha(Math.round(255 * alpha));
    float r = radius * .42f;
    canvas.drawArc(-r, -r, r, r, -50, 280, false, paint);
    canvas.drawLine(0, -radius * .52f, 0, -radius * .06f, paint);
  }

  String report() { return mediaDraws + "/" + flashlightDraws + " mediaCardFrames=" + mediaCards; }
}
