package dev.oos.nativepanels;

import java.util.concurrent.atomic.AtomicInteger;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Keep Activity tests offline while exercising the real background check and dialog lifecycle. */
@Implements(value = GitHubUpdates.class, isInAndroidSdk = false)
public class ShadowGitHubUpdates {
  static final AtomicInteger calls = new AtomicInteger();
  static volatile GitHubUpdates.Result response = new GitHubUpdates.Result(GitHubUpdates.Status.CURRENT, null);

  @Implementation protected static GitHubUpdates.Result check(String installedName) {
    calls.incrementAndGet();
    return response;
  }

  static void reset() {
    calls.set(0);
    response = new GitHubUpdates.Result(GitHubUpdates.Status.CURRENT, null);
  }
}
