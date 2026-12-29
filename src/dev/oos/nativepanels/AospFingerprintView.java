package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;
import android.widget.EditText;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.ViewFlipper;
import java.util.function.BooleanSupplier;

/** AOSP's alternate-bouncer heading inside the ROM's own fingerprint page. */
final class AospFingerprintView implements View.OnAttachStateChangeListener,
    ViewTreeObserver.OnGlobalLayoutListener, ViewTreeObserver.OnPreDrawListener {
  private final RelativeLayout page;
  private final AospBouncerSurface.Binding background;
  private final BooleanSupplier biometric;
  private ViewTreeObserver observer;
  private TextView source, label;
  private View heading, passwordButton;
  private ColorStateList originalColors;
  private float originalAlpha;
  private int foreground;
  private boolean applied, buttonHidden;

  AospFingerprintView(RelativeLayout page, AospBouncerSurface.Binding background, BooleanSupplier biometric) {
    this.page = page;
    this.background = background;
    this.biometric = biometric;
  }

  String attach(Context context, boolean gestures) {
    View message = AospCredentialLayout.find(page, "keyguardMessageWidget");
    if (!(message instanceof TextView text) || message instanceof EditText
        || !message.getClass().getName().equals("com.oplus.keyguard.security.view.OplusBouncerKeyguardMessageArea"))
      return "system";
    int color = context.getResources().getIdentifier("materialColorOnSurface", "color", Protocol.TARGET);
    if (color == 0) return "system";
    int onSurface = context.getColor(color);
    try {
      int layout = context.getResources().getIdentifier("alternate_bouncer", "layout", Protocol.TARGET);
      if (layout != 0) {
        View root = LayoutInflater.from(context).inflate(layout, page, false);
        View group = AospCredentialLayout.find(root, "alternate_bouncer_message_area_container");
        View area = AospCredentialLayout.find(root, "alternate_bouncer_message_area");
        if (area instanceof TextView target && area.getClass().getName().equals("com.android.keyguard.AuthKeyguardMessageArea")
            && group instanceof ViewGroup container && area.getParent() == container
            && container.getChildCount() == 1 && container.getParent() == root) {
          // Take only the SystemUI message block. Never create
          // a second scrim, fingerprint target, accessibility overlay or window.
          ((ViewGroup) root).removeView(container);
          installHeading(container, target);
        }
      }
    } catch (RuntimeException | LinkageError unavailable) { /* Keep the ROM label with native contrast. */ }
    listen(text, onSurface, gestures ? AospCredentialLayout.find(page, "showPasswordButton") : null);
    return heading != null ? "alternate" : "surface";
  }

  void installHeading(ViewGroup container, TextView target) {
    RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    // Android 17 AlternateBouncer.StatusMessage measures from the top of the
    // full-screen overlay. Replace both legacy XML margins (status bar + lock).
    var metrics = target.getResources().getDisplayMetrics();
    params.topMargin = Math.round(92 * metrics.density);
    if (target.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins)
      margins.topMargin = 0;
    container.setVisibility(View.INVISIBLE);
    container.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    target.setFocusable(false);
    target.setClickable(false);
    target.setLongClickable(false);
    target.setSingleLine(false);
    target.setGravity(Gravity.CENTER);
    target.setIncludeFontPadding(false);
    target.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    int line = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24, metrics));
    target.setLineHeight(line);
    target.setMinHeight(line); // TextView only adds line spacing between lines.
    target.setMaxLines(4);
    target.setEllipsize(TextUtils.TruncateAt.END);
    target.setVisibility(View.VISIBLE);
    page.addView(container, params);
    heading = container;
    label = target;
  }

  void listen(TextView message, int onSurface, View button) {
    source = message;
    foreground = onSurface;
    passwordButton = button;
    page.addOnAttachStateChangeListener(this);
    if (page.isAttachedToWindow()) onViewAttachedToWindow(page);
  }

  @Override public void onViewAttachedToWindow(View v) {
    observer = page.getViewTreeObserver();
    // SystemUI registers its own first pre-draw callback after the controller
    // factory returns. Observe after that callback has chosen the visible mode.
    observer.addOnGlobalLayoutListener(this);
  }

  @Override public void onGlobalLayout() {
    if (observer == null || !observer.isAlive()) return;
    observer.removeOnGlobalLayoutListener(this);
    observer.addOnPreDrawListener(this);
  }

  @Override public boolean onPreDraw() {
    if (!page.isShown() || !(page.getParent() instanceof ViewFlipper flipper)
        || flipper.getCurrentView() != page || !biometric.getAsBoolean()) {
      restore();
      return true;
    }
    if (!applied) {
      applied = true;
      background.onViewAttachedToWindow(page);
      originalAlpha = source.getTransitionAlpha();
      originalColors = source.getTextColors();
      AccessibilityManager accessibility = page.getContext().getSystemService(AccessibilityManager.class);
      if (heading != null && passwordButton != null && accessibility != null && !accessibility.isEnabled()) {
        AospBouncerSurface.HiddenControl.hide(passwordButton);
        buttonHidden = true;
      }
    }
    if (label == null) {
      if (source.getCurrentTextColor() != foreground) source.setTextColor(foreground);
    } else {
      // Only mirror the system status label. Its controller still owns the
      // localized text, error timeouts, announcements and fade animation.
      if (!TextUtils.equals(source.getText(), label.getText())) label.setText(source.getText());
      if (label.getCurrentTextColor() != foreground) label.setTextColor(foreground);
      if (source.getTransitionAlpha() != 0f) source.setTransitionAlpha(0f);
      int visibility = source.isShown() ? View.VISIBLE : View.INVISIBLE;
      if (heading.getVisibility() != visibility) heading.setVisibility(visibility);
      if (heading.getAlpha() != source.getAlpha()) heading.setAlpha(source.getAlpha());
    }
    return true;
  }

  void switchingToCredentials() {
    if (applied) background.switchingToCredentials();
  }

  private void restore() {
    if (!applied) return;
    applied = false;
    if (heading != null) {
      heading.setVisibility(View.INVISIBLE);
      if (source.getTransitionAlpha() == 0f) source.setTransitionAlpha(originalAlpha);
    } else if (source.getCurrentTextColor() == foreground) source.setTextColor(originalColors);
    if (buttonHidden) {
      AospBouncerSurface.HiddenControl.release(passwordButton);
      buttonHidden = false;
    }
    background.onViewDetachedFromWindow(page);
  }

  @Override public void onViewDetachedFromWindow(View v) {
    if (observer != null && observer.isAlive()) {
      observer.removeOnGlobalLayoutListener(this);
      observer.removeOnPreDrawListener(this);
    }
    observer = null;
    restore();
  }
}
