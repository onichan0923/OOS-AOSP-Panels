package dev.oos.nativepanels;

import android.view.View;
import android.widget.FrameLayout;

/** Keep the Compose size unless the QS header cannot fit the full artwork. */
final class QsBatteryView extends FrameLayout {
  private final View artwork;

  QsBatteryView(View artwork) {
    super(artwork.getContext());
    this.artwork = artwork;
    artwork.setPivotX(0f);
    artwork.setPivotY(0f);
    addView(artwork, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
  }

  @Override protected void onMeasure(int widthSpec, int heightSpec) {
    int unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
    artwork.measure(unbounded, unbounded);
    int width = artwork.getMeasuredWidth(), height = artwork.getMeasuredHeight();
    float scale = 1f;
    if (width > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED)
      scale = Math.min(scale, MeasureSpec.getSize(widthSpec) / (float)width);
    if (height > 0 && MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED)
      scale = Math.min(scale, MeasureSpec.getSize(heightSpec) / (float)height);
    artwork.setScaleX(scale);
    artwork.setScaleY(scale);
    setMeasuredDimension(resolveSize(Math.round(width * scale), widthSpec),
        resolveSize(Math.round(height * scale), heightSpec));
  }

  @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
    artwork.layout(0, 0, artwork.getMeasuredWidth(), artwork.getMeasuredHeight());
  }
}
