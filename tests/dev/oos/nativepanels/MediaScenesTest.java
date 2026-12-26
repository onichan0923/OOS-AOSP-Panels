package dev.oos.nativepanels;

import static dev.oos.nativepanels.CombinedMedia.Scenes.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class MediaScenesTest {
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
