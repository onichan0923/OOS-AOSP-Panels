package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.view.HapticFeedbackConstants;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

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

  private Player wrap() throws Exception {
    var api = new QsHaptics.Api(Player.class, source.getClass(),
        Player.class.getMethod("playToken", Token.class, Object.class),
        Player.class.getMethod("getSystemFeedbackLevel"), Token.class.getMethod("getMinimumFeedbackLevel"));
    return (Player) haptics.wrap(api, source);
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
