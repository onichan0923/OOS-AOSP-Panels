package dev.oos.nativepanels;

import static android.service.quicksettings.Tile.STATE_ACTIVE;
import static android.service.quicksettings.Tile.STATE_INACTIVE;

import android.os.Handler;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

/** Match an OPlus Wi-Fi icon tap to the state shown by the Compose grid. */
final class WifiToggleHaptics {
  interface PlayerProvider { Object get() throws Throwable; }

  private static final long TAP_TIMEOUT_MS = 1200;
  private final QsHaptics.Api api;
  private final Field viewModel, tile;
  private final Object on, off;
  private final Handler main;
  private final PlayerProvider provider;
  private volatile Tap pending;
  private volatile String status = "idle";

  WifiToggleHaptics(QsHaptics.Api api, Class<?> model, Handler main, PlayerProvider provider)
      throws ReflectiveOperationException {
    this.api = api;
    this.main = main;
    this.provider = provider;
    viewModel = Reflect.field(model, "tileViewModel");
    tile = Reflect.field(viewModel.getType(), "tile");
    Class<?> token = api.minimum().getDeclaringClass();
    on = token.getField("SWITCH_ON").get(null);
    off = token.getField("SWITCH_OFF").get(null);
  }

  final class Tap {
    final Object backend, token;
    final String spec;
    final int target;
    final AtomicBoolean delivered = new AtomicBoolean();
    boolean posted;

    Tap(Object backend, String spec, int before) {
      this.backend = backend;
      this.spec = spec;
      target = before == STATE_INACTIVE ? STATE_ACTIVE : STATE_INACTIVE;
      token = target == STATE_ACTIVE ? on : off;
    }

    // Consume only the matching switch event. SystemUI still resets its own interaction state.
    boolean accept(Object event) {
      if (event != token) return true;
      if (!delivered.compareAndSet(false, true)) return false;
      status = "native";
      return true;
    }
  }

  String status() { return status; }
  boolean pending() { return pending != null; }
  boolean awaitingChange() {
    Tap tap = pending;
    return tap != null && !tap.posted && !tap.delivered.get();
  }

  void clear() {
    pending = null;
    if ("waiting".equals(status)) status = "cancelled";
  }

  void begin(Object backend, String spec, int before) {
    clear();
    if (spec == null || spec.isEmpty() || (before != STATE_INACTIVE && before != STATE_ACTIVE)) return;
    Tap tap = new Tap(backend, spec, before);
    pending = tap;
    status = "waiting";
    main.postDelayed(() -> {
      if (pending != tap) return;
      if (!tap.posted && !tap.delivered.get()) status = "unchanged";
      clear();
    }, TAP_TIMEOUT_MS);
  }

  Object player(QsHaptics haptics, Object model, Object source) {
    Tap tap = pending;
    if (tap != null && api.implementation().isInstance(source)) {
      try {
        if (tile.get(viewModel.get(model)) == tap.backend) return haptics.createAdapter(api, source, tap);
      } catch (ReflectiveOperationException | RuntimeException unavailable) {
        clear();
      }
    }
    return haptics.wrap(api, source);
  }

  void changed(String spec, int state, QsHaptics haptics) {
    Tap tap = pending;
    if (tap == null || tap.posted || tap.delivered.get() || !tap.spec.equals(spec) || state != tap.target) return;
    tap.posted = true;
    // Prefer the native collector. The mapper and the collector can receive the update in either order.
    main.post(() -> {
      if (pending != tap || tap.delivered.get()) return;
      try {
        Object source = provider.get();
        if (!api.implementation().isInstance(source)) {
          status = "unavailable";
          return;
        }
        Object player = haptics.wrap(api, source);
        if (pending != tap || !tap.delivered.compareAndSet(false, true)) return;
        api.play().invoke(player, tap.token, null);
        status = "fallback";
      } catch (Throwable unavailable) {
        status = "unavailable";
      }
    });
  }
}
