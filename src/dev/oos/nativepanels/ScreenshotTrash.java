package dev.oos.nativepanels;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ForkJoinPool;

/** OOS Screenshot 17.11.10. Bind only to the CaptureData belonging to the displayed request. */
final class ScreenshotTrash extends TextView {
  record Binding(Field request, Field data, Field uri, Field file, Field savedUri, Method exiting, Method dismiss) {
    static Binding resolve(Class<?> layer) {
      try {
        Field request = layer.getDeclaredField("n");
        Field data = request.getType().getDeclaredField("g");
        Field uri = data.getType().getDeclaredField("o");
        Field file = data.getType().getDeclaredField("l");
        Field savedUri = file.getType().getDeclaredField("g");
        Method exiting = layer.getMethod("setNotTouchableWhenExit", boolean.class);
        Method dismiss = layer.getDeclaredMethod("s", boolean.class);
        // The request and save data have obfuscated names. Reject a changed schema.
        if (uri.getType() != Uri.class || savedUri.getType() != Uri.class
            || exiting.getReturnType() != void.class || dismiss.getReturnType() != void.class
            || data.getType().getDeclaredField("a").getType() != android.graphics.Bitmap.class
            || data.getType().getDeclaredField("b").getType() != android.graphics.Rect.class
            || request.getType().getDeclaredField("d").getType() != android.graphics.Bitmap.class) return null;
        return new Binding(request, data, uri, file, savedUri, exiting, dismiss);
      } catch (ReflectiveOperationException | RuntimeException unsupported) { return null; }
    }

    Uri item(Object capture) throws IllegalAccessException {
      if (capture == null) return null;
      Object result = file.get(capture);
      Uri saved = result == null ? null : (Uri) savedUri.get(result);
      return saved != null ? saved : (Uri) uri.get(capture);
    }
  }

  static boolean imageItem(Uri uri) {
    if (uri == null || !"content".equals(uri.getScheme()) || !MediaStore.AUTHORITY.equals(uri.getAuthority())
        || uri.getQuery() != null || uri.getFragment() != null) return false;
    List<String> path = uri.getPathSegments();
    if (path.size() != 4 || !path.get(1).equals("images") || !path.get(2).equals("media")
        || !path.get(3).matches("[1-9][0-9]*")) return false;
    return path.get(0).equals(MediaStore.VOLUME_EXTERNAL) || path.get(0).equals(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        || path.get(0).matches("[0-9a-fA-F]{4}-[0-9a-fA-F]{4}");
  }

  static boolean trash(ContentResolver resolver, Uri uri) {
    if (!imageItem(uri)) return false;
    ContentValues values = new ContentValues();
    values.put(MediaStore.MediaColumns.IS_TRASHED, 1);
    return resolver.update(uri, values, MediaStore.MediaColumns.IS_PENDING + "=0", null) == 1;
  }

  private final View layer;
  private final Binding binding;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final String failure;
  private Object submitted;

  ScreenshotTrash(View layer, Binding binding, ShelfPalette palette) {
    super(layer.getContext());
    this.layer = layer;
    this.binding = binding;
    failure = palette.resources().getString(R.string.screenshot_trash_failed);
    setContentDescription(palette.resources().getString(R.string.screenshot_trash));
    setTextColor(palette.foreground);
    setOnClickListener(v -> submit());
  }

  private void submit() {
    try {
      Object request = binding.request.get(layer);
      if (request == null) { failed("missing request"); return; }
      if (request == submitted) return;
      Object capture = binding.data.get(request);
      Uri item = binding.item(capture);
      if (item != null && !imageItem(item)) { failed("unsupported item"); return; }
      submitted = request;
      // Same exit as FloatWindowLayer's ClickExit. A background performClick can
      // be ignored by the host, and a later callback could close a newer window.
      try {
        binding.exiting.invoke(layer, true);
        binding.dismiss.invoke(layer, true);
      } catch (ReflectiveOperationException | RuntimeException error) {
        binding.exiting.invoke(layer, false);
        submitted = null;
        failed("dismiss");
        return;
      }
      waitForSave(request, capture, item, 50);
    } catch (ReflectiveOperationException | RuntimeException error) { failed(error.getClass().getSimpleName()); }
  }

  // The window can be gone by the time OOS publishes FileData. Follow only
  // this request until it has an item, then retry only that exact MediaStore ID.
  private void waitForSave(Object request, Object capture, Uri item, int retries) {
    try {
      if (item == null) {
        Object data = capture == null ? binding.data.get(request) : capture;
        Uri saved = binding.item(data);
        if (saved == null) {
          if (retries == 0) { failed("save timeout"); return; }
          main.postDelayed(() -> waitForSave(request, data, null, retries - 1), 100);
          return;
        }
        waitForSave(request, data, saved, retries);
        return;
      }
      if (!imageItem(item)) { failed("unsupported item"); return; }
      ContentResolver resolver = getContext().getContentResolver();
      ForkJoinPool.commonPool().execute(() -> {
        try {
          if (trash(resolver, item)) return;
          if (retries == 0) main.post(() -> failed("item still pending"));
          else main.postDelayed(() -> waitForSave(null, null, item, retries - 1), 100);
        } catch (RuntimeException error) { main.post(() -> failed(error.getClass().getSimpleName())); }
      });
    } catch (ReflectiveOperationException | RuntimeException error) { failed(error.getClass().getSimpleName()); }
  }

  private void failed(String reason) {
    Log.w("Shirasagi", "Screenshot trash failed: " + reason);
    Toast.makeText(getContext().getApplicationContext(), failure, Toast.LENGTH_SHORT).show();
  }
}
