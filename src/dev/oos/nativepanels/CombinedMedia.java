package dev.oos.nativepanels;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Objects;

/** Hosts SystemUI's Compose media carousel and feeds it SystemUI's own filtered MediaData. */
final class CombinedMedia {
  private static final String MEDIA = "com.android.systemui.media.";
  private final PanelRuntime runtime;
  private final ShadeLayout layout;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final MediaEntryBridge entries = new MediaEntryBridge();
  private Object model, filter, listener, published;
  private MediaPlayerEvents playerEvents;
  private MediaArtwork artwork;
  private volatile Object repository;
  private volatile Context mediaContext;
  private volatile boolean transportReady;
  private int restoredActions;
  private final TransportCache transport = new TransportCache();
  private final MediaRipple ripple;
  private Field userEntries;
  private Class<?> listenerType;
  private Method getState, setState, getEntries, getValue, getId, getToken, isPlaying,
      hasActive, hasAny, isSwipedAway, add, remove, addListener, removeListener;
  private final MediaDiagnostics diagnostics = new MediaDiagnostics();
  private boolean installed;
  private boolean movablePlayer;
  private Scenes currentScenes = Scenes.LEGACY;
  final QsExpansionFrames frames = new QsExpansionFrames();
  Scenes currentScenes() { return currentScenes; }
  private record Feed(Object repository, Object interactor) {}

  // Stored inside the scene's replace group. Never share callbacks between the
  // two scenes, or retain the Composer, Xposed chain or a disposed fragment.
  record Slot(Object factory, Object presentation, Object behavior, Object dismiss,
      Object visible, Object location, Object expansion, Object content) {
    boolean matches(Object factory, Object presentation, Object behavior, Object dismiss,
        Object visible, Object location, Object expansion) {
      return this.factory == factory && this.presentation == presentation && this.behavior == behavior
          && this.dismiss == dismiss && this.visible == visible && this.location == location
          && this.expansion == expansion;
    }
  }

  enum Scenes {
    LEGACY, EMPTY, SHARED, EXPANDED_ONLY;

    static Scenes fromCards(boolean any, boolean active, boolean dismissed) {
      if (!any) return EMPTY;
      return active && !dismissed ? SHARED : EXPANDED_ONLY;
    }

    boolean visible(boolean compact) {
      return this == SHARED || (this == EXPANDED_ONLY && !compact);
    }
  }
  private boolean listening;
  private final Runnable refresh = this::refresh;
  private final MediaEntryBridge.Store store = new MediaEntryBridge.Store() {
    public Map<?, ?> entries() throws Exception { return (Map<?, ?>)getValue.invoke(getEntries.invoke(repository)); }
    public boolean dismissed() throws Exception { return (Boolean)isSwipedAway.invoke(repository); }
    public void add(Object data) throws Exception { add.invoke(repository, data); }
    public void remove(Object id, Object data) throws Exception { remove.invoke(repository, id, data); }
  };

  CombinedMedia(PanelRuntime runtime, ShadeLayout layout) {
    this.runtime = runtime;
    this.layout = layout;
    ripple = new MediaRipple(layout);
  }

