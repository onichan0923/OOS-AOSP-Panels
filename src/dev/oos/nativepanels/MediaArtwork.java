package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.os.Looper;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.concurrent.ForkJoinPool;

/** Same-track recovery inspired by OplusX (酷安@冰神纪元). Keep ReMedia's own
 * CardBackground, crop, contrast, transitions and fallback for streams without artwork. */
final class MediaArtwork {
  private static final String MEDIA = "com.android.systemui.media.remedia.";
  private final PanelRuntime runtime;
  private final MediaEntryBridge.Store store;
  private final Method create, read, write, drawable, artwork;
  private final Field session, data;
  private final Constructor<?> loaded;
  private final Source cardSource, entrySource;
  private final LinkedHashMap<Object, Slot> recent = new LinkedHashMap<>(4, .75f, true);
  private boolean composing;

  record Track(Object id, Object token, String pkg, String title, String artist) {
    boolean identified() { return id != null && token != null && !pkg.isEmpty() && !title.isEmpty(); }
    boolean matches(MediaMetadata meta) {
      if (meta == null) return false;
      String name = text(meta.getText(MediaMetadata.METADATA_KEY_TITLE));
      String by = text(meta.getText(MediaMetadata.METADATA_KEY_ARTIST));
      if (name.isEmpty()) name = text(meta.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
      if (by.isEmpty()) by = text(meta.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
      return title.equals(name) && artist.equals(by);
    }
  }

  private record Source(Method id, Method token, Method pkg, Method title, Method artist) {
    Source(Class<?> type, String song, String by) throws NoSuchMethodException {
      this(type.getMethod("getInstanceId"), type.getMethod("getToken"), type.getMethod("getPackageName"),
          type.getMethod(song), type.getMethod(by));
    }
    Track track(Object owner) throws ReflectiveOperationException {
      return new Track(id.invoke(owner), token.invoke(owner), text(pkg.invoke(owner)),
          text(title.invoke(owner)), text(artist.invoke(owner)));
    }
  }

  static final class Slot {
    final Track track;
    Object icon, state;
    boolean pending;
    int attempts;
    Slot(Track track) { this.track = track; }
    boolean accepts(Track current, Slot active) {
      return this == active && icon == null && track.equals(current);
    }
  }

  MediaArtwork(PanelRuntime runtime, MediaEntryBridge.Store store, Class<?> renderer, Class<?> composer,
      Class<?> raw, Method create, Method read, Method write) throws ReflectiveOperationException {
    this.runtime = runtime;
    this.store = store;
    this.create = create;
    this.read = read;
    this.write = write;
    Class<?> vm = runtime.type(MEDIA + "ui.viewmodel.MediaViewModel$cards$2$1$1");
    session = Reflect.field(vm, "$session");
    data = Reflect.field(runtime.type(MEDIA + "domain.interactor.MediaInteractorImpl$toMediaSessionModel$1"), "$dataModel");
    cardSource = new Source(data.getType(), "getTitle", "getSubtitle");
    entrySource = new Source(raw, "getSong", "getArtist");
    artwork = raw.getMethod("getArtwork");
    Class<?> icon = runtime.type("com.android.systemui.common.shared.model.Icon$Loaded");
    drawable = icon.getMethod("getDrawable");
    loaded = icon.getDeclaredConstructor(Drawable.class,
        runtime.type("com.android.systemui.common.shared.model.ContentDescription"));
    loaded.setAccessible(true);
    Method card = Reflect.uniqueMethod(renderer, m -> m.getName().equals("Card")
        && m.getParameterCount() == 9 && m.getParameterTypes()[7] == composer);
    Method background = Reflect.method(vm, "getBackground");
    ShadeLayout layout = runtime.combinedQs.layout;
    runtime.module.hook(card).setId("native-panels:artwork-scope")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          if (Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
          boolean previous = composing;
          // Compose may request a card just before the host view becomes visible.
          composing = layout.compositionOwner(chain.getArg(7)) != null && layout.unlockedStack();
          try { return chain.proceed(); } finally { composing = previous; }
        });
    runtime.module.hook(background).setId("native-panels:missing-artwork")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object original = chain.proceed();
          if (!composing || Looper.myLooper() != Looper.getMainLooper()) return original;
          try { return resolve(chain.getThisObject(), original); }
          catch (Exception | LinkageError error) { layout.warn(error); return original; }
        });
    runtime.module.deoptimize(card);
  }

  private static String text(Object value) { return value instanceof CharSequence s ? s.toString().trim() : ""; }
  private static boolean usable(Bitmap b) { return b != null && !b.isRecycled() && b.getWidth() > 1 && b.getHeight() > 1; }

  private boolean valid(Object icon) throws ReflectiveOperationException {
    if (!drawable.getDeclaringClass().isInstance(icon)) return false;
    Drawable value = (Drawable)drawable.invoke(icon);
    while (value instanceof DrawableWrapper wrapper) value = wrapper.getDrawable();
    return value instanceof BitmapDrawable bitmap ? usable(bitmap.getBitmap()) : value != null;
  }

  private Object resolve(Object card, Object original) throws Exception {
    Object source = session.get(card);
    if (!data.getDeclaringClass().isInstance(source)) return original;
    Track track = cardSource.track(data.get(source));
    if (!track.identified() || !(track.token instanceof MediaSession.Token)) return original;
    Slot slot = recent.get(track.id);
    if (slot == null || !slot.track.equals(track)) {
      slot = new Slot(track);
      recent.put(track.id, slot);
      if (recent.size() > 4) recent.remove(recent.keySet().iterator().next());
    }
    if (valid(original)) {
      slot.icon = original;
      return original;
    }
    // Leave other valid SystemUI drawables alone.
    if (original != null && !drawable.getDeclaringClass().isInstance(original)) return original;
    if (valid(slot.icon)) return slot.icon;
    slot.icon = null;
    if (slot.state == null) slot.state = create.invoke(null, (Object)null);
    Object restored = read.invoke(slot.state);
    if (valid(restored)) return restored;
    if (!slot.pending && slot.attempts < 2) request(slot);
    return original;
  }

  private Object current(Slot slot) throws Exception {
    if (recent.get(slot.track.id) != slot || slot.icon != null) return null;
    Object raw = store.entries().get(slot.track.id);
    return raw != null && slot.accepts(entrySource.track(raw), recent.get(slot.track.id)) ? raw : null;
  }

  private void request(Slot slot) throws Exception {
    Object raw = current(slot);
    Context context = runtime.systemUiContext(null);
    if (raw == null || context == null) return;
    Icon icon = (Icon)artwork.invoke(raw);
    slot.attempts++;
    slot.pending = true;
    ForkJoinPool.commonPool().execute(() -> {
      Bitmap image = lookup(context, slot.track, icon);
      runtime.main.post(() -> {
        try {
          slot.pending = false;
          if (current(slot) == null) return;
          if (usable(image)) {
            Object value = loaded.newInstance(new BitmapDrawable(context.getResources(), image), null);
            write.invoke(slot.state, value);
          } else if (slot.attempts < 2) {
            slot.pending = true;
            runtime.main.postDelayed(() -> {
              slot.pending = false;
              try { request(slot); } catch (Exception ignored) { /* Session ended. */ }
            }, 350);
          }
        } catch (Exception | LinkageError e) { runtime.combinedQs.layout.warn(e); }
      });
    });
  }

  private static Bitmap lookup(Context context, Track track, Icon icon) {
    try {
      if (icon != null && (icon.getType() == Icon.TYPE_BITMAP || icon.getType() == Icon.TYPE_ADAPTIVE_BITMAP)
          && icon.loadDrawable(context) instanceof BitmapDrawable d && usable(d.getBitmap())) return d.getBitmap();
      MediaController controller = new MediaController(context, (MediaSession.Token)track.token);
      if (!track.pkg.equals(controller.getPackageName())) return null;
      MediaMetadata m = controller.getMetadata();
      if (!track.matches(m)) return null;
      Bitmap b = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
      if (!usable(b)) b = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
      return usable(b) ? b : m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
    } catch (RuntimeException unavailable) { return null; }
  }

  void clear() { recent.clear(); }
}
