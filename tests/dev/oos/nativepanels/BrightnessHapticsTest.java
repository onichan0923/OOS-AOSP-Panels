package dev.oos.nativepanels;

import static org.junit.Assert.*;

import org.junit.Test;

public class BrightnessHapticsTest {
  public interface Factory {
    Object create(Object interaction, Object range, Object orientation, Object config, Object tracker);
  }

  public record Config(float getVelocityInterpolatorFactor, float getProgressInterpolatorFactor,
      float getProgressBasedDragMinScale, float getProgressBasedDragMaxScale, float getAdditionalVelocityMaxBump,
      float getDeltaMillisForDragInterval, float getDeltaProgressForDragThreshold, int getNumberOfLowTicks,
      float getMaxVelocityToScale, int getVelocityAxis, float getUpperBookendScale, float getLowerBookendScale,
      float getExponent, float getSliderStepSize, Object getFilter) {
    public Config copy(float velocity, float progress, float min, float max, float bump, float interval,
        float threshold, int ticks, float speed, int axis, float upper, float lower, float exponent,
        float step, Object filter) {
      return new Config(velocity, progress, min, max, bump, interval, threshold, ticks, speed, axis,
          upper, lower, exponent, step, filter);
    }
  }

  private final BrightnessHaptics haptics = new BrightnessHaptics();
  private final Object filter = new Object();

  private Config profile(float min, float max, float edge, float step) {
    return new Config(1f, 1.1f, min, max, .15f, 12f, .015f, 5, 1f, 0, 1f, edge, 1f / .89f, step, filter);
  }

  private Factory wrap(Factory factory) {
    Object[] args = new Object[18];
    args[12] = factory;
    args[16] = 0x7fffffff;
    haptics.apply(Factory.class, args);
    assertEquals(args[12] == factory ? 0x7fffffff : 0x7ffffc7f, args[16]);
    return (Factory) args[12];
  }

  @Test public void onlyDragScalesAndSlowImpactChangeAcrossRecompositions() {
    int[] calls = {0};
    Factory factory = (source, range, orientation, config, tracker) -> {
      calls[0]++;
      assertArrayEquals(new Object[]{"source", "range", "horizontal", "tracker"},
          new Object[]{source, range, orientation, tracker});
      return config;
    };
    Factory adapted = wrap(factory);
    assertSame(adapted, wrap(factory));
    assertSame(adapted, wrap(adapted));
    assertEquals(adapted, adapted);
    Config stock = profile(0f, .2f, .05f, 0f);
    Object tuned = adapted.create("source", "range", "horizontal", stock, "tracker");
    assertEquals(profile(.10f, .36f, .40f, 0f), tuned);
    assertEquals(profile(0f, .2f, .05f, 0f), stock);
    assertEquals("tuned", haptics.status());
    assertEquals(1, calls[0]);
  }

  @Test public void otherProfilesAndUnknownRomShapesPassThroughUnchanged() {
    Factory adapted = wrap((s, r, o, config, t) -> config);
    for (Object value : new Object[]{profile(0f, .2f, .05f, .1f), profile(0f, .6f, .05f, 0f),
        profile(0f, 0f, 0f, 0f), new Object()}) {
      assertSame(value, adapted.create(null, null, null, value, null));
      assertEquals("stock", haptics.status());
    }
  }

  @Test public void neverRetryAnUnsuccessfulSystemFactory() {
    int[] calls = {0};
    Factory adapted = wrap((s, r, o, config, t) -> {
      calls[0]++;
      throw new IllegalStateException();
    });
    assertThrows(IllegalStateException.class,
        () -> adapted.create(null, null, null, profile(0f, .2f, .05f, 0f), null));
    assertEquals(1, calls[0]);
  }
}
