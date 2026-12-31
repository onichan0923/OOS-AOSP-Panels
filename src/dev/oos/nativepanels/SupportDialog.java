package dev.oos.nativepanels;

import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Environment;
import android.os.FileUtils;
import android.provider.MediaStore;
import android.provider.MediaStore.Images.Media;
import android.view.LayoutInflater;
import android.widget.ImageView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.IOException;

public final class SupportDialog extends DialogFragment {
  static final String TAG = "support";
  static final String IMAGE_TAG = "support-image";

  @Override public Dialog onCreateDialog(Bundle state) {
    var builder = new MaterialAlertDialogBuilder(requireContext());
    var inflater = LayoutInflater.from(builder.getContext());
    if (!IMAGE_TAG.equals(getTag())) {
      var body = inflater.inflate(R.layout.support_dialog, null);
      MainActivity.wrapText(body.findViewById(R.id.support_message));
      body.findViewById(R.id.support_wechat).setOnClickListener(v -> {
        new SupportDialog().show(getParentFragmentManager(), IMAGE_TAG);
        dismiss();
      });
      MainActivity.bindDialogLink(body.findViewById(R.id.support_kofi), "https://ko-fi.com/yurei_oni");
      return builder.setTitle(R.string.support_title).setView(body)
          .setPositiveButton(R.string.close, null)
          .create();
    }

    ImageView image = (ImageView) inflater.inflate(R.layout.support_image, null);
    image.setContentDescription(getString(R.string.support_wechat));
    var options = new BitmapFactory.Options();
    options.inScaled = false;
    image.setImageBitmap(BitmapFactory.decodeResource(getResources(), R.raw.support_wechat, options));
    AlertDialog dialog = builder.setTitle(R.string.support_wechat).setView(image)
        .setNegativeButton(R.string.close, null)
        .setPositiveButton(R.string.support_save, null)
        .create();
    // Keep the code visible after saving, and allow a retry if storage was unavailable.
    dialog.setOnShowListener(ignored -> {
      var save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
      save.setOnClickListener(v -> {
        save.setEnabled(false);
        Context app = requireContext().getApplicationContext();
        new Thread(() -> {
          boolean saved = saveImage(app);
          app.getMainExecutor().execute(() -> {
            save.setEnabled(true);
            Toast.makeText(app, saved ? R.string.support_saved : R.string.support_save_failed,
                Toast.LENGTH_SHORT).show();
          });
        }, "support-image-save").start();
      });
    });
    return dialog;
  }

  static boolean saveImage(Context context) {
    var resolver = context.getContentResolver();
    var values = new ContentValues();
    values.put(Media.DISPLAY_NAME, "Shirasagi-WeChat.png");
    values.put(Media.MIME_TYPE, "image/png");
    values.put(Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Shirasagi");
    values.put(Media.IS_PENDING, 1);
    try {
      var uri = resolver.insert(Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
      if (uri == null) return false;
      boolean published = false;
      try {
        // Copy the packaged PNG verbatim, independently of the preview's display size.
        try (var input = context.getResources().openRawResource(R.raw.support_wechat);
             var output = resolver.openOutputStream(uri)) {
          if (output == null || FileUtils.copy(input, output) == 0) return false;
        }
        values.clear();
        values.put(Media.IS_PENDING, 0);
        published = resolver.update(uri, values, null, null) == 1;
        return published;
      } finally {
        if (!published) resolver.delete(uri, null, null);
      }
    } catch (IOException | RuntimeException unavailable) {
      return false;
    }
  }
}
