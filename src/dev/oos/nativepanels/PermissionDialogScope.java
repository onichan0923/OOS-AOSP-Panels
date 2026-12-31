package dev.oos.nativepanels;

import android.content.Context;
import dev.oos.nativepanels.OptionalSettingsScope.State;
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

/** App-side scope and apply flow. All UI state and observers stay on the main thread. */
final class PermissionDialogScope {
  interface Observer { void changed(State state); }
  interface Result {
    void approved(List<String> packages);
    void failed();
  }
  interface Backend {
    List<String> scope();
    void request(String packageName, Result result);
  }
  interface RestartResult { void completed(RootRestart.Result result); }
  interface Restarter { void restart(PermissionControllerHost host, BooleanSupplier allowed, RestartResult result); }

  private final Context context;
  private final Restarter restarter;
  final PermissionControllerHost host;
  private final HostRestarts restarts;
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

  PermissionDialogScope(Context context) {
    this(context, (host, allowed, completion) -> {
      Thread worker = new Thread(() -> {
        RootRestart.Result result;
        try { result = RootRestart.restartPermissionController(host, allowed); }
        catch (java.io.IOException | RuntimeException failure) { result = RootRestart.Result.FAILED; }
        completion.completed(result);
      }, "PermissionControllerRestart");
      worker.setDaemon(true);
      worker.start();
    });
  }

  PermissionDialogScope(Context context, Restarter restarter) {
    this.context = context.getApplicationContext();
    this.restarter = restarter;
    host = PermissionControllerHost.detect(this.context.getPackageManager());
    restarts = new HostRestarts(this.context, host == null ? List.of() : List.of(host.packageName));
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

            @Override public void request(String packageName, Result result) {
              service.requestScope(List.of(packageName),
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

  boolean needsRestart() { return state.canRestart() && restarts.needed(); }

  private boolean granted(Backend service) {
    List<String> result = service.scope();
    restarts.observe(result);
    return result.contains(host.packageName);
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
      if (granted(backend)) {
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
      if (granted(requested)) {
        restartController();
        return;
      }
      activeRequest = token;
      update(State.REQUESTING);
      requested.request(host.packageName, new Result() {
        @Override public void approved(List<String> packages) {
          boolean added = packages != null && packages.contains(host.packageName);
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
    if (added) restartController();
    else update(State.FAILED);
  }

  void restart() {
    refresh();
    if (needsRestart()) restartController();
  }

  void appliedManually(Set<String> hosts) {
    if (host == null || activeRestart != null || !hosts.contains(host.packageName)) return;
    restarts.applied();
    if (state.canRestart()) update(State.READY);
  }

  private void restartController() {
    if (!enabled() || activeRestart != null) return;
    AtomicBoolean ticket = new AtomicBoolean(true);
    activeRestart = ticket;
    restarts.started();
    update(State.ROOT_PENDING);
    try {
      restarter.restart(host, ticket::get,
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
    return host != null && CombinedQsSettings.enabled(context, CombinedQsSettings.PERMISSION_DIALOG);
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
