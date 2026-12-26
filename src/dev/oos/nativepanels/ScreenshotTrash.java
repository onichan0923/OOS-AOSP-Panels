package dev.oos.nativepanels;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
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
  record Binding(Field request, Field mapper, Field published, Field data, Field file, Field savedUri,
      Method exiting, Method dismiss) {
    static Binding resolve(Class<?> layer) {
      try {
        Field request = layer.getDeclaredField("n");
        Field data = request.getType().getDeclaredField("g");
        Field file = data.getType().getDeclaredField("l");
        Field savedUri = file.getType().getDeclaredField("g");
        Field mapper = Reflect.optionalField(request.getType(), "c0");
        Field published = mapper == null ? null : Reflect.optionalField(mapper.getType(), "b");
        if (published != null && (published.getType() != Uri.class
            || !java.lang.reflect.Modifier.isVolatile(published.getModifiers()))) published = null;
        Method exiting = layer.getMethod("setNotTouchableWhenExit", boolean.class);
        Method dismiss = layer.getDeclaredMethod("s", boolean.class);
        // The request and save data have obfuscated names. Reject a changed schema.
        if (savedUri.getType() != Uri.class
            || exiting.getReturnType() != void.class || dismiss.getReturnType() != void.class
            || data.getType().getDeclaredField("a").getType() != android.graphics.Bitmap.class
            || data.getType().getDeclaredField("b").getType() != android.graphics.Rect.class
            || request.getType().getDeclaredField("d").getType() != android.graphics.Bitmap.class) return null;
        return new Binding(request, mapper, published, data, file, savedUri, exiting, dismiss);
      } catch (ReflectiveOperationException | RuntimeException unsupported) { return null; }
    }

    Uri item(Object request) throws IllegalAccessException {
      // SaveTask.i publishes the final URI to this request's DragMapper after
      // onSavedToFile. CaptureData.o can still point to the preliminary insert.
      Object target = published == null ? null : mapper.get(request);
      if (target != null) return (Uri) published.get(target);
      Object capture = data.get(request);
      Object result = capture == null ? null : file.get(capture);
      return result == null ? null : (Uri) savedUri.get(result);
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

  enum Result { PENDING, VISIBLE, UNMOVED, TRASHED, CONFIRMATION, FAILED, TIMEOUT }

  private static final String[] COLUMNS = {MediaStore.MediaColumns.IS_PENDING,
      MediaStore.MediaColumns.IS_TRASHED, MediaStore.MediaColumns.DATA};

  static Result status(ContentResolver resolver, Uri uri) {
    Bundle query = new Bundle();
    query.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);
    query.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
    try (Cursor row = resolver.query(uri, COLUMNS, query, null)) {
      if (row == null || !row.moveToFirst() || row.getInt(0) != 0) return Result.PENDING;
      if (row.getInt(1) == 0) return Result.VISIBLE;
      // Match OOS UriHelper: a flag without the corresponding file move can
      // leave an ordinary screenshot in Gallery. Never store or log the path.
      String path = row.getString(2);
      return path == null || path.isEmpty() || path.contains(".trashed-") ? Result.TRASHED : Result.UNMOVED;
    }
  }

  static Result trash(ContentResolver resolver, Uri uri) {
    if (!imageItem(uri)) return Result.FAILED;
    Result before = status(resolver, uri);
    if (before == Result.PENDING || before == Result.TRASHED) return before;
    ContentValues values = new ContentValues();
    values.put(MediaStore.MediaColumns.IS_TRASHED, 1);
    Bundle options = new Bundle();
    // MediaStore.QUERY_ARG_ALLOW_MOVEMENT can default to false for system components.
    options.putBoolean("android:query-arg-allow-movement", true);
    options.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_EXCLUDE);
    options.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
    resolver.update(uri, values, options);
    return status(resolver, uri);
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
      Uri item = binding.item(request);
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
      waitForSave(request, item, 50);
    } catch (ReflectiveOperationException | RuntimeException error) { failed(error.getClass().getSimpleName()); }
  }

  private void waitForSave(Object request, Uri item, int retries) {
    try {
      Uri saved = item == null ? binding.item(request) : item;
      if (saved == null) {
        if (retries == 0) { failed("save timeout"); return; }
        main.postDelayed(() -> waitForSave(request, null, retries - 1), 100);
        return;
      }
      if (!imageItem(saved)) { failed("unsupported item"); return; }
      ForkJoinPool.commonPool().execute(() -> move(saved, retries));
    } catch (ReflectiveOperationException | RuntimeException error) { failed(error.getClass().getSimpleName()); }
  }

  private void move(Uri item, int retries) {
    ContentResolver resolver = getContext().getContentResolver();
    try {
      Result result = trash(resolver, item);
      if (result == Result.PENDING) {
        if (retries == 0) main.post(() -> failed("publish timeout"));
        else main.postDelayed(() -> waitForSave(null, item, retries - 1), 100);
        return;
      }
      if (result == Result.TRASHED) {
        report(result);
        return;
      }
      Log.w("Shirasagi", "Screenshot trash verification: " + result);
    } catch (RuntimeException error) {
      Log.w("Shirasagi", "Screenshot trash update: " + error.getClass().getSimpleName());
    }
    // A denied or ignored direct update must not turn into a permanent delete.
    try {
      PendingIntent confirm = MediaStore.createTrashRequest(resolver, List.of(item), true);
      if (android.os.Build.VERSION.SDK_INT >= 34) {
        Bundle options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
        confirm.send(getContext(), 0, null, null, null, null, options);
      } else confirm.send();
      report(Result.CONFIRMATION);
    } catch (PendingIntent.CanceledException | RuntimeException error) {
      main.post(() -> failed(error.getClass().getSimpleName()));
    }
  }

  private void report(Result result) {
    try {
      getContext().getContentResolver().call(CombinedQsSettings.SCREENSHOT_URI,
          CombinedQsSettings.SCREENSHOT, result.name(), null);
    } catch (RuntimeException ignored) { /* Diagnostics are optional. */ }
  }

  private void failed(String reason) {
    Log.w("Shirasagi", "Screenshot trash failed: " + reason);
    ForkJoinPool.commonPool().execute(() -> report(reason.endsWith("timeout") ? Result.TIMEOUT : Result.FAILED));
    Toast.makeText(getContext().getApplicationContext(), failure, Toast.LENGTH_SHORT).show();
  }
}
