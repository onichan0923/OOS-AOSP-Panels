package dev.oos.nativepanels;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** A distinct third-party QS tile. OOS's recorder and its secondary menu are untouched. */
public final class NativeRecordingTile extends TileService {
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable refresh = () -> request(false);
  private boolean listening, pending;
  private int sequence;

  @Override public void onStartListening() {
    listening = true;
    request(false);
  }

  @Override public void onStopListening() {
    listening = false;
    main.removeCallbacks(refresh);
  }

  @Override public void onClick() {
    if (pending) return;
    if (isLocked()) unlockAndRun(() -> request(true));
    else request(true);
  }

  private void request(boolean click) {
    if (pending || (!click && !listening)) return;
    main.removeCallbacks(refresh);
    pending = click;
    int id = ++sequence;
    Intent command = new Intent(Protocol.ACTION).setPackage(Protocol.TARGET)
        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        .putExtra("command", Protocol.RECORD_TILE).putExtra("click", click);
    sendOrderedBroadcast(command, null, new BroadcastReceiver() {
      @Override public void onReceive(Context context, Intent intent) {
        if (id != sequence) return;
        pending = false;
        int result = getResultCode();
        if (click && result != Tile.STATE_ACTIVE && result != Tile.STATE_INACTIVE)
          Toast.makeText(context, R.string.native_recording_unavailable, Toast.LENGTH_SHORT).show();
        if (!listening) return;
        Tile tile = getQsTile();
        if (tile == null) return;
        // The manifest label is the fallback for discovery before SystemUI
        // binds this tile. The active tile uses SystemUI's own locale/overlays.
        String label = getResultData();
        if ((result == Tile.STATE_ACTIVE || result == Tile.STATE_INACTIVE)
            && label != null && !label.isBlank()) {
          tile.setLabel(label);
          tile.setContentDescription(label);
        }
        tile.setState(result == Tile.STATE_ACTIVE ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
        if (click || result == Tile.STATE_ACTIVE) main.postDelayed(refresh, click ? 400 : 1000);
      }
    }, main, 0, null, null);
  }
}
