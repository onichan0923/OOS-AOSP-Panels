package dev.oos.nativepanels;

import static dev.oos.nativepanels.CombinedMedia.Scenes.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class MediaScenesTest {
  @Test public void movementTimingKeepsSeparateCompletedPullsAndIgnoresMidDragChanges() {
    var frames = new QsExpansionFrames();
    for (var scene : new CombinedMedia.Scenes[]{SHARED, EMPTY}) {
      frames.sample(0, scene, 1);
      frames.sample(.1f, scene, 1_000_000_000L);
      frames.sample(.1f, scene, 1_002_000_000L);
      frames.sample(.6f, scene, 1_010_000_000L);
      frames.sample(1f, scene, scene == SHARED ? 1_050_000_000L : 1_020_000_000L);
    }
    String result = frames.report();
    assertTrue(result.contains("withMedia=2/25.0/40.0 noMedia=2/10.0/10.0"));
    for (var scene : new CombinedMedia.Scenes[]{SHARED, EMPTY}) {
      frames.sample(0, scene, 0);
      frames.sample(.1f, scene, 10);
      frames.sample(.4f, scene, 25);
      frames.sample(.8f, scene, 600_000_000L);
      frames.sample(1f, scene, 610_000_000L);
      frames.sample(0, scene, 0);
      frames.sample(.1f, scene, 10);
      frames.sample(.6f, scene, 20);
      frames.sample(.7f, EXPANDED_ONLY, 40);
      frames.sample(1f, scene, 60);
      assertEquals(result, frames.report());
    }
  }

  @Test public void onlyTheCompressedEndpointInTheCompactSceneGetsAPreferredHeight() {
    Object compressed = new Object(), preferred = new Object(), base = new Object();
    var endpoint = new CombinedMedia.CompactEndpoint(compressed, preferred);
    assertSame(preferred, endpoint.modifier(true, compressed, base));
    assertSame(base, endpoint.modifier(false, compressed, base));
    assertSame(base, endpoint.modifier(true, new Object(), base));
    assertSame(base, new CombinedMedia.CompactEndpoint(null, null).modifier(true, null, base));
  }

  @Test public void bothScenesReuseStableActionsButNeverKeepAChangedTransportOrStaleSession() {
    var cache = new CombinedMedia.TransportCache();
    Object action = new Object(), run = new Object(), model = new Object();
    cache.put(action, 11, run, null, 2, "play", model);
    for (int i = 0; i < 1600; i++)
      assertSame(model, cache.find(action, 11, run, null, 2, "play"));
    assertEquals(1600, cache.hits());
    assertNull(cache.find(action, 11, run, null, 3, "play"));
    assertNull(cache.find(action, 11, run, null, 2, "pause"));
    assertNull(cache.find(action, 11, new Object(), null, 2, "play"));
    assertNull(cache.find(action, 11, run, new Object(), 2, "play"));
    assertNull(cache.find(action, 12, run, null, 2, "play"));
    assertNull(cache.find(new Object(), 11, run, null, 2, "play"));
    cache.clear();
    assertNull(cache.find(action, 11, run, null, 2, "play"));
  }

  @Test public void reusesCallbacksOnlyForTheSamePlayerAndLiveExpansionSource() {
    Object factory = new Object(), style = new Object(), behavior = new Object(), dismiss = new Object();
    Object visible = new Object(), location = new Object(), expansion = new Object();
    var slot = new CombinedMedia.Slot(factory, style, behavior, dismiss, visible, location, expansion,
        new Object());
    assertTrue(slot.matches(factory, style, behavior, dismiss, visible, location, expansion));
    assertFalse(slot.matches(factory, style, behavior, dismiss, visible, location, new Object()));
    assertFalse(slot.matches(factory, style, behavior, dismiss, visible, new Object(), expansion));
    assertFalse(slot.matches(factory, style, behavior, new Object(), visible, location, expansion));
    assertFalse(slot.matches(factory, style, behavior, dismiss, new Object(), location, expansion));
    assertFalse(slot.matches(new Object(), style, behavior, dismiss, visible, location, expansion));
    assertFalse(slot.matches(factory, new Object(), behavior, dismiss, visible, location, expansion));
    assertFalse(slot.matches(factory, style, new Object(), dismiss, visible, location, expansion));
  }

  @Test public void swipingTheCompactCardRemovesItsSlotEvenWithAStaleLegacyHost() {
    assertTrue(fromCards(true, true, false).visible(true));
    assertEquals(EXPANDED_ONLY, fromCards(true, true, true));
    assertFalse(fromCards(true, true, true).visible(true));
    assertTrue(fromCards(true, true, true).visible(false));
  }

  @Test public void resumableAndEmptyListsDoNotReserveCollapsedSpace() {
    assertEquals(EXPANDED_ONLY, fromCards(true, false, false));
    assertFalse(EXPANDED_ONLY.visible(true));
    assertTrue(EXPANDED_ONLY.visible(false));
    assertEquals(EMPTY, fromCards(false, false, false));
    assertFalse(EMPTY.visible(true));
    assertFalse(EMPTY.visible(false));
  }

  @Test public void freshPlaybackSharesBothScenes() {
    assertEquals(SHARED, fromCards(true, true, false));
    assertTrue(SHARED.visible(true));
    assertTrue(SHARED.visible(false));
  }
}
