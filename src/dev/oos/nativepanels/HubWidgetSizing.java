package dev.oos.nativepanels;

import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.util.SizeF;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/** Keep SystemUI's grid, ordering and resize handles. Only choose the initial span
 * of a new widget, using the dimensions of the actual grid rather than launcher cells. */
final class HubWidgetSizing {
  private static final String BASE = LockscreenWidgets.BASE;
  private volatile Grid grid;
  private volatile int lastSpan;
  private volatile SizeF lastSize;

  record Grid(int rows, float cellHeight, float spacing) {
    int initialSpan(AppWidgetProviderInfo info, float density) {
      if (rows <= 1 || !Float.isFinite(cellHeight) || cellHeight <= 0 || !Float.isFinite(spacing)
          || spacing < 0 || !(density > 0) || info == null || info.minHeight <= 0) return 1;
      int height = Math.round(cellHeight * density);
      int gap = Math.round(spacing * density);
      if (height <= 0) return 1;
      // As in WidgetSizeInfo.minConfigSpan, include the gaps between occupied rows.
      int span = (int)Math.ceil((info.minHeight + (double)gap) / (height + (double)gap));
      if (info.maxResizeHeight > 0 && (info.resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0) {
        int limit = Math.max(info.minHeight, info.maxResizeHeight);
        int min = Math.min(info.minHeight, info.minResizeHeight);
        int lower = (int)Math.ceil((min + (double)gap) / (height + (double)gap));
        int upper = (int)Math.floor((limit + (double)gap) / (height + (double)gap));
        span = Math.min(span, Math.max(lower, upper));
      }
      return Math.max(1, Math.min(rows, span));
    }
  }

  String report() {
    Grid current = grid;
    return "rows=" + (current == null ? 0 : current.rows) + " added=" + lastSpan + " sizeDp=" + lastSize;
  }

  void install(PanelRuntime runtime, Context context) throws ReflectiveOperationException {
    Class<?> sizes = runtime.type(BASE + "ui.compose.SizeInfo");
    Field cell = Reflect.field(sizes, "cellSize"), count = Reflect.field(sizes, "gridSize");
    Field gap = Reflect.field(sizes, "verticalArrangement");
    Constructor<?> constructor = sizes.getDeclaredConstructor(long.class, float.class, long.class,
        runtime.type("androidx.compose.foundation.layout.PaddingValues"), float.class);
    Class<?> id = runtime.type(BASE + "data.model.CommunalWidgetId");
    Field value = Reflect.field(id, "value");
    Class<?> fixed = runtime.type(BASE + "shared.model.SpanValue$Fixed");
    Field legacy = Reflect.field(fixed, "value");
    Class<?> responsive = runtime.type(BASE + "shared.model.SpanValue$Responsive");
    // R8 eliminates the constructor of this single-int Kotlin value class on OOS.
    Field span = Reflect.field(responsive, "value");
    if (responsive.getSuperclass() != Object.class || span.getType() != int.class) return;
    for (Field f : responsive.getDeclaredFields())
      if (!Modifier.isStatic(f.getModifiers()) && !f.equals(span)) return;
    var allocator = runtime.module.getInvoker(Object.class.getDeclaredConstructor())
        .setType(XposedInterface.Invoker.Type.ORIGIN);
    Class<?> dao = runtime.type(BASE + "data.db.CommunalWidgetDao_Impl");
    Class<?> spanType = runtime.type(BASE + "shared.model.SpanValue");
    Method add = null;
    for (Method m : dao.getDeclaredMethods()) {
      if (m.getName().startsWith("addWidget-") && m.getReturnType() == long.class
          && java.util.Arrays.equals(m.getParameterTypes(),
              new Class<?>[]{id, ComponentName.class, Integer.class, int.class, spanType})) add = m;
    }
    if (add == null || !spanType.isAssignableFrom(responsive)) return;
    runtime.module.hook(constructor).setId("native-panels:hub-grid")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Object result = chain.proceed();
          Object info = chain.getThisObject();
          // The low halves of Compose IntSize and DpSize contain their heights.
          grid = new Grid((int)count.getLong(info), Float.intBitsToFloat((int)cell.getLong(info)),
              gap.getFloat(info));
          return result;
        });
    // The editor uses the ComponentName overload. Leave restoration (String overload),
    // existing responsive spans and all manual resize writes alone.
    runtime.module.hook(add).setId("native-panels:hub-initial-span")
        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
          Grid current = grid;
          Object original = chain.getArg(4);
          if (current == null || !fixed.isInstance(original) || legacy.getInt(original) != 3
              || chain.getArg(0) == null) return chain.proceed();
          int widgetId = value.getInt(chain.getArg(0));
          if (widgetId <= 0) return chain.proceed();
          AppWidgetProviderInfo info = AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId);
          if (info == null || !chain.getArg(1).equals(info.provider)) return chain.proceed();
          int rows = current.initialSpan(info, context.getResources().getDisplayMetrics().density);
          lastSpan = rows;
          if (rows == 1) return chain.proceed();
          Object[] args = chain.getArgs().toArray();
          args[4] = allocator.newInstanceSpecial(responsive);
          span.setInt(args[4], rows);
          return chain.proceed(args);
        });
  }

  // C17 calls the legacy min/max API with ignorePadding=true. It clears OPTION_APPWIDGET_SIZES,
  // which responsive providers use to pick their layouts. Keep the same content area and
  // dispatch on SystemUI's existing background coroutine, including the very first update.
  void installOptions(PanelRuntime runtime) throws ReflectiveOperationException {
    Class<?> update = runtime.type(BASE + "ui.viewmodel.CommunalAppWidgetViewModel$handleUpdateSize$2");
    Field host = Reflect.field(update, "$view"), size = Reflect.field(update, "$size");
    Field label = Reflect.field(update, "label");
    Object unit = runtime.type("kotlin.Unit").getField("INSTANCE").get(null);
    runtime.module.hook(Reflect.method(update, "invokeSuspend", Object.class))
        .setId("native-panels:hub-size-options").setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
        .intercept(chain -> {
          Object work = chain.getThisObject();
          if (chain.getArg(0) != unit || label.getInt(work) != 0
              || !(host.get(work) instanceof AppWidgetHostView view) || view.getAppWidgetId() <= 0
              || !(size.get(work) instanceof SizeF dp) || dp.getWidth() <= 0 || dp.getHeight() <= 0)
            return chain.proceed();
          AppWidgetProviderInfo info = view.getAppWidgetInfo();
          if (info == null || info.provider == null) return chain.proceed();
          Rect padding = AppWidgetHostView.getDefaultPaddingForWidget(view.getContext(), info.provider, null);
          float density = view.getResources().getDisplayMetrics().density;
          SizeF outer = new SizeF(dp.getWidth() + (padding.left + padding.right) / density,
              dp.getHeight() + (padding.top + padding.bottom) / density);
          view.updateAppWidgetSize(new Bundle(), List.of(outer));
          lastSize = dp;
          return unit;
        });
  }
}
