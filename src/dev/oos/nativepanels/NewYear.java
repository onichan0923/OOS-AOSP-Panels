package dev.oos.nativepanels;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.widget.TextView;
import com.google.android.material.color.MaterialColors;

/** A short sunrise behind the usual wordmark, sized in hundredths of the egret's height. */
final class NewYear {
  static final int RISE_MS = 1830;
  private final Paint sun = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Paint gold = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path glint = new Path();
  private final TextView version;
  private final CharSequence original, spokenVersion;
  private final SpannableString greeting;
  private boolean greetingVisible;
  private float time = RISE_MS;

  NewYear(TextView version) {
    this.version = version;
    original = version.getText();
    spokenVersion = version.getContentDescription();
    boolean dark = MaterialColors.isColorLight(version.getCurrentTextColor());
    greeting = new SpannableString(version.getResources().getString(R.string.new_year_greeting));
    greeting.setSpan(new TypefaceSpan("sans-serif-medium"), 0, greeting.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    greeting.setSpan(new ForegroundColorSpan(dark ? 0xffffb197 : 0xffa23220),
        0, greeting.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    sun.setColor(MaterialColors.getColor(version, androidx.appcompat.R.attr.colorError));
    gold.setColor(version.getContext().getColor(R.color.home_yellow_background));
    glint.moveTo(0, -1);
    glint.quadTo(.1f, -.13f, .82f, 0);
    glint.quadTo(.1f, .13f, 0, 1);
    glint.quadTo(-.1f, .13f, -.82f, 0);
    glint.quadTo(-.1f, -.13f, 0, -1);
  }

  void frame(boolean entering, float elapsed) {
    time = entering ? elapsed : RISE_MS;
    // The same seven-tap target remains active as the greeting replaces the version.
    boolean show = elapsed < 360 ? !entering : entering;
    if (show != greetingVisible) {
      greetingVisible = show;
      version.setText(show ? greeting : original);
      version.setContentDescription(show ? greeting : spokenVersion);
    }
    version.setAlpha(1 - ease(elapsed, 100, 360) + ease(elapsed, 360, 690));
  }

  static float ease(float t, float start, float end) {
    float x = Math.max(0, Math.min(1, (t - start) / (end - start)));
    return x * x * (3 - 2 * x);
  }

  void draw(Canvas canvas, float left, float top, float height, float departure) {
    float rise = ease(time, 260, 1100) * (1 - ease(departure, 0, .46f));
    if (rise <= 0) return;
    int save = canvas.save();
    canvas.translate(left, top);
    canvas.scale(height / 100, height / 100);
    int sky = canvas.save();
    canvas.clipRect(-20, 0, 80, 100);
    canvas.translate(27, 142 - 94 * rise);
    canvas.drawCircle(0, 0, 42, sun);
    canvas.restoreToCount(sky);
    gold.setAlpha(Math.round(255 * ease(rise, .1f, .75f)));
    sparkle(canvas, 86, 12, 12, 430, rise);
    sparkle(canvas, 114, 17, 7, 690, rise);
    sparkle(canvas, 204, 49, 13, 850, rise);
    sparkle(canvas, 222, 33, 6, 1040, rise);
    canvas.restoreToCount(save);
  }

  private void sparkle(Canvas canvas, float x, float y, float radius, float start, float rise) {
    float pulse = ease(time - start, 0, 280) - .52f * ease(time - start, 280, 790);
    float size = radius * pulse * ease(rise, 0, .5f);
    if (size <= 0) return;
    int save = canvas.save();
    canvas.translate(x, y);
    canvas.scale(size, size);
    canvas.drawPath(glint, gold);
    canvas.restoreToCount(save);
  }
}
