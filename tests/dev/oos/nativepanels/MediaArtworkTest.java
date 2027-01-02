package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.media.MediaMetadata;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class MediaArtworkTest {
  @Test public void lateCoverCannotCrossTracksPlayersOrSupersedeNativeArtwork() {
    var song = new MediaArtwork.Track(42, 1, "app", "Song", "Artist");
    var slot = new MediaArtwork.Slot(song);
    assertTrue(slot.accepts(song, slot));
    assertFalse(slot.accepts(new MediaArtwork.Track(42, 2, "app", "Song", "Artist"), slot));
    assertFalse(slot.accepts(new MediaArtwork.Track(42, 1, "app", "Next", "Artist"), slot));
    assertFalse(slot.accepts(new MediaArtwork.Track(42, 1, "app", "Song", "Other"), slot));
    assertFalse(slot.accepts(song, new MediaArtwork.Slot(song)));
    assertFalse(slot.accepts(song, null));
    slot.icon = new Object();
    assertFalse(slot.accepts(song, slot));
  }

  @Test public void missingMetadataDoesNotReuseTheLastSong() {
    var song = new MediaArtwork.Track(42, 1, "app", "Song", "Artist");
    var meta = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, "Song")
        .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, "Artist");
    assertTrue(song.matches(meta.build()));
    assertFalse(song.matches(meta.putString(MediaMetadata.METADATA_KEY_TITLE, "Next").build()));
    assertFalse(song.matches(null));
    assertFalse(new MediaArtwork.Track(42, 1, "app", "", "Artist").identified());
  }
}
