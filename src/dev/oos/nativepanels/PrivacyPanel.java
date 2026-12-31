package dev.oos.nativepanels;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.UserHandle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Uses the ROM's permission queries, profile filtering, detail rows and permission intents. */
final class PrivacyPanel {
  private static final String CONTROLLER = "com.android.systemui.privacy.PrivacyDialogControllerV2";
  private static final String CHIP = "com.android.systemui.privacy.AbstractOngoingPrivacyChip";
  private static final String OOS_DIALOG = "com.oplus.systemui.privacy.dialog.OplusQSPrivacyDialogController";
  private final PanelRuntime r;
  private Class<?> chipType;
  private Method showNative;
  private Request pending;

  // A distinct wrapper follows the native request through both executor callbacks. Other
  // SystemUI callers keep their own context and their runnables always execute unmodified.
  static final class Request extends ContextWrapper {
    final UserHandle user;
    final boolean preview;

    Request(Context base, int dialogTheme, UserHandle user, boolean preview) {
      // The delegate inflates cards and loads their button drawables from this context,
      // not the window. Resolve selectableItemBackground and colorControlHighlight under
      // the same day/night theme as the native privacy dialog.
      super(dialogTheme == 0 ? base : new ContextThemeWrapper(base, dialogTheme));
      this.user = user;
      this.preview = preview;
    }
  }

  PrivacyPanel(PanelRuntime runtime) {
    r = runtime;
  }

  void install() throws Throwable {
    chipType = r.type(CHIP);
    Class<?> controller = r.type(CONTROLLER);
    showNative = Reflect.method(controller, "showDialog", Context.class, chipType);
    Reflect.field(controller, "dialog");
    Workers workers = workers(controller);
    // Check both stages before installing either. Never open the native request
    // without the user/lock check on its final UI callback.
    hookWorker(workers.ui(), true);
    hookWorker(workers.query(), false);
    // The separate shade may route this particular tap straight to Safety Center.
    // Hook the indicator dispatcher as well as the OEM dialog used by the other shade layout.
    r.module.installPart("privacy-separate", () ->
        hookIndicator("com.oplus.systemui.separate.OplusSeparateQSPrivacyManager$QSPrivaryImpl"));
    r.module.installPart("privacy-oos", () -> hookIndicator(OOS_DIALOG));
  }

  private void hookIndicator(String owner) throws Throwable {
    r.module.hook(Reflect.method(r.type(owner), "showDialog", View.class))
        .setId("native-panels:privacy-indicator")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(c -> {
          if (!r.enabled("privacy") || r.locked()) return c.proceed();
          View anchor = (View) c.getArg(0);
          return r.redirect(c, "privacy", null, () -> {
            show(anchor, false);
            return null;
          });
        });
    r.privacyHook = true;
  }

  record Worker(Method run, Field context, Field owner) {}
  record Workers(Worker query, Worker ui) {}

