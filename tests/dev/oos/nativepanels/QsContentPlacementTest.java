package dev.oos.nativepanels;

import static org.junit.Assert.*;
import org.junit.Test;

public class QsContentPlacementTest {
  static final class Fragment {
    float viewAlpha = 1f;
  }

  // The same capture as the QS Content graphicsLayer lambda in 17.0.2.
  static final class Fragment$$ExternalSyntheticLambda5 {
    final Fragment f$0;
    Fragment$$ExternalSyntheticLambda5(Fragment fragment) { f$0 = fragment; }
  }

  static final class Fragment$$ExternalSyntheticLambda6 {
    final Fragment renamed;
    Fragment$$ExternalSyntheticLambda6(Fragment fragment) { renamed = fragment; }
  }

  static final class Layer {
    boolean isPlaced = true, valid = true;
    float lastLayerAlpha = 1f;
    Object block;
    Layer parent;
    int refreshes;

    Layer getLayoutNode() { return this; }
    Layer getMeasurePassDelegate$ui() { return this; }
    Layer getOuterCoordinator$ui() { return this; }
    Layer getWrappedBy$ui() { return parent; }
    Object getLayerBlock() { return block; }
    boolean isValidOwnerScope() { return valid; }
    boolean isTransparent() { return lastLayerAlpha == 0f || (parent != null && parent.isTransparent()); }

    void updateLayerParameters(boolean notifyChanges) {
      assertTrue(notifyChanges);
      refreshes++;
      lastLayerAlpha = block instanceof Fragment$$ExternalSyntheticLambda6 updated
          ? updated.renamed.viewAlpha : ((Fragment$$ExternalSyntheticLambda5)block).f$0.viewAlpha;
    }
  }

  private final Fragment fragment = new Fragment();
  private final Layer header = new Layer(), box = new Layer();

  @org.junit.Before public void staleLayerAfterDismissal() {
    header.parent = new Layer();
    header.parent.block = new Object();
    header.parent.parent = box;
    box.block = new Fragment$$ExternalSyntheticLambda5(fragment);
    box.lastLayerAlpha = 0f;
  }

  @Test public void cancelledPromptCanRecoverWithoutARecordingTransition() throws Throwable {
    assertEquals(QsContentPlacement.State.TRANSPARENT, QsContentPlacement.inspectHolder(header));
    assertEquals("reapplied/1.0", QsContentPlacement.refreshAlpha(header, fragment));
    assertEquals(QsContentPlacement.State.PLACED, QsContentPlacement.inspectHolder(header));
    assertEquals(0, header.refreshes + header.parent.refreshes);
    QsContentPlacement.refreshAlpha(header, fragment);
    assertEquals(1, box.refreshes);
  }

  @Test public void nativeOpacityIsReevaluatedAndOtherLayersRemainUntouched() throws Throwable {
    header.parent.lastLayerAlpha = 0f;
    fragment.viewAlpha = .42f;
    QsContentPlacement.refreshAlpha(header, fragment);
    assertEquals(.42f, box.lastLayerAlpha, 0f);
    assertEquals(0, header.parent.refreshes);
    assertEquals(QsContentPlacement.State.TRANSPARENT, QsContentPlacement.inspectHolder(header));
  }

  @Test public void renumberedCallbackRecoversOnlyItsOwnLayer() throws Throwable {
    box.block = new Fragment$$ExternalSyntheticLambda6(fragment);
    header.parent.block = new Fragment$$ExternalSyntheticLambda6(new Fragment());
    assertEquals("reapplied/1.0", QsContentPlacement.refreshAlpha(header, fragment));
    assertEquals(0, header.parent.refreshes);
  }

  @Test public void ambiguousOwnershipLeavesBothLayersAlone() throws Throwable {
    header.parent.block = new Fragment$$ExternalSyntheticLambda6(fragment);
    header.parent.lastLayerAlpha = 0;
    assertEquals("no-match", QsContentPlacement.refreshAlpha(header, fragment));
    assertEquals(0, box.refreshes + header.parent.refreshes);
  }

  @Test public void detachedAndReplacedFragmentsAreSkipped() throws Throwable {
    assertEquals("no-match", QsContentPlacement.refreshAlpha(header, new Fragment()));
    box.valid = false;
    assertEquals("no-match", QsContentPlacement.refreshAlpha(header, fragment));
    assertEquals(0, box.refreshes);
  }
}
