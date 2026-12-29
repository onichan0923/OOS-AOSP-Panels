package dev.oos.nativepanels;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

/** Exposes one read-only switch and a bounded diagnostic sink to the system controller. */
public final class PermissionDialogSettingsProvider extends ContentProvider {
  @Override public boolean onCreate() { return true; }

  static boolean allowedCaller(Context context, int uid) {
    if (uid == context.getApplicationInfo().uid) return true;
    PackageManager packages = context.getPackageManager();
    String[] names = packages.getPackagesForUid(uid);
    if (names == null) return false;
    for (String name : names) {
      if (PermissionControllerHost.forPackage(name) == null) continue;
      try {
        ApplicationInfo application = packages.getApplicationInfo(name, 0);
        if (application.uid == uid && PermissionControllerHost.systemApp(application)) return true;
      } catch (PackageManager.NameNotFoundException missing) {
        // An uninstall or user switch may race the UID lookup.
      }
    }
    return false;
  }

  @Override public Bundle call(String method, String arg, Bundle extras) {
    if (!allowedCaller(getContext(), Binder.getCallingUid()))
      throw new SecurityException("Only the system permission controller may use this provider");
    if (PermissionDialogSettings.QUERY.equals(method)) {
      Bundle result = new Bundle();
      result.putBoolean(PermissionDialogSettings.QUERY,
          CombinedQsSettings.enabled(getContext(), CombinedQsSettings.PERMISSION_DIALOG));
      return result;
    }
    if (PermissionDialogSettings.REPORT.equals(method)) {
      if (extras != null) PermissionDialogSettings.remember(getContext(), extras.getString("report"));
      return Bundle.EMPTY;
    }
    throw new IllegalArgumentException("Unknown permission dialog settings method");
  }

  @Override public String getType(Uri uri) { return null; }
  @Override public Cursor query(Uri uri, String[] projection, String selection,
      String[] args, String sortOrder) { throw new UnsupportedOperationException(); }
  @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
  @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
    throw new UnsupportedOperationException();
  }
  @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException(); }
}
