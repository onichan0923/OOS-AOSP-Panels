package dev.oos.nativepanels;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PorterDuff;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/** Styles controls on the isolated OOS mini-card layer. Never changes a live view. */
final class LockscreenCapsuleAction {
  // MediaLiveAlertController / FlashlightTip service IDs, independent of locale and player.
  static final String MEDIA = "268452006", FLASHLIGHT = "268451919";
  // LockScreenStatisticUtil.isMediaSeedlingCard also accepts the local SystemUI template.
  private static final String LOCAL_MEDIA = "default_com.android.systemui_" + MEDIA;
  private enum Slot { MEDIA_ACTION, TORCH_ACTION, TORCH_ICON }
  private final BooleanSupplier torchOn;
  private final CapsuleTorchIcon torchIcon = new CapsuleTorchIcon();
  private final CapsulePlayback playback;
  private final Method entry, row, serviceId, miniCard, clipPath, extras, packageName;
  private final Path outline = new Path();
  private final float[] corners = new float[8];
  private final WeakHashMap<View, CornerMotion> motions = new WeakHashMap<>();
  private final Paint mask = new Paint();
  private final Paint fade = new Paint();
  private final Paint incoming = new Paint();
  private int maskColor;
  private final Matrix transform = new Matrix();
  private final Rect bounds = new Rect();
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private volatile int mediaDraws, flashlightDraws, mediaCards;

  static LockscreenCapsuleAction create(PanelRuntime runtime, Class<?> item, Class<?> provider) {
    if (Build.VERSION.SDK_INT < 34) return null;
    try {
      return new LockscreenCapsuleAction(item, provider,
          runtime.type("com.oplus.systemui.notification.lockscreen.seedling.CapsuleSeedingData"),
          runtime.flashlight::isTorchOn, new CapsulePlayback(runtime));
    } catch (ReflectiveOperationException unavailable) { return null; }
  }

  LockscreenCapsuleAction(Class<?> item, Class<?> provider, Class<?> data, BooleanSupplier torchOn, CapsulePlayback playback)
      throws NoSuchMethodException {
    this.torchOn = torchOn;
    this.playback = playback;
    fade.setBlendMode(BlendMode.SRC);
    incoming.setBlendMode(BlendMode.PLUS);
    entry = item.getMethod("getEntry");
    row = data.getMethod("getCustomRowEntry");
    serviceId = row.getReturnType().getMethod("getServiceId");
    extras = row.getReturnType().getMethod("getExtras");
    packageName = row.getReturnType().getMethod("getPackageName");
    miniCard = data.getMethod("getMiniCardView");
    clipPath = provider.getMethod("getClipPath");
  }