  void install(Class<?> composer) throws Exception {
    Class<?> vm = runtime.type("com.android.systemui.qs.composefragment.viewmodel.QSFragmentComposeViewModel");
    Class<?> slotClass = runtime.type("com.android.systemui.qs.composefragment.QSFragmentComposeKt");
    Class<?> modifier = runtime.type("androidx.compose.ui.Modifier");
    Class<?> function = runtime.type("kotlin.jvm.functions.Function0");
    Class<?> renderer = runtime.type(MEDIA + "remedia.ui.compose.MediaKt");
    Class<?> factory = runtime.type(MEDIA + "remedia.ui.viewmodel.MediaViewModel$Factory");
    Class<?> style = runtime.type(MEDIA + "remedia.ui.compose.MediaPresentationStyle");
    Class<?> behavior = runtime.type(MEDIA + "remedia.ui.compose.MediaUiBehavior");
    Class<?> location = runtime.type(MEDIA + "remedia.ui.compose.Media$Location");
    Method render = renderer.getDeclaredMethod("Media", factory, style, behavior, function, modifier,
        function, function, location, function, composer, int.class, int.class);
    Method slot = slotClass.getDeclaredMethod("MediaObject", runtime.type("com.android.compose.animation.scene.ContentScope"),
        runtime.type(MEDIA + "controls.ui.view.MediaHost"), modifier, factory, style, function,
        behavior, function, location, function, composer, int.class, int.class);
    Object base = modifier.getField("Companion").get(null);
    CompactEndpoint endpoint = compactEndpoint(style, modifier, base);
    Method makeState = runtime.type("androidx.compose.runtime.SnapshotStateKt").getMethod("mutableStateOf$default", Object.class);
    published = makeState.invoke(null, (Object)null);
    getState = runtime.type("androidx.compose.runtime.State").getMethod("getValue");
    setState = runtime.type("androidx.compose.runtime.MutableState").getMethod("setValue", Object.class);
    getValue = runtime.type("kotlinx.coroutines.flow.StateFlow").getMethod("getValue");
    Class<?> data = runtime.type(MEDIA + "controls.shared.model.MediaData");
    Class<?> repo = runtime.type(MEDIA + "remedia.data.repository.MediaRepositoryImpl");
    Class<?> id = runtime.type("com.android.internal.logging.InstanceId");
    isSwipedAway = repo.getMethod("isSwipedAway");
    getEntries = repo.getMethod("getCurrentUserEntries");
    getId = data.getMethod("getInstanceId");
    getToken = data.getMethod("getToken");
    isPlaying = data.getMethod("isPlaying");
    Class<?> interactor = runtime.type(MEDIA + "remedia.domain.interactor.MediaInteractor");
    hasActive = interactor.getMethod("getHasActiveMedia");
    hasAny = interactor.getMethod("getHasAnyMedia");
    add = repo.getMethod("addCurrentUserMediaEntry", data);
    remove = repo.getMethod("removeCurrentUserMediaEntry", id, data);
    Class<?> scene = runtime.type("com.android.compose.animation.scene.ContentScope");
    Class<?> key = runtime.type("com.android.compose.animation.scene.ElementKey");
    Class<?> three = runtime.type("kotlin.jvm.functions.Function3");
    Class<?> keys = runtime.type(MEDIA + "remedia.ui.compose.Media$Elements");
    Object carousel = keys.getMethod("getMediaCarousel").invoke(keys.getField("INSTANCE").get(null));
    Method element = scene.getMethod("Element", key, modifier, three, composer, int.class);
    MovableMedia movable = MovableMedia.resolve(runtime, modifier, three, composer, base);
    Object compactLocation = location.getField("SHADE").get(null);
    Method remember = runtime.type("androidx.compose.runtime.internal.ComposableLambdaKt")
        .getMethod("rememberComposableLambda", int.class, boolean.class, Object.class, composer, int.class);
    Object unit = runtime.type("kotlin.Unit").getField("INSTANCE").get(null);
    Method begin = composer.getMethod("startReplaceGroup", int.class);
    Method end = composer.getMethod("endReplaceGroup");
    Method cached = composer.getMethod("rememberedValue");
    Method save = composer.getMethod("updateRememberedValue", Object.class);
    // MediaObject on this ROM retained only the old AndroidView branch, but still
    // receives all the dependencies for the Android 17 Compose player.
    runtime.module.hook(slot).setId("native-panels:systemui-media").intercept(c -> {
      Object composition = c.getArg(10);
      ShadeDecor owner = layout.compositionOwner(composition);
      if (owner == null) return c.proceed();
      Scenes scenes = scenes();
      currentScenes = scenes;
      if (scenes == Scenes.LEGACY) return c.proceed();
      Object where = c.getArg(8);
      boolean compact = where == compactLocation;
      boolean move = scenes == Scenes.SHARED && movable != null && !owner.splitLayout()
          && movable.supports(c.getArg(0), compact, model);
      // These groups keep a disappearing slot from retaining its old scene element.
      begin.invoke(composition, move ? 0x14c1d79 : 0x14c1d74 + scenes.ordinal());
      try {
        if (!scenes.visible(compact)) return null;
        Object placement = c.getArg(2) == null ? base : c.getArg(2);
        Object vmFactory = c.getArg(3), presentation = c.getArg(4), dismiss = c.getArg(5), uiBehavior = c.getArg(6);
        Object visible = c.getArg(7), expansion = c.getArg(9);
        movablePlayer = move;
        if (scenes == Scenes.EXPANDED_ONLY) {
          // QuickSettingsContent already owns the grid's native fade and anchored translation.
          // An independent shared element with no visible QQS counterpart can switch in at the endpoint.
          diagnostics.render(render, vmFactory, presentation, uiBehavior, dismiss, placement, visible, null,
              where, expansion, composition, 0, 0x40);
          return null;
        }
        // A fresh proxy on every recomposition invalidates rememberComposableLambda
        // and forces both players to compose again during the shared transition.
        Object preferred = endpoint.modifier(compact, presentation, base);
        Object previous = cached.invoke(composition);
        Slot slotState;
        if (previous instanceof Slot prior && prior.matches(vmFactory, presentation, uiBehavior,
            dismiss, visible, where, expansion)) {
          slotState = prior;
        } else {
          Object player = move ? base : preferred;
          Object block = Proxy.newProxyInstance(runtime.loader, new Class<?>[]{three}, (proxy, m, args) ->
              switch (m.getName()) {
                case "invoke" -> {
                  diagnostics.render(render, vmFactory, presentation, uiBehavior, dismiss, player, visible, null, where,
                      expansion, args[1], 0, 0x40);
                  yield unit;
                }
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" -> "SystemUI media carousel";
                default -> throw new UnsupportedOperationException(m.getName());
              });
          slotState = new Slot(vmFactory, presentation, uiBehavior, dismiss, visible, where, expansion,
              move ? movable.wrap(runtime.loader, three, block, unit) : block);
          save.invoke(composition, slotState);
        }
        Object content = remember.invoke(null, 0x14c1d76, true, slotState.content, composition, 0x36);
        if (move) movable.place(c.getArg(0), placement, content, composition);
        else element.invoke(c.getArg(0), carousel, placement, content, composition, 0);
        return null;
      } finally { end.invoke(composition); }
    });
    for (String name : new String[]{"getQqsMediaVisible", "getQsMediaVisible"}) {
      boolean quick = name.equals("getQqsMediaVisible");
      runtime.module.hook(vm.getDeclaredMethod(name)).setId("native-panels:" + name).intercept(c -> {
        if (c.getThisObject() != model) return c.proceed();
        Scenes scenes = scenes();
        currentScenes = scenes;
        if (scenes == Scenes.LEGACY) return c.proceed();
        return scenes.visible(quick);
      });
    }
    try { runtime.module.deoptimize(runtime.type("com.android.systemui.qs.composefragment.QSFragmentCompose$$ExternalSyntheticLambda13")
        .getDeclaredMethod("invoke", Object.class, Object.class)); } catch (ReflectiveOperationException ignored) {}
    // The snapshot observer also reads QQS visibility and measured height outside composition.
    // It must see the same result as the media slot, even on an AOT-compiled SystemUI.
    try { runtime.module.deoptimize(runtime.type("com.android.systemui.qs.composefragment.QSFragmentCompose$setListenerCollections$1$1$$ExternalSyntheticLambda0")
        .getDeclaredMethod("invoke")); } catch (ReflectiveOperationException e) { layout.warn(e); }
    try { artwork = new MediaArtwork(runtime, store, renderer, composer, data, makeState, getState, setState); }
    catch (ReflectiveOperationException | RuntimeException | LinkageError missing) { layout.warn(missing); }
    try { installTransportGlyph(); }
    catch (ReflectiveOperationException unavailable) { layout.warn(unavailable); }
    try { ripple.install(runtime); }
    catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { /* Optional on older ROMs. */ }
    try { new MediaCarouselCorners(layout::hapticOwner).install(runtime, layout, renderer, composer); }
    catch (ReflectiveOperationException unavailable) { layout.warn(unavailable); }
    try { new MediaMetadataText(() -> repository).install(runtime); }
    catch (ReflectiveOperationException unavailable) { layout.warn(unavailable); }
    try { new MediaAppIcons(() -> repository).install(runtime, layout, composer); }
    catch (ReflectiveOperationException unavailable) { layout.warn(unavailable); }
    try {
      MediaPlayerEvents events = new MediaPlayerEvents(this::playerEventOwner);
      events.install(runtime);
      playerEvents = events;
    } catch (ReflectiveOperationException unavailable) { layout.warn(unavailable); }
    // Some builds already feed the Compose repository. Only bridge legacy-filter
    // entries on builds which actually select LegacyMediaDataManagerImpl.
    try {
      Class<?> legacyFilter = runtime.type(MEDIA + "controls.domain.pipeline.LegacyMediaDataFilterImpl");
      userEntries = Reflect.field(legacyFilter, "userEntries");
      listenerType = runtime.type(MEDIA + "controls.domain.pipeline.MediaDataManager$Listener");
      addListener = legacyFilter.getMethod("addListener", listenerType);
      removeListener = legacyFilter.getMethod("removeListener", listenerType);
    } catch (ReflectiveOperationException e) { layout.warn(e); }
    installed = true;
    // The outer carousel receives its model even if AnimatedVisibility hides the content.
    try {
      Method carouselEntry = renderer.getDeclaredMethod("CardCarousel",
          runtime.type(MEDIA + "remedia.ui.viewmodel.MediaViewModel"), style, behavior,
          function, modifier, function, function, composer, int.class);
      runtime.module.hook(carouselEntry).setId("native-panels:media-diagnostics")
          .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object player = chain.getArg(0);
            if (listening && !diagnostics.observing(player) && layout.compositionOwner(chain.getArg(7)) != null)
              diagnostics.observe(player);
            return chain.proceed();
          });
    } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
      // An older renderer still reports feed and render status.
    }
  }

  record CompactEndpoint(Object compressed, Object height) {
    Object modifier(boolean compact, Object style, Object base) {
      return compact && compressed != null && compressed == style ? height : base;
    }
  }

  private CompactEndpoint compactEndpoint(Class<?> style, Class<?> modifier, Object base) {
    try {
      // ElementNode measures each scene's target before interpolating the actual
      // constraints. Media.kt also reads the live fraction for its preferred
      // height. Don't feed that moving height back into the compact target.
      // Use preferred (not required) height *inside* Element, so its interpolated
      // constraints win and the player's own transition still receives live progress.
      Class<?> media = runtime.type(MEDIA + "remedia.ui.compose.Media");
      float dp = (float)media.getMethod("getCOMPRESSED_HEIGHT-D9Ej5fM").invoke(media.getField("INSTANCE").get(null));
      if (Float.isFinite(dp) && dp > 0f) {
        Object preferred = runtime.type("androidx.compose.foundation.layout.SizeKt")
            .getMethod("height-3ABfNKs", modifier, float.class).invoke(null, base, dp);
        return new CompactEndpoint(style.getField("Compressed").get(null), preferred);
      }
    } catch (ReflectiveOperationException | RuntimeException unavailable) { layout.warn(unavailable); }
    return new CompactEndpoint(null, base);
  }

  // 17.0.2 leaves the standard Drawable null and supplies only OplusMediaActionEx.icon.
  // ReMedia converts a null Drawable to None, so fixing the play button at draw time is too late.
  private void installTransportGlyph() throws ReflectiveOperationException {
    Class<?> action = runtime.type(MEDIA + "controls.shared.model.MediaAction");
    Class<?> modelAction = runtime.type(MEDIA + "remedia.domain.model.MediaActionModel$Action");
    Class<?> icon = runtime.type("com.android.systemui.common.shared.model.Icon");
    Class<?> description = runtime.type("com.android.systemui.common.shared.model.ContentDescription");
    Class<?> click = runtime.type("kotlin.jvm.functions.Function0");
    Method convert = runtime.type(MEDIA + "remedia.domain.interactor.MediaInteractorImpl")
        .getDeclaredMethod("getMediaActionModel", action, Integer.class);
    Class<?> extension = action.getMethod("getMediaActionEx").getReturnType();
    Accessor extra = accessor(action, "mediaActionEx", "getMediaActionEx");
    Accessor source = accessor(extension, "icon", "getIcon");
    Accessor drawable = accessor(action, "icon", "getIcon");
    Accessor callbackOf = accessor(action, "action", "getAction");
    Accessor labelOf = accessor(action, "contentDescription", "getContentDescription");
    Method fallback = Reflect.optionalMethod(extension, "getIconForAod");
    Field fallbackField = Reflect.optionalField(extension, "iconForAod");
    Method modelIcon = modelAction.getMethod("getIcon");
    Method modelClick = modelAction.getMethod("getOnClick");
    Method modelId = modelAction.getMethod("getId");
    Method copy = modelAction.getMethod("copy", int.class, icon, click);
    Method getDescription = icon.getMethod("getContentDescription");
    var resourceIcon = runtime.type("com.android.systemui.common.shared.model.Icon$Resource")
        .getConstructor(int.class, description);
    ActionCopy actions = new ActionCopy(action);
    runtime.module.hook(convert).setId("native-panels:media-action-source")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Context context = mediaContext;
          if (context == null) return chain.proceed();
          Object original = chain.getArg(0);
          if (original == null) return chain.proceed();
          Object ext = extra.read(original);
          Icon vendor = ext == null ? null : (Icon)source.read(ext);
          int resource = vendor != null && vendor.getType() == Icon.TYPE_RESOURCE
              && context.getPackageName().equals(vendor.getResPackage()) ? vendor.getResId() : 0;
          Object nativeIcon = drawable.read(original);
          if (nativeIcon == null && resource == 0) return chain.proceed();
          Object id = chain.getArg(1);
          Object callback = callbackOf.read(original);
          String text = Objects.toString(labelOf.read(original), null);
          Object prior = transport.find(original, id, callback, nativeIcon, resource, text);
          if (prior != null) return prior;
          int glyph = resource == 0 ? 0 : transportGlyph(context, vendor);
          if (glyph == 0) {
            // Custom actions (like, lyrics, etc.) also construct new click lambdas.
            // Keep their own artwork and behaviour, including a disabled action.
            Object result = chain.proceed();
            if (context == mediaContext && nativeIcon != null && modelAction.isInstance(result))
              transport.put(original, id, callback, nativeIcon, resource, text, result);
            return result;
          }
          Object input = original;
          if (nativeIcon == null) {
            // Preserve OOS's Runnable, metadata and the shared lockscreen MediaAction.
            Object value = fallback != null ? fallback.invoke(ext)
                : fallbackField == null ? null : fallbackField.get(ext);
            Drawable present = value instanceof Drawable d ? d : null;
            input = actions.withIcon(original, present != null ? present : context.getDrawable(glyph), ext);
            if (input == null) return chain.proceed();
          }
          Object result = chain.proceed(new Object[]{input, chain.getArg(1)});
          if (!modelAction.isInstance(result)) return result;
          try {
            // Resource identity lets Compose animate play/pause and avoids a second
            // hook, resource lookup and view-model copy on every player recomposition.
            Object label = getDescription.invoke(modelIcon.invoke(result));
            Object replacement = resourceIcon.newInstance(glyph, label);
            Object converted = copy.invoke(result, modelId.invoke(result), replacement, modelClick.invoke(result));
            if (context == mediaContext)
              transport.put(original, id, callback, nativeIcon, resource, text, converted);
            if (input != original) restoredActions++;
            return converted;
          } catch (ReflectiveOperationException | RuntimeException unsupported) { return result; }
        });
    transportReady = true;
    Class<?> session = runtime.type(MEDIA + "remedia.domain.interactor.MediaInteractorImpl$toMediaSessionModel$1");
    for (String name : new String[]{"getPlayPauseAction", "getLeftAction", "getRightAction", "getAdditionalActions"})
      runtime.module.deoptimize(session.getDeclaredMethod(name));
  }

  // The 17.0.2 data-class getters read these fields verbatim. Avoid five
  // reflective varargs calls per button on the hot path. Keep the getters for
  // builds with renamed fields and never cache the mutable values themselves.
  @FunctionalInterface interface Accessor { Object read(Object owner) throws ReflectiveOperationException; }

  static Accessor accessor(Class<?> type, String name, String getterName) throws NoSuchMethodException {
    Method getter = type.getMethod(getterName);
    Field field = Reflect.optionalField(type, name);
    if (field != null && field.getType() == getter.getReturnType()) return field::get;
    return owner -> getter.invoke(owner);
  }

  // The session getters call getMediaActionModel even for unchanged buttons. Its native
  // conversion creates a new click lambda each time, changing the model's identity during
  // the shared scene transition. MediaAction itself is mutable on OOS.
  static final class TransportCache {
    private record Entry(Object source, Object id, Object callback, Object icon, int resource,
        String description, Object model) {}
    private final Entry[] slots = new Entry[24];
    private int next, hits;

    synchronized Object find(Object source, Object id, Object callback, Object icon, int resource, String text) {
      for (Entry e : slots) {
        if (e != null && e.source == source && e.callback == callback && e.icon == icon
            && e.resource == resource && Objects.equals(e.id, id) && Objects.equals(e.description, text)) {
          hits++;
          return e.model;
        }
      }
      return null;
    }

    synchronized void put(Object source, Object id, Object callback, Object icon, int resource,
        String text, Object model) {
      slots[next] = new Entry(source, id, callback, icon, resource, text, model);
      next = (next + 1) % slots.length;
    }

    synchronized void clear() { java.util.Arrays.fill(slots, null); }
    synchronized int hits() { return hits; }
  }

  static final class ActionCopy {
    private final Method copy, callback, description, background, rebind;
    ActionCopy(Class<?> type) throws NoSuchMethodException {
      copy = type.getMethod("copy", Drawable.class, Runnable.class, CharSequence.class, Drawable.class,
          Integer.class, type.getMethod("getMediaActionEx").getReturnType());
      callback = type.getMethod("getAction");
      description = type.getMethod("getContentDescription");
      background = type.getMethod("getBackground");
      rebind = type.getMethod("getRebindId");
    }
    Object withIcon(Object original, Drawable glyph, Object extra) throws ReflectiveOperationException {
      Object run = callback.invoke(original);
      if (glyph == null || run == null) return null;
      return copy.invoke(original, glyph, run, description.invoke(original), background.invoke(original),
          rebind.invoke(original), extra);
    }
  }

  private static int transportGlyph(Context context, Icon source) {
    if (source == null || source.getType() != Icon.TYPE_RESOURCE
        || !context.getPackageName().equals(source.getResPackage())) return 0;
    var res = context.getResources();
    try {
      String target = transportResource(res.getResourceEntryName(source.getResId()));
      return target == null ? 0 : res.getIdentifier(target, "drawable", context.getPackageName());
    } catch (android.content.res.Resources.NotFoundException unavailable) { return 0; }
  }

  static String transportResource(String entry) {
    if (entry == null) return null;
    return switch (entry) {
      // The native AVD starts at play. The renderer selects its end from the session state.
      case "qs_media_container_action_play", "qs_media_container_action_pause" -> "ic_media_play_button";
      case "qs_media_container_action_pre" -> "ic_media_prev";
      case "qs_media_container_action_after" -> "ic_media_next";
      default -> null;
    };
  }

  private Scenes scenes() throws ReflectiveOperationException {
    if (!(getState.invoke(published) instanceof Feed feed)) return Scenes.LEGACY;
    boolean any = (Boolean)hasAny.invoke(feed.interactor);
    boolean dismissed = any && (Boolean)isSwipedAway.invoke(feed.repository);
    boolean active = any && !dismissed && (Boolean)hasActive.invoke(feed.interactor);
    return Scenes.fromCards(any, active, dismissed);
  }

  void bind(Object owner) {
    stop();
    model = owner;
    movablePlayer = false;
    currentScenes = Scenes.LEGACY;
    frames.reset();
  }

  void start(Context context) {
    if (!installed || model == null || runtime.locked()) return;
    if (listening) { refresh(); return; }
    try {
      if (Settings.Global.getInt(context.getContentResolver(), "qs_media_controls", 1) <= 0) return;
      mediaContext = context.getApplicationContext();
      repository = runtime.provider("providesMediaRepositoryProvider");
      Object manager = runtime.provider("providesMediaDataManagerProvider");
      Field source = Reflect.optionalField(manager.getClass(), "mediaDataFilter");
      if (source != null && userEntries != null && addListener != null && removeListener != null) {
        Object candidate = source.get(manager);
        if (userEntries.getDeclaringClass().isInstance(candidate)) filter = candidate;
      }
      listening = true;
      if (filter != null) {
        // Register after bootstrapping: addListener synchronously publishes OOS's
        // current accepted entry, and subsequent callbacks include final filtering.
        for (Map.Entry<?, ?> entry : ((Map<?, ?>)userEntries.get(filter)).entrySet()) {
          entries.loaded(entry.getKey(), null, mediaEntry(entry.getValue()));
        }
        listener = Proxy.newProxyInstance(runtime.loader, new Class<?>[]{listenerType}, (proxy, method, args) ->
            switch (method.getName()) {
              case "equals" -> proxy == args[0];
              case "hashCode" -> System.identityHashCode(proxy);
              case "toString" -> "Native panels media listener";
              case "onMediaDataLoaded", "onMediaDataRemoved" -> {
                Object[] event = args.clone();
                if (Looper.myLooper() == main.getLooper()) sourceChanged(proxy, method.getName(), event);
                else main.post(() -> sourceChanged(proxy, method.getName(), event));
                yield null;
              }
              default -> null;
            });
        addListener.invoke(filter, listener);
      }
      refresh();
      setState.invoke(published, new Feed(repository, runtime.provider("providesMediaInteractorProvider")));
    } catch (Throwable e) { stop(); layout.warn(e); }
  }

  private void refresh() {
    if (!listening || filter == null) return;
    try { entries.refresh(store); }
    catch (Exception e) { layout.warn(e); }
  }

  private Object playerEventOwner() {
    // UI detachment/locking stops our Compose feed, but must not leave the OEM
    // source cache stale for the next attach. Resolve only on an actual empty event.
    if (!installed || playerEvents == null || runtime.combinedQs.status != R.string.combined_selected) return null;
    try { return playerEvents.playerManager(runtime.provider("providesMediaDataManagerProvider")); }
    catch (Throwable unavailable) { layout.warn(unavailable); return null; }
  }

  private MediaEntryBridge.Entry mediaEntry(Object data) throws ReflectiveOperationException {
    return new MediaEntryBridge.Entry(data, getId.invoke(data), getToken.invoke(data),
        Boolean.TRUE.equals(isPlaying.invoke(data)));
  }

  private void sourceChanged(Object owner, String event, Object[] args) {
    if (!listening || listener != owner) return;
    try {
      if (event.equals("onMediaDataLoaded")) entries.loaded(args[0], args[1], mediaEntry(args[2]));
      else {
        entries.removed(args[0]);
        transport.clear();
      }
      main.removeCallbacks(refresh);
      main.post(refresh);
    } catch (ReflectiveOperationException e) { layout.warn(e); }
  }

  static boolean canSupply(Object current, Object previous) {
    return current == null || current == previous;
  }

  void onShadeLocked() {
    if (listening) stop();
  }

  void stop() {
    if (artwork != null) artwork.clear();
    diagnostics.clear();
    ripple.clear();
    main.removeCallbacks(refresh);
    listening = false;
    Object oldListener = listener;
    listener = null;
    if (oldListener != null && filter != null) {
      try { removeListener.invoke(filter, oldListener); }
      catch (ReflectiveOperationException e) { layout.warn(e); }
    }
    filter = null;
    if (published != null) {
      try { setState.invoke(published, (Object)null); }
      catch (Exception e) { layout.warn(e); }
    }
    try { entries.clear(repository == null ? null : store); }
    catch (Exception e) { layout.warn(e); }
    mediaContext = null;
    transport.clear();
    repository = null;
  }

  String report() {
    String state = "unavailable";
    if (installed) {
      try { state = scenes().name(); } catch (ReflectiveOperationException ignored) {}
    }
    return "QS media: listening=" + listening + " bridged=" + entries.size()
        + diagnostics.report(repository, runtime.locked()) + " scenes=" + state
        + " movable=" + (movablePlayer && currentScenes == Scenes.SHARED)
        + " transport=" + transportReady + " restoredActions=" + restoredActions
        + " reusedActions=" + transport.hits() + " ripple=" + ripple.report() + "\n" + frames.report();
  }
}
