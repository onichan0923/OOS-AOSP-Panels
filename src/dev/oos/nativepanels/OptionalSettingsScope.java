package dev.oos.nativepanels;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Optional Settings scopes, requested only by an explicit enable or setup retry. */
class OptionalSettingsScope {
  enum State {
    OFF, CONNECTING, MISSING, REQUESTING, ADDED, FAILED, UNAVAILABLE,
    ROOT_PENDING, READY, ROOT_DENIED, ROOT_TIMEOUT, ROOT_FAILED;
    boolean canRestart() {
      return this == ADDED || this == ROOT_DENIED || this == ROOT_TIMEOUT || this == ROOT_FAILED;
    }
  }

  interface Observer { void changed(State state); }
  interface Result {
    void approved(List<String> packages);
    void failed();
  }
  interface Backend {
    List<String> scope();
    void request(List<String> packages, Result result);
  }
  interface RestartResult { void completed(RootRestart.Result result); }
  interface Restarter { void restart(BooleanSupplier allowed, RestartResult result); }

  interface RestartCommand { RootRestart.Result run(BooleanSupplier allowed) throws java.io.IOException; }

  static Restarter background(String name, RestartCommand command) {
    return (allowed, completion) -> {
      Thread worker = new Thread(() -> {
        RootRestart.Result result;
        try { result = command.run(allowed); }
        catch (java.io.IOException | RuntimeException failure) { result = RootRestart.Result.FAILED; }
        completion.completed(result);
      }, name);
      worker.setDaemon(true);
      worker.start();
    };
  }

  private final Context context;
  private final String preference;
  private final List<String> packages;
  private final Restarter restarter;
  private final HostRestarts restarts;
  private final boolean restartOnGrant;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Set<Observer> observers = new LinkedHashSet<>();
  private Backend backend;
  private State state = State.OFF;
  private boolean started, waitingForService;
  private Object activeRequest;
  private AtomicBoolean activeRestart;
  private final Runnable connectionTimeout = () -> {
    if (enabled() && waitingForService && backend == null) update(State.UNAVAILABLE);
  };

  OptionalSettingsScope(Context context, String preference, List<String> packages, Restarter restarter) {
    this(context, preference, packages, restarter, true);
  }

  OptionalSettingsScope(Context context, String preference, List<String> packages, Restarter restarter, boolean restartOnGrant) {
    this.restartOnGrant = restartOnGrant;
    this.context = context.getApplicationContext();
    this.preference = preference;
    this.packages = List.copyOf(packages);
    this.restarter = restarter;
    restarts = restarter == null ? null : new HostRestarts(this.context, this.packages);
  }

  void connect() {
    if (started) return;
    started = true;
    // The app shares service 101's single framework callback between optional features.
    ((PanelApplication)context).scopeService().listen(new XposedServiceHelper.OnServiceListener() {
      private XposedService current;

      @Override public void onServiceBind(XposedService service) {
        main.post(() -> {
          current = service;
          bind(new Backend() {
            @Override public List<String> scope() { return service.getScope(); }

            @Override public void request(List<String> packages, Result result) {
              service.requestScope(packages,
                  new XposedService.OnScopeEventListener() {
                    @Override public void onScopeRequestApproved(List<String> packages) {
                      result.approved(packages);
                    }

                    @Override public void onScopeRequestFailed(String message) {
                      result.failed();
                    }
                  });
            }
          });
        });
      }

      @Override public void onServiceDied(XposedService service) {
        main.post(() -> {
          if (current != service) return;
          current = null;
          bind(null);
        });
      }
    });
  }

  void observe(Observer observer) {
    observers.add(observer);
    observer.changed(state);
  }

  void removeObserver(Observer observer) { observers.remove(observer); }
  State state() { return state; }

  boolean needsRestart() {
    return restarts != null && state.canRestart() && restarts.needed();
  }

  private List<String> granted(Backend service) {
    List<String> result = service.scope();
    if (restarts != null) restarts.observe(result);
    return result;
  }

  void bind(Backend next) {
    if (backend == next) return;
    backend = next;
    activeRequest = null;
    if (next != null && waitingForService && enabled()) request();
    else refresh();
  }

