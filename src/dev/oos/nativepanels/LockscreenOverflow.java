package dev.oos.nativepanels;

import android.app.Notification;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.service.notification.StatusBarNotification;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;

/** Replace only the visible edges of an OOS keyguard stack during its own draw pass. */
final class LockscreenOverflow {
  private static final int LIMIT = 4;
  private static final String NOTIF = "com.android.systemui.statusbar.notification.";
  private final IdentityHashMap<View, Boolean> stacked = new IdentityHashMap<>();
  private final Drawable[] glyphs = new Drawable[LIMIT];
  private final Object[] sources = new Object[LIMIT];
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path bell = new Path(), revealClip = new Path();
  private WeakReference<ViewGroup> host = new WeakReference<>(null);
  private WeakReference<View> lastAnchor = new WeakReference<>(null);
  private Pill rest, touchTarget;
  private LockscreenNotificationCenter center;
  private float reveal;
  private Method currentFold;
  private Method rowAnimation, rowScale, scaleY;
  private WeakReference<View> firstEdge = new WeakReference<>(null);
  private float restFold, lastSpring;
  private boolean returning;
  private int surface, foreground;
  private ViewGroup drawing;
  private Class<?> rowType;
  private Method keyguard, viewState, progress, actualHeight, headsUp, removed, translation, entry, icons, statusIcon, sbn;
  private Field ambient, dozing, doze, opening, hideSensitive, extension, onKeyguard, showingPublic, barState;
  boolean ready;
  private int peak;
  private String last = "idle";

