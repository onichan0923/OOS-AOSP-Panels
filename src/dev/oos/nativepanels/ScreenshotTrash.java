package dev.oos.nativepanels;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.ForkJoinPool;

/** OOS Screenshot 17.11.10. Bind only to the CaptureData belonging to the displayed request. */
final class ScreenshotTrash extends TextView {
  record Binding(Field request, Field data, Field uri) {
    static Binding resolve(Class<?> layer) {
      try {
        Field request = layer.getDeclaredField("n");
        Field data = request.getType().getDeclaredField("g");
        Field uri = data.getType().getDeclaredField("o");
        // The request and save data have obfuscated names. Reject a changed schema.
        if (uri.getType() != Uri.class || data.getType().getDeclaredField("a").getType() != android.graphics.Bitmap.class
            || data.getType().getDeclaredField("b").getType() != android.graphics.Rect.class
            || request.getType().getDeclaredField("d").getType() != android.graphics.Bitmap.class) return null;
        return new Binding(request, data, uri);
      } catch (ReflectiveOperationException | RuntimeException unsupported) { return null; }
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

  ScreenshotTrash(View layer, Binding binding, ShelfPalette palette) {
    super(layer.getContext());
    this.layer = layer;
    this.binding = binding;
    failure = palette.resources().getString(R.string.screenshot_trash_failed);
    setContentDescription(palette.resources().getString(R.string.screenshot_trash));
    setTextColor(palette.foreground);
    setOnClickListener(v -> {
      if (!isEnabled()) return;
      try {
        Object request = binding.request.get(layer);
        if (request == null) { failed(); return; }
        setEnabled(false);
        waitForSave(request, binding.data.get(request), null, 20);
      } catch (ReflectiveOperationException | RuntimeException error) { failed(); }
    });
  }

  // Saving may still be in flight. Never substitute "the latest image" or follow a new capture.
  private void waitForSave(Object request, Object data, Uri expected, int retries) {
    try {
      if (!isAttachedToWindow() || binding.request.get(layer) != request) { setEnabled(true); return; }
      Object current = binding.data.get(request);
      if (data != null && current != data) { failed(); return; }
      Uri uri = current == null ? null : (Uri) binding.uri.get(current);
      if (expected != null && !expected.equals(uri)) { failed(); return; }
      if (uri == null && retries > 0) {
        main.postDelayed(() -> waitForSave(request, current, uri, retries - 1), 80);
        return;
      }
      if (!imageItem(uri)) { failed(); return; }
      ContentResolver resolver = getContext().getContentResolver();
      ForkJoinPool.commonPool().execute(() -> {
        boolean moved;
        try { moved = trash(resolver, uri); }
        catch (RuntimeException denied) { main.post(this::failed); return; }
        main.post(() -> {
          try {
            if (!moved && retries > 0) {
              waitForSave(request, current, uri, retries - 1);
              return;
            }
            setEnabled(true);
            if (!moved) { failed(); return; }
            if (isAttachedToWindow() && binding.request.get(layer) == request && binding.data.get(request) == current
                && uri.equals(binding.uri.get(current)))
              layer.performClick();
          } catch (ReflectiveOperationException | RuntimeException ignored) { setEnabled(true); }
        });
      });
    } catch (ReflectiveOperationException | RuntimeException error) { failed(); }
  }

  private void failed() {
    setEnabled(true);
    Toast.makeText(getContext(), failure, Toast.LENGTH_SHORT).show();
  }
}