  /** Refreshing or rebuilding the screen never starts a scope or root request. */
  void refresh() {
    if (!enabled()) {
      cancelPending();
      update(State.OFF);
      return;
    }
    // Querying status, returning from a root prompt or recreating the Activity must not
    // replace the progress/result of an explicit apply operation.
    if (activeRestart != null) return;
    if (backend == null) {
      if (state != State.CONNECTING) update(State.UNAVAILABLE);
      return;
    }
    try {
      if (granted(backend).containsAll(packages)) {
        // The approval callback may arrive after onResume. Keep it alive so that the
        // explicit enable operation, rather than this passive query, applies the change.
        if (activeRequest != null) return;
        waitingForService = false;
        main.removeCallbacks(connectionTimeout);
        if (state != State.READY && state != State.ROOT_DENIED
            && state != State.ROOT_TIMEOUT && state != State.ROOT_FAILED) update(State.ADDED);
      } else if (activeRequest == null && state != State.FAILED) update(State.MISSING);
    } catch (RuntimeException unavailable) {
      activeRequest = null;
      update(State.UNAVAILABLE);
    }
  }

  /** Called after a successful preference write, or by the explicit setup retry button. */
  void launcherChanged(String key, boolean enabled) {
    if (restarts != null) restarts.shortcutChanged(key, enabled);
    request();
  }

  void request() {
    if (!enabled()) {
      refresh();
      return;
    }
    if (activeRequest != null || activeRestart != null) return;
    main.removeCallbacks(connectionTimeout);
    if (backend == null) {
      waitingForService = true;
      update(State.CONNECTING);
      main.postDelayed(connectionTimeout, 3000);
      return;
    }
    waitingForService = false;
    Backend requested = backend;
    Object token = new Object();
    try {
      List<String> missing = new ArrayList<>(packages);
      missing.removeAll(granted(requested));
      if (missing.isEmpty()) {
        applyScope();
        return;
      }
      activeRequest = token;
      update(State.REQUESTING);
      requested.request(List.copyOf(missing), new Result() {
        @Override public void approved(List<String> packages) {
          boolean added = packages != null && packages.containsAll(missing);
          main.post(() -> complete(requested, token, added));
        }

        @Override public void failed() {
          main.post(() -> complete(requested, token, false));
        }
      });
    } catch (RuntimeException unavailable) {
      activeRequest = null;
      update(State.FAILED);
    }
  }

  private void complete(Backend requested, Object token, boolean added) {
    if (backend != requested || activeRequest != token || !enabled()) return;
    activeRequest = null;
    if (!added) {
      update(State.FAILED);
      return;
    }
    try {
      // A previously granted host can be removed while the missing-host prompt is open.
      // All required hosts must still be scoped when this explicit setup operation applies.
      if (granted(requested).containsAll(packages)) applyScope();
      else update(State.MISSING);
    } catch (RuntimeException unavailable) {
      update(State.UNAVAILABLE);
    }
  }

  private void applyScope() {
    if (!enabled() || activeRestart != null) return;
    if (!restartOnGrant) {
      update(State.ADDED);
      return;
    }
    startRestart();
  }

  void restart() {
    if (restarter == null) return;
    refresh();
    if (needsRestart()) startRestart();
  }

  void appliedManually(Set<String> hosts) {
    if (restarts == null || activeRestart != null || !hosts.containsAll(packages)) return;
    restarts.applied();
    if (state.canRestart()) update(State.READY);
  }

  private void startRestart() {
    AtomicBoolean ticket = new AtomicBoolean(true);
    activeRestart = ticket;
    restarts.started();
    update(State.ROOT_PENDING);
    try {
      restarter.restart(ticket::get,
          result -> main.post(() -> finishRestart(ticket, result)));
    } catch (RuntimeException failure) {
      finishRestart(ticket, RootRestart.Result.FAILED);
    }
  }

  private void finishRestart(AtomicBoolean ticket, RootRestart.Result result) {
    if (activeRestart != ticket || !ticket.get() || !enabled()) return;
    ticket.set(false);
    activeRestart = null;
    update(switch (result) {
      case REQUESTED, NOT_RUNNING -> {
        restarts.applied();
        yield State.READY;
      }
      case DENIED -> State.ROOT_DENIED;
      case TIMEOUT -> State.ROOT_TIMEOUT;
      case FAILED -> State.ROOT_FAILED;
    });
  }

  private boolean enabled() {
    return CombinedQsSettings.enabled(context, preference)
        || (CombinedQsSettings.LAUNCHER_ICONS.equals(preference)
            && (LauncherIconShape.read(context) != LauncherIconShape.SYSTEM
                || CombinedQsSettings.enabled(context, CombinedQsSettings.APP_BUBBLES)
                || CombinedQsSettings.enabled(context, CombinedQsSettings.WIDGET_EDIT)));
  }

  private void cancelPending() {
    waitingForService = false;
    activeRequest = null;
    if (activeRestart != null) activeRestart.set(false);
    activeRestart = null;
    main.removeCallbacks(connectionTimeout);
  }

  private void update(State next) {
    state = next;
    for (Observer observer : new ArrayList<>(observers)) observer.changed(next);
  }
}
