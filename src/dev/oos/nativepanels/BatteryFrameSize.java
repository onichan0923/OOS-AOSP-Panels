package dev.oos.nativepanels;

/** Geometry of the neutral SystemUI battery, including its cap. */
record BatteryFrameSize(float bodyWidth, float bodyHeight, float capWidth) {
  // Visible height of MYFC's 16dp Wi-Fi vector without its transparent rows.
  // Let Compose convert dp to pixels using the density of the current display.
  static final float HEIGHT_DP = 11.5f;
  // Preserve the 14:13 ratio of the estimate to the AOSP icon.
  static final float LABEL_DP = HEIGHT_DP * 14f / 13f;

  static BatteryFrameSize read(PanelRuntime r) throws ReflectiveOperationException {
    Object frame = r.type("com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryFrame").getField("INSTANCE").get(null);
    Object body = Reflect.method(frame.getClass(), "getBodyPathSpec").invoke(frame);
    Object cap = Reflect.method(frame.getClass(), "getCapPathSpec").invoke(frame);
    float bodyWidth = body.getClass().getField("viewportWidth").getFloat(body);
    float bodyHeight = body.getClass().getField("viewportHeight").getFloat(body);
    float capWidth = cap.getClass().getField("viewportWidth").getFloat(cap);
    return new BatteryFrameSize(bodyWidth, bodyHeight, capWidth);
  }

  // BatteryMeasurePolicy uses the same frame in both states. Only its trailing
  // child changes from a cap to an attribution, so fit against the neutral width.
  int normalWidth(int height) {
    if (height <= 0 || bodyHeight <= 0f) return 0;
    float unit = height / bodyHeight;
    return Math.round(bodyWidth * unit) + Math.round(capWidth * unit) + Math.round(unit);
  }
}
