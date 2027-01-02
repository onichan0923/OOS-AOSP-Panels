package dev.oos.nativepanels;

import android.app.Activity;
import android.app.BroadcastOptions;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.os.ResultReceiver;
import android.view.Gravity;
import android.view.SurfaceControlViewHost.SurfacePackage;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import java.util.ArrayList;
import java.util.function.Consumer;

/** A per-dialog response channel. Only the editor can select, bind or configure providers. */
final class WidgetPickerSurface extends ResultReceiver implements SurfaceHolder.Callback {
  static final String ACTION = "dev.oos.nativepanels.PICK_LOCK_WIDGET";
  static final int UNAVAILABLE = 0, READY = 1, CHOSEN = 2, CANCEL = 3;
  private final Activity host;
  private final Dialog dialog;
  private final SurfaceView view;
  private final ProgressBar progress;
  private final ArrayList<ComponentName> allowed;
  private final Consumer<ComponentName> select;
  private final Runnable fallback;
  private final Runnable timeout = this::unavailable;
  private ResultReceiver release;
  private boolean requested, closed;

  WidgetPickerSurface(Activity host, ArrayList<ComponentName> allowed, Consumer<ComponentName> select,
      Runnable fallback) {
    super(new Handler(Looper.getMainLooper()));
    this.host = host;
    this.allowed = allowed;
    this.select = select;
    this.fallback = fallback;
    dialog = new Dialog(host);
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    FrameLayout frame = new FrameLayout(host);
    view = inputSurface(host);
    view.getHolder().addCallback(this);
    frame.addView(view, -1, -1);
    progress = new ProgressBar(host);
    frame.addView(progress, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    dialog.setContentView(frame);
    dialog.setCanceledOnTouchOutside(true);
    dialog.setOnDismissListener(d -> close());
    Window window = dialog.getWindow();
    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    window.setGravity(Gravity.BOTTOM);
    window.setLayout(-1, Math.round(host.getWindow().getDecorView().getHeight() * .94f));
    dialog.show();
    view.postDelayed(timeout, 1500);
  }

  static SurfaceView inputSurface(Context context) {
    // setChildSurfacePackage requires the embedded window above its host for
    // input. Below the dialog the catalogue is visible, but all touches hit SystemUI.
    SurfaceView surface = new SurfaceView(context);
    surface.getHolder().setFormat(PixelFormat.TRANSLUCENT);
    surface.setZOrderOnTop(true);
    return surface;
  }

  // The receiving process can only unparcel framework classes. Send the binder in a
  // plain ResultReceiver, never the name of an LSPosed-only subclass.
  static ResultReceiver channel(ResultReceiver callback) {
    Parcel parcel = Parcel.obtain();
    try {
      callback.writeToParcel(parcel, 0);
      parcel.setDataPosition(0);
      return ResultReceiver.CREATOR.createFromParcel(parcel);
    } finally { parcel.recycle(); }
  }

  @Override public void surfaceCreated(SurfaceHolder holder) {}

  @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    if (closed || requested || width <= 0 || height <= 0) return;
    requested = true;
    try {
      var root = view.getRootSurfaceControl();
      if (root == null || view.getDisplay() == null) { view.post(timeout); return; }
      Intent request = new Intent(ACTION).setPackage(CombinedQsSettings.LAUNCHER_PACKAGE)
          .addFlags(Intent.FLAG_RECEIVER_FOREGROUND | Intent.FLAG_RECEIVER_REGISTERED_ONLY)
          .putExtra("display", view.getDisplay().getDisplayId())
          .putExtra("width", width).putExtra("height", height).putExtra("token", root.getInputTransferToken())
          .putParcelableArrayListExtra("allowed", allowed).putExtra("reply", channel(this));
      host.sendOrderedBroadcast(request, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle(),
          new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
              if (getResultCode() != Activity.RESULT_OK && release == null) unavailable();
            }
          }, null, Activity.RESULT_CANCELED, null, null);
    } catch (RuntimeException | LinkageError unavailable) { view.post(timeout); }
  }

  @Override public void surfaceDestroyed(SurfaceHolder holder) {
    if (closed) return;
    close();
    if (dialog.isShowing()) new Handler(Looper.getMainLooper()).post(dialog::dismiss);
  }

  @Override protected void onReceiveResult(int code, Bundle data) {
    if (code == READY && data != null) {
      SurfacePackage pkg = data.getParcelable("surface", SurfacePackage.class);
      ResultReceiver sender = data.getParcelable("release", ResultReceiver.class);
      if (closed || !dialog.isShowing() || sender == null || pkg == null) {
        if (pkg != null) pkg.release();
        if (sender != null) sender.send(CANCEL, null);
        unavailable();
        return;
      }
      release = sender;
      try {
        view.setChildSurfacePackage(pkg);
        view.removeCallbacks(timeout);
        progress.setVisibility(android.view.View.GONE);
      } catch (RuntimeException error) { unavailable(); }
      return;
    }
    if (closed || !dialog.isShowing()) return;
    if (code == UNAVAILABLE) { unavailable(); return; }
    close();
    dialog.dismiss();
    if (code == CHOSEN && data != null) {
      ComponentName name = data.getParcelable(Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
      if (allowed.contains(name)) select.accept(name);
    }
  }

  private void unavailable() {
    if (closed || !dialog.isShowing()) return;
    close();
    dialog.dismiss();
    if (!host.isDestroyed() && !host.isFinishing()) fallback.run();
  }

  private void close() {
    if (closed) return;
    closed = true;
    view.removeCallbacks(timeout);
    if (release != null) release.send(CANCEL, null);
    release = null;
  }
}
