package dev.oos.nativepanels;

import static org.junit.Assert.*;
import org.junit.Test;

public class ShadeDismissTest {
  @Test public void tileDialogKeepsTheFullGridUntilTheShadeReachesZero() {
    CombinedSettingsLaunch launch = new CombinedSettingsLaunch(null);
    assertTrue(launch.shouldHoldScene(1f));
    launch.holdScene(1f, 0f);
    assertFalse(launch.shouldHoldScene(1f));
    for (float shade : new float[]{.9f, .5f, .1f, .001f}) {
      assertEquals(1f, launch.sceneDuringExit(0f, shade), 0f);
      assertEquals(0f, launch.translationDuringExit(-500f, shade), 0f);
    }
    assertEquals(0f, launch.sceneDuringExit(0f, 0f), 0f);
    assertEquals(-1546f, launch.translationDuringExit(-1546f, 0f), 0f);
    launch.panelState(true, false, false);
    launch.panelState(false, true, false);
    assertEquals(0f, launch.sceneDuringExit(0f, .4f), 0f);
    assertEquals(-200f, launch.translationDuringExit(-200f, .4f), 0f);
    assertTrue(launch.shouldHoldScene(1f));
  }

  @Test public void touchingDuringDismissImmediatelyReleasesTheSceneAndOffset() {
    CombinedSettingsLaunch launch = new CombinedSettingsLaunch(null);
    launch.holdScene(1f, 0f);
    launch.interruptForTouch();
    assertEquals(.3f, launch.sceneDuringExit(.3f, .7f), 0f);
    assertEquals(-70f, launch.translationDuringExit(-70f, .7f), 0f);
    assertTrue(launch.shouldHoldScene(1f));
    assertFalse(launch.shouldHoldScene(.25f));
  }

  @Test public void onlyASettledExpandedSceneIsEligible() {
    assertTrue(CombinedSettingsLaunch.fullyExpanded(1f));
    assertFalse(CombinedSettingsLaunch.fullyExpanded(.8f));
    assertFalse(CombinedSettingsLaunch.fullyExpanded(0f));
    assertFalse(CombinedSettingsLaunch.fullyExpanded(Float.NaN));
    assertFalse(CombinedSettingsLaunch.fullyExpanded(Float.POSITIVE_INFINITY));
  }

  @Test public void frameAndCanvasTogetherFollowPanelHeight() {
    int startY = 80;
    for (int inherited : new int[]{0, -40, -100}) {
      float added = CombinedSettingsLaunch.remainingTravel(1200, 800, startY, startY + inherited);
      assertEquals(-400f, inherited + added, 0f);
    }
    assertEquals(0f, CombinedSettingsLaunch.remainingTravel(1200, 800, 80, -320), 0f);
    assertEquals(0f, CombinedSettingsLaunch.remainingTravel(1200, 1200, 80, 80), 0f);
  }

  @Test public void ordinaryGesturesUseTheirOwnSceneAndTranslation() {
    CombinedSettingsLaunch launch = new CombinedSettingsLaunch(null);
    assertEquals(.37f, launch.sceneDuringExit(.37f, .8f), 0f);
    assertEquals(-63f, launch.translationDuringExit(-63f, .8f), 0f);
    assertEquals(.37f, CombinedSettingsLaunch.closingExpansion(1f, .37f), 0f);
  }
}
