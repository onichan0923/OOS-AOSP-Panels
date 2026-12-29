package dev.oos.nativepanels;

import static org.junit.Assert.*;

import org.junit.Test;

public class BrightnessHapticsTest {
  public interface Factory {
    Object create(Object interaction, Object range, Object orientation, Object config, Object tracker);
  }

  private final BrightnessHaptics haptics = new BrightnessHaptics(new QsHaptics(() -> true, () -> false, e -> false));

  private static Object owner() {
    try {
      return ((ThreadLocal<?>) Reflect.field(BrightnessHaptics.class, "creating").get(null)).get();
    } catch (ReflectiveOperationException ex) {
      throw new AssertionError(ex);
    }
  }

  private Factory wrap(Factory factory) {
    Object[] args = new Object[18];
    args[12] = factory;
    args[16] = 0x7fffffff;
    haptics.apply(Factory.class, args);
    assertEquals(args[12] == factory ? 0x7fffffff : 0x7ffffc7f, args[16]);
    return (Factory) args[12];
  }

  @Test public void factoryIsScopedToTheQsSliderAndNeverChangesItsNativeProfile() {
    Object profile = new Object();
    int[] calls = {0};
    Factory factory = (source, range, orientation, config, tracker) -> {
      calls[0]++;
      assertSame(haptics, owner());
      assertArrayEquals(new Object[]{"source", "range", "horizontal", profile, "tracker"},
          new Object[]{source, range, orientation, config, tracker});
      return config;
    };
    Factory adapted = wrap(factory);
    assertSame(adapted, wrap(factory));
    assertSame(adapted, wrap(adapted));
    assertEquals(adapted, adapted);
    assertSame(profile, adapted.create("source", "range", "horizontal", profile, "tracker"));
    assertEquals(1, calls[0]);
    assertNull(owner());
  }

  @Test public void neverRetryAnUnsuccessfulSystemFactory() {
    int[] calls = {0};
    Factory adapted = wrap((s, r, o, config, t) -> {
      calls[0]++;
      throw new IllegalStateException();
    });
    assertThrows(IllegalStateException.class,
        () -> adapted.create(null, null, null, new Object(), null));
    assertEquals(1, calls[0]);
    assertNull(owner());
  }
}
