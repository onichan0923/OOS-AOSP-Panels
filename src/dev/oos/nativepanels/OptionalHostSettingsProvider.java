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

/** A dedicated read-only switch for a single optional system app. */
abstract class OptionalHostSettingsProvider extends ContentProvider {
  private final String host, key;

  OptionalHostSettingsProvider(String host, String key) {
    this.host = host;
    this.key = key;
  }

  @Override public boolean onCreate() { return true; }

  private static boolean allowedCaller(Context context, int uid, String host) {
    if (context.getApplicationInfo().uid == uid) return true;
    try {
      ApplicationInfo app = context.getPackageManager().getApplicationInfo(host, 0);
      return app.uid == uid && (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    } catch (PackageManager.NameNotFoundException unavailable) {
      return false;
    }
  }

  @Override public Bundle call(String method, String arg, Bundle extras) {
    if (!allowedCaller(getContext(), Binder.getCallingUid(), host)) throw new SecurityException("System package required");
    if (!key.equals(method)) throw new IllegalArgumentException("Unknown app setting");
    Bundle result = new Bundle();
    result.putBoolean(method, CombinedQsSettings.enabled(getContext(), method));
    return result;
  }

  @Override public String getType(Uri uri) { return null; }
  @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
    throw new UnsupportedOperationException();
  }
  @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
  @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
  @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
