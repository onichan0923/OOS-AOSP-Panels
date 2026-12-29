package dev.oos.nativepanels;

import static dev.oos.nativepanels.IntroCompatibility.needsWarning;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class IntroCompatibilityTest {
  @Test public void usesFirmwareRegionBeforeBuildSuffix() {
    assertTrue(needsWarning("CN", "V17.0", "", "", "17"));
    assertTrue(needsWarning("", "", "", "PLK110_17.0.2.100(CN01)", "17"));
    assertFalse(needsWarning("IN", "OxygenOS 17.0", "PLK110_17.0.2.100(CN01)", "", "17"));
  }

  @Test public void vendorVersionTakesPrecedenceOverAndroidAndBuildNumbers() {
    assertFalse(needsWarning("EU", "V17.0", "", "", "16"));
    assertFalse(needsWarning("", "", "CPH2791_17.0.2.401(EX01)", "", "16"));
    assertFalse(needsWarning("TW", "ColorOS V18.0", "", "", "16"));
    assertTrue(needsWarning("EU", "OxygenOS 16.0", "", "", "17"));
    assertTrue(needsWarning("", "", "", "CPH1234_15.0.0.199(EX01)", "17"));
    assertTrue(needsWarning("", "", "", "", "16"));
    assertFalse(needsWarning("", "unknown", "", "test-keys", "unknown"));
  }
}
