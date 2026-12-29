package dev.oos.nativepanels;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** The existing startup queue resumes with usage notes when this window gives up focus. */
public final class IntroWarning extends DialogFragment {
  static final String TAG = "intro_warning";

  static boolean showIfNeeded(MainActivity activity) {
    if (activity.getSharedPreferences(HelpDialog.TAG, Context.MODE_PRIVATE).getBoolean(TAG, false))
      return false;
    if (!IntroCompatibility.needsWarning()) return false;
    new IntroWarning().showNow(activity.getSupportFragmentManager(), TAG);
    return true;
  }

  @Override public Dialog onCreateDialog(Bundle state) {
    return new MaterialAlertDialogBuilder(requireContext(), R.style.WarningDialog)
        .setTitle(R.string.intro_warning_title)
        .setMessage(R.string.intro_warning_message)
        .setPositiveButton(R.string.intro_continue, null)
        .create();
  }

  @Override public void onStart() {
    super.onStart();
    requireContext().getSharedPreferences(HelpDialog.TAG, Context.MODE_PRIVATE).edit()
        .putBoolean(TAG, true).apply();
  }
}
