package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.content.ContentUris;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.MediaStore.Images.Media;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SupportImageTest {
  private final Uri pictures = Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);

  @Test public void savesTheWeChatPngWithoutReencodingIt() throws Exception {
    var app = RuntimeEnvironment.getApplication();
    var resolver = shadowOf(app.getContentResolver());
    resolver.setNextDatabaseIdForInserts(0);
    var target = ContentUris.withAppendedId(pictures, 1);
    var bytes = new ByteArrayOutputStream();
    resolver.registerOutputStream(target, bytes);
    assertTrue(SupportDialog.saveImage(app));
    var insert = resolver.getInsertStatements().get(0);
    var values = insert.getContentValues();
    assertEquals(pictures, insert.getUri());
    assertEquals("image/png", values.getAsString(Media.MIME_TYPE));
    assertEquals("Pictures/Shirasagi", values.getAsString(Media.RELATIVE_PATH));
    assertEquals("Shirasagi-WeChat.png", values.getAsString(Media.DISPLAY_NAME));
    assertEquals(Integer.valueOf(1), values.getAsInteger(Media.IS_PENDING));
    try (var original = app.getResources().openRawResource(R.raw.support_wechat)) {
      assertArrayEquals(original.readAllBytes(), bytes.toByteArray());
    }
    var update = resolver.getUpdateStatements().get(0);
    assertEquals(target, update.getUri());
    assertEquals(Integer.valueOf(0), update.getContentValues().getAsInteger(Media.IS_PENDING));
    assertTrue(resolver.getDeletedUris().isEmpty());
  }

  @Test public void failedWriteRemovesItsPendingImage() {
    var app = RuntimeEnvironment.getApplication();
    var resolver = shadowOf(app.getContentResolver());
    resolver.setNextDatabaseIdForInserts(0);
    var target = ContentUris.withAppendedId(pictures, 1);
    resolver.registerOutputStream(target, new OutputStream() {
      @Override public void write(int value) throws IOException { throw new IOException("storage full"); }
    });
    assertFalse(SupportDialog.saveImage(app));
    assertTrue(resolver.getUpdateStatements().isEmpty());
    assertEquals(java.util.List.of(target), resolver.getDeletedUris());
  }
}