  private static Worker worker(Class<?> controller, String name, boolean ui) {
    try {
      Class<?> type = Class.forName(name, false, controller.getClassLoader());
      if (!Runnable.class.isAssignableFrom(type)) return null;
      Method run = type.getDeclaredMethod("run");
      if (run.getReturnType() != void.class) return null;
      Field context = Reflect.instanceField(type, Context.class);
      Field owner = Reflect.instanceField(type, controller);
      // The UI task is nested in the query and carries the resulting items.
      if (ui) Reflect.instanceField(type, List.class);
      return new Worker(run, context, owner);
    } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
      return null;
    }
  }

  static Workers workers(Class<?> controller) throws NoSuchMethodException {
    // Anonymous Kotlin classes can lack InnerClasses metadata. Probe only this
    // method's numbered children, never enumerate the SystemUI dex at startup.
    String prefix = controller.getName() + "$showDialog$";
    Workers match = null;
    for (int i = 1; i <= 8; i++) {
      Worker query = worker(controller, prefix + i, false);
      if (query == null) continue;
      for (int j = 1; j <= 8; j++) {
        Worker ui = worker(controller, prefix + i + "$" + j, true);
        if (ui == null) continue;
        if (i == 1 && j == 1) return new Workers(query, ui);
        if (match != null) throw new NoSuchMethodException("Ambiguous privacy callbacks");
        match = new Workers(query, ui);
      }
    }
    if (match == null) throw new NoSuchMethodException("No compatible privacy callbacks");
    return match;
  }

  private void hookWorker(Worker worker, boolean ui) {
    Field context = worker.context(), owner = worker.owner();
    r.module.hook(worker.run())
        .setId(ui ? "native-panels:privacy-ui" : "native-panels:privacy-query")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(c -> {
          Object task = c.getThisObject();
          if (!(context.get(task) instanceof Request request)) return c.proceed();
          try {
            if (ui && (pending != request || r.locked() || !request.user.equals(r.currentUser())
                || (!request.preview && !r.enabled("privacy")))) {
              if (pending == request) pending = null;
              return null;
            }
            Object result = c.proceed();
            if (ui) {
              Dialog dialog = (Dialog) Reflect.get(owner.get(task), "dialog");
              if (dialog != null && dialog.isShowing()) {
                restoreOutsideDismiss(dialog.getWindow().getDecorView());
                r.note(R.string.privacy_opened);
              } else r.message(R.string.privacy_empty);
              pending = null;
            }
            return result;
          } catch (Throwable error) {
            r.main.post(() -> {
              if (pending == request) {
                pending = null;
                r.failure("privacy", error);
              }
            });
            return null;
          }
        });
  }

  private static FrameLayout touchGuard(FrameLayout backdrop) {
    FrameLayout result = null;
    for (int i = 0; i < backdrop.getChildCount(); i++) {
      if (!(backdrop.getChildAt(i) instanceof FrameLayout guard) || !guard.isClickable()
          || guard.hasOnClickListeners() || guard.getChildCount() != 0 || guard.getBackground() != null
          || guard.getVisibility() != View.VISIBLE
          || guard.getImportantForAccessibility() != View.IMPORTANT_FOR_ACCESSIBILITY_NO) continue;
      if (result != null) return null;
      result = guard;
    }
    return result;
  }

  static void restoreOutsideDismiss(View decor) {
    // Locate the native card via its content. Other decorations may precede either sibling.
    for (View child = decor.findViewById(android.R.id.content); child != null && child != decor;
        child = child.getParent() instanceof View parent ? parent : null) {
      if (!(child instanceof FrameLayout card) || !card.isClickable()
          || !(card.getParent() instanceof FrameLayout backdrop) || !backdrop.hasOnClickListeners()) continue;
      FrameLayout guard = touchGuard(backdrop);
      if (guard != null && guard != card) waitForCard(decor, backdrop, card, guard);
      return;
    }
  }

  private static void waitForCard(View decor, FrameLayout backdrop, View card, View guard) {
    // During a chip launch SystemUI draws a ghost while the real card is invisible.
    // Wait for the actual content, including when animations are disabled.
    decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
      @Override public boolean onPreDraw() {
        if (card.getParent() == backdrop && !card.isShown()) return true;
        decor.getViewTreeObserver().removeOnPreDrawListener(this);
        if (card.getParent() == backdrop && backdrop.hasOnClickListeners() && touchGuard(backdrop) == guard)
          guard.setVisibility(View.GONE);
        return true;
      }
    });
  }

  void show(View anchor, boolean preview) throws Throwable {
    if (r.locked()) return;
    Object controller = r.provider("privacyDialogControllerV2Provider");
    Context base = (Context) Reflect.call(r.provider("shadeDialogContextInteractorImplProvider"), "getContext");
    int theme = base.getResources().getIdentifier("Theme.PrivacyDialog", "style", Protocol.TARGET);
    if (theme == 0) theme = CombinedFooter.dialogTheme(base);
    Request request = new Request(base, theme, r.currentUser(), preview);
    pending = request;
    Object chip = findChip(anchor);
    try {
      Reflect.invoke(showNative, controller, request, chip);
    } catch (Throwable error) {
      pending = null;
      throw error;
    }
  }

  private Object findChip(View anchor) {
    // The OOS path also accepts plain views. Only an actual attached AOSP chip can supply
    // the controller used for the native expand/collapse transition.
    for (View current = anchor; current != null && current.isAttachedToWindow();) {
      if (chipType.isInstance(current)) return current;
      ViewParent parent = current.getParent();
      current = parent instanceof View ? (View) parent : null;
    }
    return null;
  }
}
