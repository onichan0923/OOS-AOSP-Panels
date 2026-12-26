package dev.oos.nativepanels;

import android.os.Bundle;
import androidx.fragment.app.DialogFragment;

/** Android may restore the old upgrade dialog by class name after replacing the APK. */
public final class UpdateRestartPrompt extends DialogFragment {
  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    setShowsDialog(false);
  }

  @Override public void onStart() {
    super.onStart();
    dismissAllowingStateLoss();
  }
}
