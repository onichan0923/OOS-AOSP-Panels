package dev.oos.nativepanels;

import android.os.Bundle;
import androidx.fragment.app.DialogFragment;

/** Android can restore a dialog by its old class name after replacing the APK. */
abstract class RetiredDialog extends DialogFragment {
  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    setShowsDialog(false);
  }

  @Override public void onStart() {
    super.onStart();
    dismissAllowingStateLoss();
  }
}
