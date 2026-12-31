package dev.oos.nativepanels;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Toast;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

public final class HelpDialog extends DialogFragment {
  static final String TAG = "help";
  private static final String INTRO_SHOWN = "intro_shown";

  static boolean shouldIntroduce(Context context) {
    if (context.getSharedPreferences(TAG, Context.MODE_PRIVATE).getBoolean(INTRO_SHOWN, false))
      return false;
    // Existing installations predate this preference. An APK update must stay quiet.
    try {
      var info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
      return info.firstInstallTime > 0 && info.firstInstallTime == info.lastUpdateTime;
    } catch (PackageManager.NameNotFoundException unavailable) {
      return false;
    }
  }

  @Override public void onStart() {
    super.onStart();
    requireContext().getSharedPreferences(TAG, Context.MODE_PRIVATE).edit()
        .putBoolean(INTRO_SHOWN, true).apply();
  }

  @Override public Dialog onCreateDialog(Bundle state) {
    var dialog = new MaterialAlertDialogBuilder(requireContext());
    View body = LayoutInflater.from(dialog.getContext()).inflate(R.layout.help_dialog, null);
    MainActivity.wrapText(body.findViewById(R.id.help_scope));
    MainActivity.wrapText(body.findViewById(R.id.help_companions));
    link(body.findViewById(R.id.help_myfc), "https://t.me/+6AnXLj3reLI3ZWRl");
    link(body.findViewById(R.id.help_coe), "https://t.me/couiexpressive");
    link(body.findViewById(R.id.help_coloros_notify_icon), "https://t.me/XiaofangInternet");
    return dialog.setTitle(R.string.help_title)
        .setView(body)
        .setPositiveButton(R.string.close, null)
        .create();
  }

  private void link(MaterialButton button, String url) {
    String description = getString(R.string.help_telegram, button.getText());
    button.setContentDescription(description);
    button.setTooltipText(description);
    button.setOnClickListener(v -> {
      try {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
      } catch (ActivityNotFoundException | SecurityException unavailable) {
        Toast.makeText(requireContext(), R.string.help_link_failed, Toast.LENGTH_LONG).show();
      }
    });
  }
}
