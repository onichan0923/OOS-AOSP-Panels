package dev.oos.nativepanels;

import static org.junit.Assert.*;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.List;
import org.junit.Test;

public class MediaDiagnosticsTest {
  static final class Source {
    List<?> getCurrentMedia() { return List.of("private title"); }
  }

  static final class Interactor {
    Object repository = new Source();
    List<?> getSessions() { return List.of(1, 2); }
    boolean getAllowMediaOnLockscreen() { return false; }
  }

  static final class Player {
    final Interactor interactor = new Interactor();
    int reads;
    List<?> getCards() { reads++; return List.of(); }
    boolean isCarouselVisible() { return false; }
    boolean isOnLockscreen() { return true; }
  }

  @Test public void distinguishesStaleLockStateAndDifferentSourcesWithoutLoggingContent() {
    MediaDiagnostics diagnostics = new MediaDiagnostics();
    Player model = new Player();
    diagnostics.observe(model);
    assertEquals(0, model.reads);
    String status = diagnostics.report(model.interactor.repository, false);
    assertEquals(1, model.reads);
    assertTrue(status.contains("locked=false current=1 modelCards=0 modelSessions=2 sameRepo=true"));
    assertTrue(status.contains("carouselVisible=false modelOnLockscreen=true allowLockscreen=false"));
    assertFalse(status.contains("private title"));
    assertTrue(diagnostics.report(new Source(), false).contains("sameRepo=false"));
    diagnostics.clear();
    assertTrue(diagnostics.report(null, true).contains("viewModel=none"));
  }

  @Test public void missingApiDoesNotMaskOtherFields() {
    MediaDiagnostics diagnostics = new MediaDiagnostics();
    Object model = new Object() {
      List<?> getCards() { return List.of(1); }
      boolean isCarouselVisible() { throw new IllegalStateException(); }
    };
    diagnostics.observe(model);
    String status = diagnostics.report(null, false);
    assertTrue(status.contains("modelCards=1 modelSessions=? sameRepo=? carouselVisible=?"));
  }

  public static void fail() {
    throw new UndeclaredThrowableException(new IllegalArgumentException("private title"));
  }
  public static void succeed() {}

  @Test public void onlySuccessfulRenderCountsAndOriginalFailureStillPropagates() throws Exception {
    MediaDiagnostics diagnostics = new MediaDiagnostics();
    InvocationTargetException failure = assertThrows(InvocationTargetException.class,
        () -> diagnostics.render(getClass().getMethod("fail")));
    assertSame(failure.getCause().getCause(), Reflect.unwrap(failure));
    String status = diagnostics.report(null, false);
    assertTrue(status.contains("nativeRendered=false lastRenderError=java.lang.IllegalArgumentException"));
    assertFalse(status.contains("private title"));
    diagnostics.render(getClass().getMethod("succeed"));
    assertTrue(diagnostics.report(null, false).contains("nativeRendered=true"));
    diagnostics.clear();
    assertTrue(diagnostics.report(null, false).contains("lastRenderError=none"));
  }

  @Test public void keepOrdinaryExceptionsAndEmptyWrappers() {
    Throwable ordinary = new IllegalStateException(new Exception());
    assertSame(ordinary, Reflect.unwrap(ordinary));
    Throwable empty = new InvocationTargetException(null);
    assertSame(empty, Reflect.unwrap(new UndeclaredThrowableException(empty)));
  }
}