  void draw(Canvas canvas, View item, Object shape, int capsuleHeight, boolean dark, int amount) {
    if (amount == 0) return;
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
      View button = findSlot(card, card, media ? Slot.MEDIA_ACTION : Slot.TORCH_ACTION);
      if (button == null) return;
      // OOS crossfades two copies of the torch content. The outgoing
      // control can reach zero alpha while the card stays fully visible.
      // Follow only the card's own entrance/exit for both torch slots.
      float alpha = 1f;
      for (View v = media ? button : card; v != item; ) {
        if (v.getVisibility() != View.VISIBLE || !(v.getParent() instanceof View parent)) return;
        alpha *= v.getAlpha();
        v = parent;
      }
      if (alpha <= 0 || !(clipPath.invoke(shape) instanceof Path clip)) return;
      Context context = item.getContext();
      boolean active = media
          ? playback.playing((Bundle) extras.invoke(customRow), (String) packageName.invoke(customRow))
          : torchOn.getAsBoolean();
      boolean accent = media || active;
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
        if (!media) {
          View cover = findSlot(card, card, Slot.TORCH_ICON);
          if (cover != null) drawTorchIcon(canvas, item, cover, capsuleHeight, active, dark, alpha, amount);
        }
        follow(canvas, item, button);
        // Both controls occupy the 32dp slot of a 48dp capsule. Keep the
        // original trailing inset and leave the hit target and animation alone.
        float radius = capsuleHeight / 3f;
        float x = card.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? radius : button.getWidth() - radius;
        canvas.translate(x, button.getHeight() * .5f);
        if (!media) replaceSlot(canvas, radius, amount);
        drawAction(canvas, button, radius, selection(item, media, active), media, fill, glyph, alpha, amount);
        if (media) mediaDraws++; else flashlightDraws++;
      } finally { canvas.restoreToCount(save); }
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep the OOS card. */ }
  }

  private void follow(Canvas canvas, View item, View child) {
    transform.reset();
    child.transformMatrixToGlobal(transform);
    item.transformMatrixToLocal(transform);
    canvas.concat(transform);
  }

  // Crossfade premultiplied pixels on the isolated foreground layer:
  // (1 - t) * native + t * replacement. SRC_OVER would fade the old
  // button twice. The caller's restore composites the small incoming layer.
  private void replaceSlot(Canvas canvas, float radius, int amount) {
    int save = canvas.save();
    float edge = (float) Math.ceil(radius) + 1;
    canvas.clipRect(-edge, -edge, edge, edge);
    canvas.drawColor(amount << 24, PorterDuff.Mode.DST_OUT);
    canvas.restoreToCount(save);
    if (amount < 255) {
      incoming.setAlpha(amount);
      canvas.saveLayer(-edge, -edge, edge, edge, incoming);
    }
  }

  private void drawTorchIcon(Canvas canvas, View item, View cover, int height,
      boolean active, boolean dark, float alpha, int amount) {
    Drawable icon = torchIcon.get(item.getContext(), active, dark);
    if (icon == null) return;
    int save = canvas.save();
    try {
      follow(canvas, item, cover);
      canvas.translate(cover.getWidth() * .5f, cover.getHeight() * .5f);
      replaceSlot(canvas, height / 3f, amount);
      int half = Math.round(height * .25f); // 24dp QS vector in the 48dp capsule
      icon.setBounds(-half, -half, half, half);
      icon.setAlpha(Math.round(255 * alpha));
      icon.draw(canvas);
    } finally { canvas.restoreToCount(save); }
  }

  // The plugin can put the click listener on the image or a square wrapper.
  // Exclude inline badges, text and the whole-card click.
  private View findSlot(ViewGroup card, ViewGroup group, Slot slot) {
    int height = card.getHeight(), width = card.getWidth();
    boolean leading = slot == Slot.TORCH_ICON;
    boolean left = leading != (card.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
    for (int i = group.getChildCount() - 1; i >= 0; i--) {
      View child = group.getChildAt(i);
      if (child.getVisibility() != View.VISIBLE || (slot == Slot.MEDIA_ACTION && child.getAlpha() <= 0)) continue;
      int w = child.getWidth(), h = child.getHeight();
      boolean candidate = child instanceof ImageView || (leading
          ? child instanceof ViewGroup : child.isClickable() && !(child instanceof TextView));
      if (candidate && h * (leading ? 2 : 3) >= height && h <= height && Math.abs(w - h) <= h / 5) {
        bounds.set(0, 0, w, h);
        card.offsetDescendantRectToMyCoords(child, bounds);
        int inset = left ? bounds.centerX() : width - bounds.centerX();
        if (inset > 0 && inset <= height && inset < width / 3
            && Math.abs(bounds.centerY() - height / 2) <= height / 5) return child;
      }
      if (child instanceof ViewGroup nested) {
        View action = findSlot(card, nested, slot);
        if (action != null) return action;
      }
    }
    return null;
  }

  // Animate only a state change on the same card. An incoming card starts
  // at its actual shape even if OOS recycled the previous capsule's view.
  float selection(View item, boolean media, boolean active) {
    if (!item.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
      reset(item);
      return active ? 1f : 0f;
    }
    CornerMotion motion = motions.get(item);
    if (motion == null || motion.media != media) {
      if (motion != null) reset(item);
      motion = new CornerMotion(item, media, active);
      motions.put(item, motion);
      item.addOnAttachStateChangeListener(motion);
    }
    return motion.select(active);
  }

  void reset(View item) {
    CornerMotion motion = motions.remove(item);
    if (motion == null) return;
    item.removeOnAttachStateChangeListener(motion);
    motion.spring.cancel();
  }

  private final class CornerMotion implements View.OnAttachStateChangeListener {
    final boolean media;
    final FloatValueHolder value;
    final SpringAnimation spring;
    boolean selected;

    CornerMotion(View item, boolean media, boolean active) {
      this.media = media;
      selected = active;
      value = new FloatValueHolder(active ? 1f : 0f);
      spring = new SpringAnimation(value);
      // Material 3 Expressive Fast.Spatial, in normalized selection units.
      spring.setSpring(new SpringForce(value.getValue()).setStiffness(800f).setDampingRatio(.6f));
      spring.setMinimumVisibleChange(.005f);
      WeakReference<View> host = new WeakReference<>(item);
      spring.addUpdateListener((animation, position, velocity) -> {
        View view = host.get();
        if (view != null) view.invalidate();
      });
    }

    float select(boolean active) {
      if (selected != active) {
        selected = active;
        spring.animateToFinalPosition(active ? 1f : 0f);
      }
      return Math.max(0f, value.getValue());
    }

    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { reset(view); }
  }

  private void drawAction(Canvas canvas, View button, float radius, float selection,
      boolean media, int fill, int glyph, float alpha, int amount) {
    outline.rewind();
    if (selection > 0f) {
      // The selected 32dp M3 Expressive icon button has 12dp corners.
      // Round only its right half all the way to match the capsule end.
      corners[0] = corners[1] = corners[6] = corners[7] = radius * (1f - selection * 4f / 16f);
      corners[2] = corners[3] = corners[4] = corners[5] = radius;
      outline.addRoundRect(-radius, -radius, radius, radius, corners, Path.Direction.CW);
    } else {
      outline.addCircle(0, 0, radius, Path.Direction.CW);
    }
    if (!canvas.clipPath(outline)) return;
    if (media && amount < 255) replaceSlot(canvas, radius, amount);
    // Apply the host's fade once to the whole button, not independently to
    // the glyph and the opaque background beneath it.
    if (alpha < 1f) {
      fade.setAlpha(Math.round(255 * alpha));
      canvas.saveLayer(-radius, -radius, radius, radius, fade);
    }
    canvas.drawColor(fill, PorterDuff.Mode.SRC);
    if (media) {
      drawPlayerGlyph(canvas, button, radius, glyph);
      return;
    }
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeWidth(radius * .11f);
    paint.setColor(glyph);
    float r = radius * .42f;
    canvas.drawArc(-r, -r, r, r, -50, 280, false, paint);
    canvas.drawLine(0, -radius * .52f, 0, -radius * .06f, paint);
  }

  private void drawPlayerGlyph(Canvas canvas, View button, float radius, int glyph) {
    // OOS composites a translucent disk and a 90%-opaque Lottie glyph.
    // Remap just the action's alpha, retaining the intermediate animation
    // frames and antialiased edges without washing out the theme colors.
    if (mask.getColorFilter() == null || maskColor != glyph) {
      float scale = 1f / (.90f - .15f);
      mask.setColorFilter(new ColorMatrixColorFilter(new float[]{
          0, 0, 0, 0, Color.red(glyph),
          0, 0, 0, 0, Color.green(glyph),
          0, 0, 0, 0, Color.blue(glyph),
          0, 0, 0, scale, -255f * .15f * scale
      }));
      maskColor = glyph;
    }
    int layer = canvas.saveLayer(-radius, -radius, radius, radius, mask);
    try {
      float scale = 2f * radius / Math.max(button.getWidth(), button.getHeight());
      canvas.scale(scale, scale);
      canvas.translate(-button.getWidth() * .5f, -button.getHeight() * .5f);
      button.draw(canvas);
    } finally { canvas.restoreToCount(layer); }
  }

  String report() { return mediaDraws + "/" + flashlightDraws + " mediaCardFrames=" + mediaCards; }
}
