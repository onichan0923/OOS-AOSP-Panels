package android.graphics;

public class RectF {
  public float left, top, right, bottom;

  public void set(float l, float t, float r, float b) {
    left = l;
    top = t;
    right = r;
    bottom = b;
  }
  public void offset(float x, float y) {
    left += x;
    top += y;
    right += x;
    bottom += y;
  }
  public boolean isEmpty() { return left >= right || top >= bottom; }
  public float width() { return right - left; }
  public float height() { return bottom - top; }
  public float centerX() { return (left + right) / 2; }
  public float centerY() { return (top + bottom) / 2; }
}
