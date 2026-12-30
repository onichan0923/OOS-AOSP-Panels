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
import java.lang.reflect.Method;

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
    hookWorker(CONTROLLER + "$showDialog$1", false);
    hookWorker(CONTROLLER + "$showDialog$1$1", true);
    // The separate shade may route this particular tap straight to Safety Center.
    // Hook the indicator dispatcher as well as the OEM dialog used by the other shade layout.
    hookIndicator("com.oplus.systemui.separate.OplusSeparateQSPrivacyManager$QSPrivaryImpl");
    hookIndicator(OOS_DIALOG);
    r.privacyHook = true;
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
  }

  private void hookWorker(String name, boolean ui) throws Throwable {
    Class<?> type = r.type(name);
    java.lang.reflect.Field context = Reflect.field(type, "$context");
    java.lang.reflect.Field owner = ui ? Reflect.field(type, "this$0") : null;
    r.module.hook(Reflect.method(type, "run"))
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

  static void restoreOutsideDismiss(View decor) {
    // PrivacyDialogDelegateV2 forces fullscreen before AnimatedDialog can take ownership
    // of the temporary touch guard. Keep the original backdrop's dismiss listener.
    if (!(decor instanceof ViewGroup root) || !(root.getChildAt(0) instanceof FrameLayout backdrop)
        || !backdrop.hasOnClickListeners() || backdrop.getChildCount() != 2
        || !(backdrop.getChildAt(0) instanceof FrameLayout guard)
        || !(backdrop.getChildAt(1) instanceof FrameLayout card)
        || guard.getClass() != card.getClass() || !card.isClickable()
        || card.findViewById(android.R.id.content) == null
        || !guard.isClickable() || guard.hasOnClickListeners() || guard.getChildCount() != 0
        || guard.getBackground() != null || guard.getVisibility() != View.VISIBLE
        || guard.getImportantForAccessibility() != View.IMPORTANT_FOR_ACCESSIBILITY_NO) return;

    // During a chip launch SystemUI draws a ghost while the real card is invisible.
    // Wait for the actual content, including when animations are disabled.
    decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
      @Override public boolean onPreDraw() {
        if (card.getParent() == backdrop && !card.isShown()) return true;
        decor.getViewTreeObserver().removeOnPreDrawListener(this);
        if (card.getParent() == backdrop && guard.getParent() == backdrop)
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