  // OOS uses the section's alpha twice: once for its fade and again to blur
  // the label and clear button. Only reset the latter in the locked shade.
  static void installHeader(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> header = runtime.type(NOTIF + "stack.SectionHeaderView");
    Field status = Reflect.field(runtime.type(NOTIF + "stack.NotificationStackScrollLayout"), "mStatusBarState");
    Method blur = runtime.type("com.oplus.systemui.statusbar.notification.stack.SectionHeaderViewExImpl")
        .getDeclaredMethod("checkIfNeedUpdateSectionHeaderBlurRadius", View.class, float.class);
    if (status.getType() != int.class || blur.getReturnType() != void.class) return;
    runtime.module.hook(blur).setId("native-panels:locked-section-blur")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          View view = (View) chain.getArg(0);
          if (!header.isInstance(view) || !lockedHeader(view, status) || !runtime.enabled(Protocol.LOCK_OVERFLOW))
            return chain.proceed();
          // Zero is the vendor's reset path, including its cached alpha.
          Object result = chain.proceed(new Object[]{view, 0f});
          view.setRenderEffect(null);
          return result;
        });
    runtime.module.deoptimize(header.getDeclaredMethod("setAlpha", float.class));
  }

  static boolean lockedHeader(View view, Field status) throws IllegalAccessException {
    Object parent = view.getParent();
    if (!status.getDeclaringClass().isInstance(parent)) return false;
    int state = status.getInt(parent);
    return state == 1 || state == 2; // KEYGUARD or SHADE_LOCKED
  }

  void install(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> stack = runtime.type(NOTIF + "stack.NotificationStackScrollLayout");
    Class<?> row = runtime.type(NOTIF + "row.ExpandableNotificationRow");
    resolve(stack, row);
    try {
      currentFold = runtime.type("com.oplus.systemui.notification.stackednotification.transformer."
          + "NotificationStackedProgressTransformer").getMethod("getCurrProgress",
              runtime.type(NOTIF + "row.ExpandableView"));
    } catch (ReflectiveOperationException ignored) { /* Older ROMs only expose the centre spring. */ }
    Method dispatch = stack.getDeclaredMethod("dispatchDraw", Canvas.class);
    Method child = stack.getDeclaredMethod("drawChild", Canvas.class, View.class, long.class);
    if (child.getReturnType() != boolean.class || dispatch.getReturnType() != void.class) return;

    runtime.module.hook(child).setId("native-panels:lock-overflow-row")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (drawing == null || !replaces((ViewGroup) chain.getThisObject(), (View) chain.getArg(1)))
            return chain.proceed();
          if (reveal == 0) return false;
          Canvas canvas = (Canvas) chain.getArg(0);
          int save = canvas.save();
          try {
            canvas.clipPath(revealClip);
            return chain.proceed();
          } finally { canvas.restoreToCount(save); }
        });
    runtime.module.hook(dispatch).setId("native-panels:lock-overflow")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          ViewGroup list = (ViewGroup) chain.getThisObject();
          if (host.get() != list) {
            reset();
            host = new WeakReference<>(list);
          }
          if (drawing != null || !runtime.enabled(Protocol.LOCK_OVERFLOW)) return chain.proceed();
          touchTarget = null;
          try {
            Pill pill = null;
            try {
              pill = begin(list);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
              last = error.getClass().getSimpleName();
            }
            if (pill == null) return chain.proceed();
            Object result = chain.proceed();
            draw((Canvas) chain.getArg(0), pill);
            if (reveal == 0f) touchTarget = pill;
            return result;
          } finally {
            end();
          }
        });
    ready = true;
    try {
      bindCenter(stack,
          runtime.type("com.oplus.systemui.statusbar.notification.stack.NotificationStackScrollLayoutExtImpl"),
          runtime.type("com.oplus.systemui.notification.lockscreen.stack.OplusLockscreenShadeTransitionControllerExImpl"));
      runtime.module.hook(stack.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class))
          .setId("native-panels:lock-overflow-tap")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            ViewGroup list = (ViewGroup) chain.getThisObject();
            if (host.get() != list || (touchTarget == null && !center.tracking())
                || !runtime.enabled(Protocol.LOCK_OVERFLOW)) return chain.proceed();
            MotionEvent event = (MotionEvent) chain.getArg(0);
            // Give OOS the original down and moves, so a drag never needs to be replayed.
            if (!center.tap(list, event, touchTarget) || !canOpen(list)) {
              boolean handled = (boolean) chain.proceed();
              return handled || center.tracking();
            }
            MotionEvent cancel = MotionEvent.obtain(event);
            try {
              cancel.setAction(MotionEvent.ACTION_CANCEL);
              chain.proceed(new Object[]{cancel});
            } finally { cancel.recycle(); }
            try { center.open(list); }
            catch (ReflectiveOperationException | RuntimeException error) { last = error.getClass().getSimpleName(); }
            return true;
          });
    } catch (ReflectiveOperationException ignored) { /* Older releases can still use the platform gesture. */ }
  }

  void bindCenter(Class<?> stack, Class<?> ext, Class<?> controller) throws ReflectiveOperationException {
    center = new LockscreenNotificationCenter(stack, ext, controller);
  }

  void resolve(Class<?> stack, Class<?> row) throws ReflectiveOperationException {
    rowType = row;
    keyguard = stack.getMethod("onKeyguard");
    barState = Reflect.optionalField(stack, "mStatusBarState");
    ambient = Reflect.field(stack, "mAmbientState");
    Class<?> env = ambient.getType();
    dozing = Reflect.field(env, "mDozing");
    doze = Reflect.field(env, "mDozeAmount");
    opening = Reflect.field(env, "mFractionToShade");
    hideSensitive = Reflect.field(env, "mHideSensitive");
    viewState = row.getMethod("getViewState");
    extension = Reflect.field(viewState.getReturnType(), "mExpandableViewStateEx");
    progress = extension.getType().getMethod("getNotificationStackedProgress");
    try {
      rowAnimation = extension.getType().getMethod("getRowAnimationStateEx");
      rowScale = rowAnimation.getReturnType().getMethod("getRowScale", Object.class);
      scaleY = rowScale.getReturnType().getMethod("getScaleY");
    } catch (ReflectiveOperationException unavailable) { scaleY = null; }
    actualHeight = row.getMethod("getActualHeight");
    headsUp = row.getMethod("isHeadsUpState");
    removed = row.getMethod("isRemoved");
    translation = row.getMethod("getTranslation");
    onKeyguard = Reflect.field(row, "mOnKeyguard");
    showingPublic = Reflect.field(row, "mShowingPublic");
    entry = row.getMethod("getEntry");
    sbn = entry.getReturnType().getMethod("getSbn");
    icons = entry.getReturnType().getMethod("getIcons");
    statusIcon = icons.getReturnType().getMethod("getStatusBarIcon");
  }

  boolean replaces(ViewGroup list, View child) {
    return list == drawing && stacked.containsKey(child);
  }

  void end() {
    drawing = null;
    if (!stacked.isEmpty()) stacked.clear();
  }

  void refresh() {
    reset();
    ViewGroup list = host.get();
    if (list != null) list.invalidate();
  }

  private void reset() {
    returning = false;
    lastSpring = restFold = 0;
    firstEdge.clear();
    touchTarget = rest = null;
    lastAnchor.clear();
    java.util.Arrays.fill(sources, null);
    java.util.Arrays.fill(glyphs, null);
    if (center != null) center.cancel();
  }

  private boolean canOpen(ViewGroup list) throws ReflectiveOperationException {
    Object env = ambient.get(list);
    return (Boolean) keyguard.invoke(list) && env != null && !dozing.getBoolean(env)
        && doze.getFloat(env) == 0 && opening.getFloat(env) == 0 && center.progress(list) <= 0;
  }

  String report() { return "Lock overflow: hook=" + ready + " center=" + (center != null)
      + " scale=" + (scaleY != null) + " peak=" + peak + " last=" + last; }

  // DynamicStackAlgorithm requests a scale before it computes how much of the
  // row is covered. The first compressed row can still have zero cover.
  // Read only this request, since unlock and insertion also scale the View.
  private boolean compressed(Object extra) {
    if (scaleY == null) return false;
    try {
      Object animation = rowAnimation.invoke(extra);
      Object state = animation == null ? null : rowScale.invoke(animation, "key_stacked_notification");
      if (state == null) return false;
      float scale = (Float) scaleY.invoke(state);
      return scale > 0f && scale < 1f;
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      scaleY = null;
      return false;
    }
  }

  Pill begin(ViewGroup list) throws ReflectiveOperationException {
    reveal = 0;
    boolean locked = (Boolean) keyguard.invoke(list);
    if (!locked && rest == null) return null;
    Object env = ambient.get(list);
    if (env == null || dozing.getBoolean(env) || doze.getFloat(env) != 0f) {
      reset();
      return null;
    }
    if (!locked && (barState == null || barState.getInt(list) != 2 || center == null)) {
      reset();
      return null;
    }
    if (center != null && rest != null) {
      float spring = center.returnProgress(list);
      boolean closing = center.collapsing(list);
      if (Float.isFinite(spring)) {
        if (closing || (!locked && spring < lastSpring)) returning = true;
        else if (spring > lastSpring) returning = false;
        lastSpring = spring;
        // OOS animates child properties without necessarily redrawing the parent's
        // display list. Follow the return all the way through the bar-state change.
        if (closing) list.postInvalidateOnAnimation();
        if (!locked || closing || (returning && spring > 0f)) {
          if (spring == 0 && !returning) return null;
          return transition(list, returning ? returnAmount(list, spring) : spring);
        }
      } else if (!locked) return null;
    }
    float gesture = center == null ? 0f : center.progress(list);
    float amount = Math.max(opening.getFloat(env), gesture);
    if (!Float.isFinite(amount)) return null;
    if (returning && gesture == 0f) {
      View edge = firstEdge.get();
      if (edge != null && edge.getParent() == list && (!onKeyguard.getBoolean(edge) || amount > 0f))
        return transition(list, 0f);
    }
    returning = false;
    if (amount > 0f) return transition(list, amount);
    View anchor = null;
    View edge = null;
    float edgeFold = 0;
    float bottom = 0f;
    boolean scaledEdge = false, overlap = false;
    boolean privateMode = hideSensitive.getBoolean(env);
    for (int i = 0; i < list.getChildCount(); i++) {
      View v = list.getChildAt(i);
      if (v.getVisibility() == View.GONE || !rowType.isInstance(v) || !onKeyguard.getBoolean(v)
          || (Boolean) removed.invoke(v)) continue;
      // OOS can swipe the row contents while keeping the row itself at x=0.
      if ((Boolean) headsUp.invoke(v) || v.getTranslationX() != 0f || (Float) translation.invoke(v) != 0f)
        return null;
      Object state = viewState.invoke(v);
      Object extra = state == null ? null : extension.get(state);
      if (extra == null) return null;
      float folded = (Float) progress.invoke(extra);
      if (!Float.isFinite(folded) || folded < 0f || folded > 1f) return null;
      boolean scaled = folded < .49f && compressed(extra);
      if ((folded == 0f && !scaled) || (anchor == null && scaled)) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0f) continue;
        // Do not collapse a transient mix of old and newly inserted rows.
        if (!stacked.isEmpty()) { last = "mixed rows"; return null; }
        float end = v.getY() + (Integer) actualHeight.invoke(v);
        if (end > bottom) { bottom = end; anchor = v; }
      } else {
        // Static stacks use .5 and 1. With less space above the fingerprint
        // area, OOS can keep a dynamic stack at rest at any positive fraction.
        // Require actual overlap for a shallow fold, not just a target state
        // queued for the next animation. Gestures are handled above.
        if (anchor == null) { last = "no anchor"; return null; }
        if (!scaled && folded < .49f && stacked.isEmpty() && !(v.getY() < bottom)) {
          last = "waiting for overlap";
          return null;
        }
        int index = stacked.size();
        if (index == 0) { edge = v; edgeFold = folded; scaledEdge = scaled; }
        if (scaledEdge && !overlap) {
          // A single scaled but unobscured row still fits. Require a real
          // overlap with the preceding card or a further folded row.
          float previousEnd = index == 0 ? bottom : edge.getY() + (Integer) actualHeight.invoke(edge);
          overlap = v.getY() < previousEnd || (index > 0 && folded > 0f);
        }
        if (index < LIMIT) icon(index, v, privateMode || showingPublic.getBoolean(v));
        stacked.put(v, Boolean.TRUE);
      }
    }
    if (anchor == null || stacked.isEmpty()) return null;
    if (scaledEdge && !overlap) { last = "waiting for scaled stack"; return null; }
    float density = list.getResources().getDisplayMetrics().density;
    boolean rtl = list.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    float inset = rtl ? list.getWidth() - anchor.getRight() : anchor.getLeft();
    Pill pill = place(stacked.size(), density, list.getWidth(), list.getHeight() - list.getPaddingBottom(),
        bottom, inset, rtl, (list.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES);
    if (pill != null) {
      if (lastAnchor.get() != anchor) lastAnchor = new WeakReference<>(anchor);
      if (firstEdge.get() != edge) firstEdge = new WeakReference<>(edge);
      restFold = edgeFold;
      rest = pill;
      surface = list.getContext().getColor(pill.dark ? android.R.color.system_surface_container_high_dark
          : android.R.color.system_surface_container_high_light);
      foreground = list.getContext().getColor(pill.dark ? android.R.color.system_on_surface_dark
          : android.R.color.system_on_surface_light);
      drawing = list;
      peak = Math.max(peak, stacked.size());
      last = scaledEdge ? "scaled" : edgeFold < .49f ? "dynamic" : "drawn";
    } else last = "no space";
    return pill;
  }

  // getViewState() is the *target*. getCurrProgress() tracks the independently
  // animated cover on the actual row. Once it folds, never expose the native
  // summary while the slower notification centre spring is still settling.
  private float returnAmount(ViewGroup list, float spring) {
    View edge = firstEdge.get();
    if (edge == null || edge.getParent() != list || currentFold == null || restFold <= 0f) return spring;
    try {
      float applied = (Float) currentFold.invoke(null, edge);
      if (Float.isFinite(applied) && applied > 0f)
        return Math.min(spring, .7f * Math.max(0f, 1f - applied / restFold));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      currentFold = null;
    }
    return spring;
  }

  // The view states switch to their final unstacked positions before the OOS
  // spring finishes. Use the last complete row as the moving reveal origin.
  private Pill transition(ViewGroup list, float amount) throws ReflectiveOperationException {
    View anchor = lastAnchor.get();
    View edge = firstEdge.get();
    if (edge == null || edge.getParent() != list || (Boolean) removed.invoke(edge)) return null;
    if (rest == null || anchor == null || anchor.getParent() != list || anchor.getVisibility() != View.VISIBLE
        || amount >= .7f) return null;
    int start = list.indexOfChild(anchor);
    if (start < 0 || list.indexOfChild(edge) <= start) return null;
    for (int i = start + 1; i < list.getChildCount(); i++) {
      View child = list.getChildAt(i);
      if (!rowType.isInstance(child) || child.getVisibility() == View.GONE || (Boolean) removed.invoke(child)) continue;
      if ((Boolean) headsUp.invoke(child) || child.getTranslationX() != 0f || (Float) translation.invoke(child) != 0f)
        return null;
      stacked.put(child, true);
    }
    if (stacked.isEmpty()) return null;
    float bottom = anchor.getY() + (Integer) actualHeight.invoke(anchor);
    float progress = amount / .7f;
    reveal = progress * progress * (3 - 2 * progress);
    float top = bottom + 6f * rest.density * (1f - reveal);
    float left = rest.x * (1f - reveal);
    float right = rest.x + rest.width + (list.getWidth() - rest.x - rest.width) * reveal;
    float end = top + rest.height + (list.getHeight() - top - rest.height) * reveal;
    float radius = rest.height * .5f * (1f - reveal);
    revealClip.rewind();
    // At full reveal the clip must meet the entire native canvas. Otherwise
    // overlapping rows lose their top edge on the first frame of collapse.
    revealClip.addRoundRect(left, top * (1f - reveal), right, end, radius, radius, Path.Direction.CW);
    drawing = list;
    last = "transition";
    return new Pill(rest.x, top, rest.width, rest.height, rest.density, rest.count, rest.rtl, rest.dark);
  }

  static Icon smallIcon(Notification notification, boolean redact) {
    if (notification == null || notification.visibility == Notification.VISIBILITY_SECRET) return null;
    if (redact && notification.publicVersion != null) notification = notification.publicVersion;
    Icon icon = notification.getSmallIcon();
    // A resource glyph identifies the posting app without reading messages,
    // people, large icons or URI-backed images on the lock screen.
    return icon != null && icon.getType() == Icon.TYPE_RESOURCE ? icon : null;
  }

  private void icon(int index, View row, boolean redact) throws ReflectiveOperationException {
    Object model = entry.invoke(row);
    StatusBarNotification posted = model == null ? null : (StatusBarNotification) sbn.invoke(model);
    Notification notification = posted == null ? null : posted.getNotification();
    Icon small = smallIcon(notification, redact);
    if (small != null) {
      if (sources[index] == small) return;
      try {
        Drawable glyph = small.loadDrawable(row.getContext());
        if (glyph != null) {
          glyphs[index] = glyph.mutate();
          sources[index] = small;
          return;
        }
      } catch (RuntimeException | LinkageError unavailable) { /* Use the bound system icon if safe. */ }
    }
    Drawable.ConstantState source = null;
    if (!redact && model != null && (notification == null || notification.visibility != Notification.VISIBILITY_SECRET)) {
      Object pack = icons.invoke(model);
      if (pack != null && statusIcon.invoke(pack) instanceof ImageView image && image.getDrawable() != null)
        source = image.getDrawable().getConstantState();
    }
    if (sources[index] == source) return;
    glyphs[index] = source == null ? null : source.newDrawable(row.getResources()).mutate();
    sources[index] = source;
  }

  record Pill(float x, float y, float width, float height, float density, int count, boolean rtl, boolean dark) {}

  static Pill place(int count, float density, int width, int height, float bottom, float inset,
      boolean rtl, boolean dark) {
    if (count <= 0 || !(density > 0) || !Float.isFinite(bottom) || bottom <= 0) return null;
    // Keep the centre clear for the fingerprint target, including at high DPI.
    float margin = Math.max(inset, 16 * density);
    float top = bottom + 6 * density;
    float h = Math.min(48 * density, height - top - 6 * density);
    float available = width * .5f - 48 * density - margin;
    int fit = Math.min(Math.min(LIMIT, count), (int) ((available / density - 24) / 22));
    if (fit < 1 || h < 36 * density) return null;
    float w = (24 + 22 * fit) * density;
    return new Pill(rtl ? width - margin - w : margin, top, w, h, density, fit, rtl, dark);
  }

  void draw(Canvas canvas, Pill pill) {
    float radius = pill.height / 2;
    int alpha = Math.round(255f * (1f - reveal));
    paint.setColor(surface);
    paint.setAlpha(alpha);
    canvas.drawRoundRect(pill.x, pill.y, pill.x + pill.width, pill.y + pill.height, radius, radius, paint);
    int color = foreground;
    paint.setColor(color);
    paint.setAlpha(alpha);
    for (int i = 0; i < pill.count; i++) {
      int slot = pill.rtl ? pill.count - i - 1 : i;
      float x = pill.x + (23 + slot * 22) * pill.density;
      float y = pill.y + radius;
      int save = canvas.save();
      try {
        canvas.translate(x, y);
        Drawable glyph = glyphs[i];
        if (glyph != null) {
          int size = Math.round(8 * pill.density);
          try {
            glyph.setBounds(-size, -size, size, size);
            glyph.setTint(color);
            glyph.setAlpha(alpha);
            glyph.draw(canvas);
            continue;
          } catch (RuntimeException | LinkageError unavailable) {
            glyphs[i] = null;
          }
        }
        canvas.scale(pill.density, pill.density);
        bell.rewind();
        bell.moveTo(-6, 5);
        bell.lineTo(-4.5f, 2);
        bell.lineTo(-4.5f, -1);
        bell.cubicTo(-4.5f, -8, 4.5f, -8, 4.5f, -1);
        bell.lineTo(4.5f, 2);
        bell.lineTo(6, 5);
        bell.close();
        canvas.drawPath(bell, paint);
        canvas.drawCircle(0, 6, 1.5f, paint);
      } finally { canvas.restoreToCount(save); }
    }
  }
}
