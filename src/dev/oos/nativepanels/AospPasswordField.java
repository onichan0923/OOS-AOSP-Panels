package dev.oos.nativepanels;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.lang.reflect.Field;

/** Android 17 PasswordBouncer styling on the retained SystemUI editor and IME switcher. */
final class AospPasswordField {
  static void attach(View screen, Object controller) {
    try {
      Class<?> type = controller.getClass();
      if (!(Reflect.field(type, "mPasswordEntry").get(controller) instanceof EditText entry)
          || !(Reflect.field(type, "mSwitchImeButton").get(controller) instanceof ImageView ime)
          || !(entry.getParent() instanceof FrameLayout row) || ime.getParent() != row
          || !(entry.getLayoutParams() instanceof FrameLayout.LayoutParams field)
          || !(ime.getLayoutParams() instanceof FrameLayout.LayoutParams button)) return;
      Field normal = Reflect.field(type, "mDefaultPasswordFieldBackground");
      Field focused = Reflect.field(type, "mFocusedPasswordFieldBackground");
      if (normal.getType() != Drawable.class || focused.getType() != Drawable.class) return;

      Context context = screen.getContext();
      float density = context.getResources().getDisplayMetrics().density;
      boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
          == Configuration.UI_MODE_NIGHT_YES;
      int color = context.getColor(dark ? android.R.color.system_on_surface_variant_dark
          : android.R.color.system_on_surface_variant_light);
      StateListDrawable outline = new StateListDrawable() {
        // KeyguardPasswordView tints its legacy underline with the text color on every reset.
        // Our border already has separate enabled, disabled and focused colors.
        @Override public void setTintList(ColorStateList tint) {}
      };
      outline.addState(new int[]{-android.R.attr.state_enabled}, border(density, alpha(color, 0.12f), 1));
      outline.addState(new int[]{android.R.attr.state_focused}, border(density, color, 2));
      outline.addState(new int[0], border(density, color, 1));

      // The controller reinstalls either cached background when a hardware keyboard changes.
      // Both must use the editor's actual focus state, including with a software keyboard.
      normal.set(controller, outline);
      focused.set(controller, outline);
      entry.setBackgroundTintList(null);
      entry.setBackground(outline);
      entry.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
      field.width = dimension(context, "keyguard_password_field_width", 276);
      field.height = dimension(context, "keyguard_password_field_height", 56);
      field.gravity = Gravity.CENTER;
      entry.setLayoutParams(field);

      int hit = Math.round(48 * density), inset = Math.round(12 * density);
      button.width = button.height = hit;
      button.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
      button.setMargins(0, 0, 0, 0);
      int rowWidth = row.getLayoutParams() == null ? row.getWidth() : row.getLayoutParams().width;
      button.setMarginEnd(Math.max(0, (rowWidth - field.width) / 2)
          + Math.max(0, (field.height - hit) / 2));
      ime.setLayoutParams(button);
      ime.setScaleType(ImageView.ScaleType.FIT_CENTER);
      ime.setPadding(inset, inset, inset, inset);
      ime.setImageTintList(ColorStateList.valueOf(color));
      GradientDrawable mask = new GradientDrawable();
      mask.setShape(GradientDrawable.OVAL);
      mask.setColor(Color.WHITE);
      ime.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(color, 0.12f)), null, mask));

      // SystemUI decides whether there are enough IMEs to show the switcher on attach.
      int padding = Math.round(16 * density), trailing = Math.round(56 * density);
      align(entry, ime, padding, trailing);
      row.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> align(entry, ime, padding, trailing));
    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
      // An unrecognized SystemUI layout keeps its own styling and input callbacks.
    }
  }

  private static void align(EditText entry, ImageView ime, int padding, int trailing) {
    boolean hasButton = ime.getVisibility() == View.VISIBLE;
    int end = hasButton ? trailing : padding;
    int gravity = hasButton ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER;
    if (entry.getGravity() != gravity) entry.setGravity(gravity);
    if (entry.getPaddingStart() != padding || entry.getPaddingEnd() != end
        || entry.getPaddingTop() != 0 || entry.getPaddingBottom() != 0)
      entry.setPaddingRelative(padding, 0, end, 0);
  }

  private static GradientDrawable border(float density, int color, int width) {
    GradientDrawable shape = new GradientDrawable();
    shape.setCornerRadius(28 * density);
    shape.setColor(Color.TRANSPARENT);
    shape.setStroke(Math.max(1, Math.round(width * density)), color);
    return shape;
  }

  private static int dimension(Context context, String name, int fallbackDp) {
    var resources = context.getResources();
    int id = resources.getIdentifier(name, "dimen", Protocol.TARGET);
    return id == 0 ? Math.round(fallbackDp * resources.getDisplayMetrics().density)
        : resources.getDimensionPixelSize(id);
  }

  private static int alpha(int color, float opacity) {
    return (color & 0x00ffffff) | (Math.round(opacity * 255) << 24);
  }
}
