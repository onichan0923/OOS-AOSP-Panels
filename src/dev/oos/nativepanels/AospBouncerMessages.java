package dev.oos.nativepanels;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface;
import java.util.WeakHashMap;

/** Crossfade only the system's primary and secondary status labels. */
final class AospBouncerMessages {
  private final WeakHashMap<TextView, ValueAnimator> labels = new WeakHashMap<>();

  void install(PanelRuntime runtime) {
    try {
      var type = runtime.type("com.android.keyguard.BouncerKeyguardMessageArea");
      var method = type.getDeclaredMethod("setMessage", CharSequence.class, boolean.class);
      runtime.module.hook(method).setId("native-panels:bouncer-status")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(this::update);
    } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Keep the ROM fade. */ }
  }

  void attach(View screen) {
    View group = AospCredentialLayout.find(screen, "keyguard_bouncer_message_container");
    if (group == null) return;
    track(AospCredentialLayout.find(group, "bouncer_message_area"), 0);
    track(AospCredentialLayout.find(group, "bouncer_primary_message_area"), 0);
    track(AospCredentialLayout.find(group, "bouncer_secondary_message_area"), 10);
  }

  void track(View view, int gap) {
    if (!(view instanceof TextView label) || view instanceof EditText || labels.containsKey(label)) return;
    labels.put(label, null);
    if (label.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params) {
      params.topMargin = Math.round(gap * view.getResources().getDisplayMetrics().density);
      label.setLayoutParams(params);
    }
  }

  Object update(XposedInterface.Chain chain) throws Throwable {
    if (!(chain.getThisObject() instanceof TextView label) || !labels.containsKey(label)
        || TextUtils.equals(label.getText(), (CharSequence) chain.getArg(0))) return chain.proceed();
    ValueAnimator previous = labels.get(label);
    if (previous != null) previous.cancel();
    if (!Boolean.TRUE.equals(chain.getArg(1)) || !(label.getParent() instanceof ViewGroup parent)
        || !parent.isShown() || !label.isLaidOut() || !ValueAnimator.areAnimatorsEnabled())
      return chain.proceed();

    // Ask SystemUI to update the original label and its accessibility state
    // immediately. Only the outgoing prompt needs a temporary visual copy.
    TextView old = label.isShown() && label.length() > 0 ? outgoing(label) : null;
    Object result = chain.proceed(new Object[]{chain.getArg(0), false});
    if (label.getVisibility() == View.GONE || label.getParent() != parent) return result;
    if (old != null) parent.getOverlay().add(old);
    ValueAnimator fade = ValueAnimator.ofFloat(0f, 1f).setDuration(300);
    fade.setInterpolator(new PathInterpolator(.4f, 0, .2f, 1));
    fade.addUpdateListener(a -> {
      if (!parent.isShown() || label.getParent() != parent) { a.cancel(); return; }
      label.setAlpha(a.getAnimatedFraction());
      if (old != null) old.setAlpha(1f - a.getAnimatedFraction());
    });
    fade.addListener(new AnimatorListenerAdapter() {
      @Override public void onAnimationEnd(Animator animation) {
        if (old != null) parent.getOverlay().remove(old);
        label.setAlpha(1f);
        labels.put(label, null);
      }
    });
    labels.put(label, fade);
    fade.start();
    return result;
  }

  private static TextView outgoing(TextView label) {
    TextView old = new TextView(label.getContext());
    old.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    old.setText(label.getText());
    old.getPaint().set(label.getPaint());
    old.setTextColor(label.getCurrentTextColor());
    old.setGravity(label.getGravity());
    old.setIncludeFontPadding(label.getIncludeFontPadding());
    old.setPadding(label.getPaddingLeft(), label.getPaddingTop(), label.getPaddingRight(), label.getPaddingBottom());
    old.measure(View.MeasureSpec.makeMeasureSpec(label.getWidth(), View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(label.getHeight(), View.MeasureSpec.EXACTLY));
    old.layout(label.getLeft(), label.getTop(), label.getRight(), label.getBottom());
    return old;
  }
}
