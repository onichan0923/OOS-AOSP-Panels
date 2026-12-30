package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.os.Bundle;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class DiagnosticReportTest {
  @Test public void failureSnapshotKeepsNewestWholeEventsAndEscapedText() throws Exception {
    Context app = RuntimeEnvironment.getApplication();
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.selectCombinedQs();
      host.runtime.combinedQs.error = "x".repeat(10000);
      for (int i = 0; i < 50; i++)
        host.runtime.note(R.string.ime_problem, "event-" + i + " " + "y".repeat(2100));
      String message = "100% \"test\"\n日本語\\path";
      host.runtime.note(R.string.ime_problem, message);
      String payload = host.runtime.status();
      assertTrue(payload.length() > 24000);
      assertTrue(payload.length() <= DiagnosticSnapshot.MAX_CHARS);
      DiagnosticSnapshot.remember(app, payload);
      String saved = DiagnosticSnapshot.read(app).text();
      assertEquals(payload, saved);
      String report = DiagnosticReport.render(app, saved);
      String last = app.getString(R.string.ime_problem, message);
      assertTrue(report.contains(app.getString(R.string.last_result, last)));
      assertFalse(report.contains("event-0 "));
      assertTrue(report.contains("event-49 "));
      assertTrue(report.indexOf("event-49 ") < report.lastIndexOf(last));
      assertTrue(report.contains("QS layout:"));
      assertTrue(report.contains(app.getString(R.string.combined_selected)));
      assertFalse(report.contains(app.getString(R.string.ime_status, app.getString(R.string.unreadable))));
    }
  }

  @Test public void hapticsSourceUsesTheReadersLanguageWithoutRewritingOtherFields() throws Exception {
    Context app = RuntimeEnvironment.getApplication();
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.selectCombinedQs();
      String prefix = DiagnosticSnapshot.PREFIX;
      var data = new org.json.JSONObject(host.runtime.status().substring(prefix.length()));
      data.put("layout", "QS layout: haptics=AOSP sliderHaptics=bound");
      String payload = prefix + data;
      for (String tag : new String[] {"zh-CN", "zh-SG", "zh-Hans-TW", "zh-TW", "zh-Hant-CN", "ja", "en"}) {
        Context ctx = PanelLanguages.withLocales(app, android.os.LocaleList.forLanguageTags(tag));
        boolean simplified = tag.equals("zh-CN") || tag.equals("zh-SG") || tag.equals("zh-Hans-TW");
        String expected = simplified ? "原生" : "AOSP";
        String report = DiagnosticReport.render(ctx, payload);
        assertTrue(tag, report.contains(" haptics=" + expected + " sliderHaptics=bound"));
        if (simplified) assertFalse(report, report.contains("AOSP"));
      }
      data.put("layout", "QS layout: haptics=OPlus sliderHaptics=COUI");
      Context cn = PanelLanguages.withLocales(app, android.os.LocaleList.forLanguageTags("zh-Hans"));
      assertTrue(DiagnosticReport.render(cn, prefix + data).contains(" haptics=OPlus sliderHaptics=COUI"));
    }
  }

  @Test public void preUpgradeAndBrokenRecordsCanBeOpened() {
    Context app = RuntimeEnvironment.getApplication();
    String old = "SystemUI: connected\nQS touch: parentPass=1";
    assertEquals(old, DiagnosticReport.render(app, old));
    String broken = DiagnosticSnapshot.PREFIX + "{\"events\":[";
    assertTrue(DiagnosticReport.render(app, broken).contains(app.getString(R.string.unreadable)));
  }

  @Test public void aFailedCapturePreservesTheAppliedSettingsAndUsesTheReadersLanguage() {
    Context app = RuntimeEnvironment.getApplication();
    Bundle state = new Bundle();
    state.putBoolean("ready", true);
    RuntimeReply reply = RuntimeReply.withReport(1, state, () -> { throw new IllegalStateException(); });
    assertEquals(1, reply.code());
    assertSame(state, reply.values());
    String report = DiagnosticReport.render(app, reply.report());
    assertTrue(report.contains(app.getString(R.string.unreadable)));
    assertTrue(report.contains("IllegalStateException"));
  }
}
