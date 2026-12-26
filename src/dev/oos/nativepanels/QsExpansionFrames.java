package dev.oos.nativepanels;

/** Pre-draw intervals during an actual QQS-to-QS drag. No extra frame
 * callbacks while the shade is idle. Retain the last completed pull per case. */
final class QsExpansionFrames {
  private float previous = Float.NaN;
  private long last, elapsed, worst;
  private int intervals;
  private CombinedMedia.Scenes start;
  private String withMedia = "none", empty = "none";

  void reset() {
    previous = Float.NaN;
    last = 0;
    start = null;
  }

  void sample(float progress, CombinedMedia.Scenes scene, long nanos) {
    if (!(progress >= 0f && progress <= 1f)) { reset(); return; }
    if (progress <= .001f) {
      previous = progress;
      start = null;
      return;
    }
    if (progress == previous) return;
    if (previous <= .001f) {
      intervals = 0;
      elapsed = worst = 0;
      last = nanos;
      start = scene;
    } else if (start != null) {
      long delta = nanos - last;
      if (progress < previous || scene != start || delta <= 0 || delta > 250_000_000L) {
        reset();
        return;
      }
      last = nanos;
      elapsed += delta;
      worst = Math.max(worst, delta);
      intervals++;
    }
    previous = progress;
    if (progress < .999f || start == null) return;
    if (intervals >= 2) {
      String result = intervals + "/" + millis(elapsed / intervals) + "/" + millis(worst);
      if (start == CombinedMedia.Scenes.SHARED) withMedia = result;
      if (start == CombinedMedia.Scenes.EMPTY) empty = result;
    }
    reset();
  }

  private static String millis(long nanos) {
    long tenths = (nanos + 50_000L) / 100_000L;
    return tenths / 10 + "." + tenths % 10;
  }

  String report() {
    return "QS expand (intervals/avgMs/maxMs): withMedia=" + withMedia + " noMedia=" + empty;
  }
}
