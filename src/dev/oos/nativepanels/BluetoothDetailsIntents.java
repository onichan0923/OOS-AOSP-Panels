package dev.oos.nativepanels;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;

/** Device-specific navigation contracts verified in the supplied Settings and Wireless Settings APKs. */
final class BluetoothDetailsIntents {
  static final String SETTINGS = "com.android.settings";
  static final String WIRELESS = "com.oplus.wirelesssettings";
  static final String ACTION = "com.android.settings.BLUETOOTH_DEVICE_DETAIL_SETTINGS";
  static final String ACTIVITY = "com.android.settings.Settings$BluetoothDeviceDetailActivity";
  static final String PROFILE_FRAGMENT = "com.oplus.wirelesssettings.bluetooth.B";
  static final String SUB_SETTINGS = "com.oplus.wirelesssettings.SubSettingsExt";
  static final String FRAGMENT = ":settings:show_fragment";
  static final String ARGUMENTS = ":settings:show_fragment_args";
  static final String ADDRESS = "device_address";

  static boolean isNativeDetails(Intent original) {
    if (original == null || !ACTION.equals(original.getAction())) return false;
    ComponentName component = original.getComponent();
    return (original.getPackage() == null || SETTINGS.equals(original.getPackage()))
        && (component == null || new ComponentName(SETTINGS, ACTIVITY).equals(component));
  }

  static String selectedNativeAddress(Intent original) {
    if (!isNativeDetails(original)) return null;
    try {
      Bundle arguments = original.getBundleExtra(ARGUMENTS);
      String address = arguments == null ? null : arguments.getString(ADDRESS);
      return BluetoothAdapter.checkBluetoothAddress(address) ? address : null;
    } catch (RuntimeException malformed) {
      return null;
    }
  }

  // Keep the known fragment as a fast path. If R8 renamed it, the handler
  // for the OEM device-profiles action can identify its own destination.
  private static boolean profile(Context context, String name) {
    if (PROFILE_FRAGMENT.equals(name)) return true;
    if (context == null || name == null || !name.startsWith(WIRELESS + ".bluetooth.")) return false;
    Intent profiles = new Intent(BluetoothSettingsNavigation.PROFILES).setPackage(WIRELESS);
    ResolveInfo result = context.getPackageManager().resolveActivity(profiles,
        PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_META_DATA);
    ActivityInfo activity = result == null ? null : result.activityInfo;
    if (activity == null || !WIRELESS.equals(activity.packageName) || !activity.enabled) return false;
    Bundle metadata = activity.metaData;
    if (metadata != null && metadata.containsKey("com.android.settings.FRAGMENT_CLASS"))
      return name.equals(metadata.getString("com.android.settings.FRAGMENT_CLASS"));
    // A renamed class alone is not evidence. Recognise an actual Settings
    // details implementation, never any fragment carrying a device extra.
    try {
      for (Class<?> type = Class.forName(name, false, context.getClassLoader());
           type != null; type = type.getSuperclass()) {
        if (type.getName().equals("com.android.settings.bluetooth.BluetoothDeviceDetailsFragment")
            || type.getName().equals("com.android.settings.bluetooth.DeviceProfilesSettings")) return true;
      }
    } catch (ClassNotFoundException | LinkageError unavailable) { return false; }
    return false;
  }

  private static boolean isWirelessDetails(Context context, Intent original) {
    if (original == null) return false;
    ComponentName component = original.getComponent();
    if (!new ComponentName(WIRELESS, SUB_SETTINGS).equals(component)) return false;
    if (original.getPackage() != null && !WIRELESS.equals(original.getPackage())) return false;
    try {
      // Keep profile-specific links such as absolute volume on their original page.
      return !original.hasExtra(":settings:fragment_args_key") && !original.hasExtra("highlight_args_key")
          && profile(context, original.getStringExtra(FRAGMENT));
    } catch (RuntimeException malformed) {
      return false;
    }
  }

  static Intent fromNative(Context context, Intent original, boolean enabled) {
    return enabled ? target(context, original, selectedNativeAddress(original)) : original;
  }

  static Intent fromWireless(Context context, Intent original, boolean enabled) {
    return fromWireless(context, original, () -> enabled);
  }

  static Intent fromWireless(Context context, Intent original, java.util.function.BooleanSupplier enabled) {
    if (!isWirelessDetails(context, original) || !enabled.getAsBoolean()) return original;
    try {
      Bundle arguments = original.getBundleExtra(ARGUMENTS);
      Object selected = arguments == null ? null : arguments.get("device");
      if (!(selected instanceof BluetoothDevice device)) return original;
      return target(context, original, device.getAddress());
    } catch (RuntimeException malformed) {
      return original;
    }
  }

  private static Intent target(Context context, Intent original, String address) {
    if (context == null || !BluetoothAdapter.checkBluetoothAddress(address)) return original;
    Bundle arguments = new Bundle();
    arguments.putString(ADDRESS, address);
    // The OEM fragment name, title resource IDs and BluetoothDevice parcelable belong
    // to Wireless Settings. Do not pass them to the native Settings activity.
    Intent target;
    if (isNativeDetails(original)) {
      // SystemUI already supplied native arguments, metrics and transition extras.
      target = new Intent(original).setClassName(SETTINGS, ACTIVITY);
    } else {
      target = new Intent(ACTION).setClassName(SETTINGS, ACTIVITY)
          .setFlags(original.getFlags()).putExtra(ARGUMENTS, arguments);
      target.setSourceBounds(original.getSourceBounds());
    }
    try {
      // Intent.resolveActivity returns an explicit component without asking whether
      // it exists. Ask PackageManager so absent/disabled native pages keep OOS routing.
      ResolveInfo resolved = context.getPackageManager().resolveActivity(target, PackageManager.MATCH_DEFAULT_ONLY);
      ActivityInfo activity = resolved == null ? null : resolved.activityInfo;
      boolean available = activity != null && activity.enabled && activity.exported
          && activity.applicationInfo != null && activity.applicationInfo.enabled
          && SETTINGS.equals(activity.packageName) && ACTIVITY.equals(activity.name);
      return available ? target : original;
    } catch (RuntimeException unavailable) {
      return original;
    }
  }

  private BluetoothDetailsIntents() {}
}
