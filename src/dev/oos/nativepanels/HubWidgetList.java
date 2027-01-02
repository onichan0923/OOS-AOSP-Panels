package dev.oos.nativepanels;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import java.util.List;
import java.util.concurrent.ForkJoinPool;

/** Thumbnail-only picker. Never allocate a widget ID or bind a widget to preview it. */
final class HubWidgetList extends BaseAdapter {
  record Choice(AppWidgetProviderInfo info, String app, String name) {}
  private record Images(Drawable icon, Drawable preview, RemoteViews layout) {}
  private final List<Choice> choices;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final LruCache<Choice, Images> cache = new LruCache<>(12);
  private volatile boolean closed;

  HubWidgetList(List<Choice> choices) { this.choices = choices; }

  @Override public int getCount() { return choices.size(); }
  @Override public Choice getItem(int position) { return choices.get(position); }
  @Override public long getItemId(int position) { return position; }

  static String size(AppWidgetProviderInfo info, float density) {
    if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0 && info.targetCellHeight > 0)
      return info.targetCellWidth + " × " + info.targetCellHeight;
    if (info.minWidth <= 0 || info.minHeight <= 0 || !(density > 0)) return "";
    // The package manager converts the declared minimum dimensions to pixels.
    return Math.round(info.minWidth / density) + " × " + Math.round(info.minHeight / density) + " dp";
  }

  @Override public View getView(int position, View recycled, ViewGroup parent) {
    Row row = recycled instanceof Row r ? r : new Row(parent.getContext());
    Choice choice = getItem(position);
    row.bind(choice);
    if (closed) return row;
    Images cached = cache.get(choice);
    if (cached != null) row.display(cached);
    else {
      Context app = row.getContext().getApplicationContext();
      ForkJoinPool.commonPool().execute(() -> {
        if (closed) return;
        Images images = load(app, choice.info);
        main.post(() -> {
          if (closed || row.bound != choice) return;
          Drawable preview = images.layout == null ? null : snapshot(row, images.layout);
          if (preview == null) preview = images.preview;
          Images ready = new Images(images.icon, preview, null);
          cache.put(choice, ready);
          row.display(ready);
        });
      });
    }
    return row;
  }

  void close() {
    closed = true;
    cache.evictAll();
  }

  private static Images load(Context context, AppWidgetProviderInfo info) {
    Drawable icon = null, preview = null;
    RemoteViews layout = null;
    int dpi = context.getResources().getDisplayMetrics().densityDpi;
    try { icon = context.getPackageManager().getApplicationIcon(info.provider.getPackageName()); }
    catch (Exception ignored) {}
    if (Build.VERSION.SDK_INT >= 35 && info.generatedPreviewCategories != 0) {
      int category = (info.generatedPreviewCategories & AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD) != 0
          ? AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD : AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN;
      try {
        layout = AppWidgetManager.getInstance(context).getWidgetPreview(info.provider, info.getProfile(), category);
      } catch (RuntimeException ignored) {}
    }
    if (layout == null && Build.VERSION.SDK_INT >= 31 && info.previewLayout != 0) {
      try { layout = new RemoteViews(info.provider.getPackageName(), info.previewLayout); }
      catch (RuntimeException ignored) {}
    }
    try { if (info.previewImage != 0) preview = info.loadPreviewImage(context, dpi); }
    catch (RuntimeException ignored) {}
    if (icon == null) {
      try { icon = info.loadIcon(context, dpi); } catch (RuntimeException ignored) {}
    }
    return new Images(icon, preview, layout);
  }

  // Use the provider's preview only. No click targets or live RemoteViews enter the list.
  private static Drawable snapshot(Row row, RemoteViews layout) {
    try {
      Context context = row.getContext();
      AppWidgetProviderInfo info = row.bound.info;
      int width = Math.min(row.dp(360), Math.max(row.dp(72), info.minWidth));
      int height = Math.min(row.dp(240), Math.max(row.dp(60), info.minHeight));
      View child = layout.apply(context, new FrameLayout(context));
      child.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
      child.layout(0, 0, width, height);
      float scale = Math.min((float)row.dp(96) / width, (float)row.dp(68) / height);
      Bitmap image = Bitmap.createBitmap(Math.round(width * scale), Math.round(height * scale),
          Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(image);
      canvas.scale(scale, scale);
      child.draw(canvas);
      return new BitmapDrawable(row.getResources(), image);
    } catch (RuntimeException | LinkageError unavailable) { return null; }
  }

  static final class Row extends LinearLayout {
    final ImageView icon, preview;
    final TextView title, detail;
    Choice bound;

    Row(Context context) {
      super(context);
      setOrientation(HORIZONTAL);
      setGravity(Gravity.CENTER_VERTICAL);
      setPaddingRelative(dp(20), dp(10), dp(16), dp(10));
      icon = image();
      addView(icon, new LayoutParams(dp(36), dp(36)));
      LinearLayout labels = new LinearLayout(context);
      labels.setOrientation(VERTICAL);
      labels.setPaddingRelative(dp(12), 0, dp(8), 0);
      title = new TextView(context);
      title.setTextSize(16);
      detail = new TextView(context);
      detail.setTextSize(13);
      var colours = context.obtainStyledAttributes(new int[]{android.R.attr.textColorSecondary});
      try {
        var secondary = colours.getColorStateList(0);
        if (secondary != null) detail.setTextColor(secondary);
      } finally { colours.recycle(); }
      labels.addView(title);
      labels.addView(detail);
      addView(labels, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
      preview = image();
      addView(preview, new LayoutParams(dp(88), dp(62)));
    }

    int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }

    private ImageView image() {
      ImageView view = new ImageView(getContext());
      view.setScaleType(ImageView.ScaleType.FIT_CENTER);
      view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
      return view;
    }

    void bind(Choice choice) {
      bound = choice;
      title.setText(choice.name);
      String dimensions = size(choice.info, getResources().getDisplayMetrics().density);
      String owner = choice.name.equals(choice.app) ? "" : choice.app;
      String text = owner.isEmpty() || dimensions.isEmpty() ? owner + dimensions : owner + " · " + dimensions;
      detail.setText(text);
      detail.setVisibility(text.isEmpty() ? GONE : VISIBLE);
      icon.setImageDrawable(null);
      preview.setImageDrawable(null);
      preview.setVisibility(GONE);
    }

    void display(Images images) {
      icon.setImageDrawable(images.icon);
      preview.setImageDrawable(images.preview);
      preview.setVisibility(images.preview == null ? GONE : VISIBLE);
    }
  }
}
