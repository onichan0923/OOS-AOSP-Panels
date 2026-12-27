package dev.oos.nativepanels;
import static dev.oos.nativepanels.TestDisplay.*;
import android.graphics.RectF;
import android.view.View;
import android.widget.*;
public class TestBattery {
 public static class Meter extends LinearLayout {
  public Meter getBatteryIcon(){return this;}
  public int color(){return 0xff142029;}
  public float offset(){return 0f;}
 }
 public static void main(String[] args)throws Exception {
  HomeStatusBattery h=TestGesture.alloc(HomeStatusBattery.class);Meter original=new Meter();h.context=original.context;View icon=new View(),old=new View(),rendered=new View(),percentage=new View();
  Space spacer=new Space();original.list.add(old);original.list.add(icon);original.list.add(percentage);
  set(h,"original",original);set(h,"icon",icon);set(h,"oldStyle",old);set(h,"attributionSpace",spacer);set(h,"lastForeground",original.color());
  set(h,"currentIcon",Meter.class.getMethod("getBatteryIcon"));set(h,"tintColor",Meter.class.getMethod("color"));set(h,"contentOffset",Meter.class.getMethod("offset"));
  set(h,"bounds",new RectF());set(h,"chargingIndicator",new HomeStatusBattery.ChargingIndicator(null));BatteryFrameSize frameSize=new BatteryFrameSize(24f,13f,1.5f);set(h,"frameSize",frameSize);
  ShadeBattery bat=TestGesture.alloc(ShadeBattery.class);set(bat,"view",rendered);set(h,"battery",bat);
  // TestGesture.alloc bypasses the constructor, including the status signal measurement.
  StatusIconSize signal = new StatusIconSize(0, 0, 0);
  set(h, "signal", signal);
  for (int height : new int[]{26, 39}) for (int pixels : new int[]{0, 26, 39}) for (int rtl : new int[]{0, 1}) {
   set(signal, "pixels", pixels);
   int target = pixels == 0 ? height : pixels;
   h.rtl = rtl;
   icon.w = frameSize.normalWidth(target);
   icon.h = target;
   rendered.h = height;
   int normal = frameSize.normalWidth(height);
   rendered.w = normal;
   float scale = (float)target / height;
   expect(h.onPreDraw() && original.list.size() == 3, "neutral layout");
   expect(rendered.sx == scale && rendered.sy == scale, "match the measured signal or native height");
   float position = rendered.tx;
   rendered.w += 9;
   // The renderer rounds the full canvas at each endpoint, not the delta.
   int extra = Math.round(rendered.w * scale) - Math.round(normal * scale);
   expect(!h.onPreDraw(), "remeasure after plug");
   expect(rendered.sx == scale && rendered.sy == scale, "same painted body height");
   expect(Math.abs(rendered.tx + (rtl == 0 ? 0 : extra) - position) < .001f, "same body anchor");
   expect(original.list.get(2) == spacer && original.list.get(3) == percentage, "bolt space before percentage");
   expect(spacer.params.width == extra && h.onPreDraw(), "charging layout settles");
   rendered.w = normal;
   expect(!h.onPreDraw() && h.onPreDraw() && original.list.size() == 3, "unplug releases bolt width");
   expect(rendered.tx == position, "unplug restores the neutral anchor");
  }
  System.out.println("PASS: native and signal-relative battery sizes, charging width and anchoring in LTR and RTL.");
 }
}
