package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class QsHapticsTest {
  public enum Level { OFF, ON }
  public enum Token {
    SWITCH_ON, SWITCH_OFF, LONG_PRESS, DRAG_INDICATOR_CONTINUOUS, DRAG_INDICATOR_DISCRETE,
    DRAG_THRESHOLD_INDICATOR_LIMIT, OTHER;
    public Level getMinimumFeedbackLevel() { return Level.ON; }
  }

  public interface Player {
    Level getSystemFeedbackLevel();
    void playToken(Token token, Object properties);
  }

  private final List<Token> delegated = new ArrayList<>();
  private final List<Integer> requests = new ArrayList<>();
  private Object lastProperties;
  private boolean enabled = true, oplus, rejected;
  private Level level = Level.ON;
  private final Player source = new Player() {
    public Level getSystemFeedbackLevel() { return level; }
    public void playToken(Token token, Object properties) {
      delegated.add(token);
      lastProperties = properties;
    }
  };
  private final QsHaptics haptics = new QsHaptics(() -> enabled, () -> oplus, effect -> {
    requests.add(effect);
    if (rejected && effect == HapticFeedbackConstants.LONG_PRESS) throw new IllegalArgumentException();
    return !rejected;
  });

  private QsHaptics.Api api() throws Exception {
    return new QsHaptics.Api(Player.class, source.getClass(),
        Player.class.getMethod("playToken", Token.class, Object.class),
        Player.class.getMethod("getSystemFeedbackLevel"), Token.class.getMethod("getMinimumFeedbackLevel"));
  }

  private Player wrap() throws Exception { return (Player)haptics.wrap(api(), source); }

  public static class Slider {
    public float normalize(float position) { return position / 100; }
  }

  public static class Coui {
    public int mMin = -1, mMax = 100;
    static Coui instance;
    boolean dragging, cleared, released;
    final List<Integer> values = new ArrayList<>();
    public Coui(Context context) { instance = this; }
    public static void registerHapticObserver(Context context) {}
    public void setView(View view) {}
    public void setDragging(boolean value) { dragging = value; }
    public void performFeedback(int value) {
      assertTrue(dragging);
      values.add(value);
    }
    public void clearPendingTasks() { cleared = true; }
    public void release() { released = true; }
  }

  @Test public void couiReceivesUnfilteredPositionOnceAndRespectsBothSwitches() throws Exception {
    var slider = new BrightnessHaptics(haptics);
    View frame = new View(RuntimeEnvironment.getApplication());
    var api = new BrightnessHaptics.SliderApi(api(), Slider.class.getMethod("normalize", float.class),
        Token.DRAG_INDICATOR_CONTINUOUS, Token.DRAG_THRESHOLD_INDICATOR_LIMIT, Coui.class, Coui.class);
    Reflect.field(BrightnessHaptics.class, "model").set(slider, new Slider());
    Player player = (Player)slider.bindPlayer(api.api(), source);
    Coui.instance = null;
    slider.onInput(api, frame, 30);
    oplus = true;
    enabled = false;
    slider.onInput(api, frame, 40);
    enabled = true;
    level = Level.OFF;
    slider.onInput(api, frame, 50);
    assertNull(Coui.instance);
    level = Level.ON;
    for (int value : new int[]{0, 1, 50, 99, 100}) slider.onInput(api, frame, value);
    assertEquals("COUI", slider.status());
    Coui handler = Coui.instance;
    assertEquals(0, handler.mMin);
    assertEquals(65535, handler.mMax);
    assertEquals(List.of(0, 655, 32768, 64880, 65535), handler.values);
    slider.stop();
    assertFalse(handler.dragging);
    assertTrue(handler.cleared);
    player.playToken(Token.DRAG_INDICATOR_CONTINUOUS, null);
    player.playToken(Token.DRAG_THRESHOLD_INDICATOR_LIMIT, null);
    player.playToken(Token.SWITCH_ON, null);
    assertEquals(List.of(QsHaptics.SHORT), requests);
    assertTrue(delegated.isEmpty());
    oplus = false;
    slider.onInput(api, frame, 60);
    player.playToken(Token.DRAG_INDICATOR_CONTINUOUS, null);
    assertEquals(List.of(Token.DRAG_INDICATOR_CONTINUOUS), delegated);
    assertEquals(5, handler.values.size());
    slider.release();
    assertTrue(handler.released);
  }

  @Test public void incompatibleSliderFallsBackToOneOplusEffect() throws Exception {
    var slider = new BrightnessHaptics(haptics);
    var api = new BrightnessHaptics.SliderApi(api(), Slider.class.getMethod("normalize", float.class),
        Token.DRAG_INDICATOR_CONTINUOUS, Token.DRAG_THRESHOLD_INDICATOR_LIMIT, Object.class, Coui.class);
    Reflect.field(BrightnessHaptics.class, "model").set(slider, new Slider());
    Player player = (Player)slider.bindPlayer(api.api(), source);
    oplus = true;
    slider.onInput(api, new View(RuntimeEnvironment.getApplication()), 30);
    assertEquals("fallback", slider.status());
    player.playToken(Token.DRAG_INDICATOR_CONTINUOUS, null);
    assertEquals(List.of(QsHaptics.STEP), requests);
    assertTrue(delegated.isEmpty());
  }

  @Test public void originalProfileIsPreservedUntilEnabledAndCanBeRestoredLive() throws Exception {
    Player player = wrap();
    assertSame(player, wrap());
    Object properties = new Object();
    player.playToken(Token.DRAG_INDICATOR_CONTINUOUS, properties);
    assertSame(properties, lastProperties);
    player.playToken(Token.SWITCH_ON, null);
    assertTrue(requests.isEmpty());
    oplus = true;
    player.playToken(Token.SWITCH_ON, null);
    player.playToken(Token.SWITCH_OFF, null);
    player.playToken(Token.LONG_PRESS, null);
    player.playToken(Token.DRAG_INDICATOR_CONTINUOUS, properties);
    player.playToken(Token.DRAG_INDICATOR_DISCRETE, properties);
    player.playToken(Token.DRAG_THRESHOLD_INDICATOR_LIMIT, properties);
    assertEquals("OPlus", haptics.status());
    oplus = false;
    player.playToken(Token.LONG_PRESS, null);
    assertEquals("AOSP", haptics.status());
    assertEquals(List.of(0x12f, 0x12f, HapticFeedbackConstants.LONG_PRESS, 0x131, 0x131, 0x132), requests);
    assertEquals(List.of(Token.DRAG_INDICATOR_CONTINUOUS, Token.SWITCH_ON, Token.LONG_PRESS), delegated);
  }

  @Test public void systemSwitchSuppressesBothProfilesAndTheStockFallback() throws Exception {
    Player player = wrap();
    enabled = false;
    for (boolean mode : new boolean[]{false, true}) {
      oplus = mode;
      for (Token token : Token.values()) player.playToken(token, null);
    }
    enabled = true;
    level = Level.OFF;
    assertEquals(level, player.getSystemFeedbackLevel());
    player.playToken(Token.LONG_PRESS, null);
    assertEquals("muted", haptics.status());
    assertTrue(requests.isEmpty());
    assertTrue(delegated.isEmpty());
    level = Level.ON;
    player.playToken(Token.SWITCH_OFF, null);
    assertEquals(List.of(0x12f), requests);
  }

  @Test public void unknownOrUnsupportedEventsAreDelegatedOnce() throws Exception {
    Player player = wrap();
    oplus = rejected = true;
    player.playToken(Token.OTHER, null);
    player.playToken(Token.SWITCH_OFF, null);
    player.playToken(Token.LONG_PRESS, null);
    assertEquals(List.of(0x12f, HapticFeedbackConstants.LONG_PRESS), requests);
    assertEquals(List.of(Token.OTHER, Token.SWITCH_OFF, Token.LONG_PRESS), delegated);
    assertEquals("AOSP", haptics.status());
  }
}
