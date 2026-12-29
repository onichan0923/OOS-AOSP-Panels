package dev.oos.nativepanels;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** Only accepting the warning lets the startup queue proceed to the usage notes. */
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
    var warning = new MaterialAlertDialogBuilder(requireContext(), R.style.WarningDialog)
        .setTitle(R.string.intro_warning_title)
        .setMessage(R.string.intro_warning_message)
        .setPositiveButton(R.string.intro_use_anyway, (dialog, which) ->
            requireContext().getSharedPreferences(HelpDialog.TAG, Context.MODE_PRIVATE)
                .edit().putBoolean(TAG, true).apply())
        .create();
    warning.setCanceledOnTouchOutside(false);
    return warning;
  }

  @Override public void onCancel(DialogInterface dialog) {
    super.onCancel(dialog);
    var activity = getActivity();
    if (activity != null) activity.finish();
  }
}
