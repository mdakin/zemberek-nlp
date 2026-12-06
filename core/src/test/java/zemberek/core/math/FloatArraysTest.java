package zemberek.core.math;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import org.junit.Test;

public class FloatArraysTest {

  private static final float DELTA = 1e-6f;

  @Test
  public void maxFindsLargestAndValidatesInput() {
    assertEquals(3.5f, FloatArrays.max(-1f, 3.5f, 2f), DELTA);
    assertEquals(-2f, FloatArrays.max(-5f, -2f, -9f), DELTA);
    assertThrows(IllegalArgumentException.class, () -> FloatArrays.max((float[]) null));
    assertThrows(IllegalArgumentException.class, FloatArrays::max);
  }

  @Test
  public void addToFirstMutatesAndValidates() {
    float[] a = {1f, 2f, -3f};
    float[] b = {4f, -2f, 5f};
    FloatArrays.addToFirst(a, b);
    assertArrayEquals(new float[] {5f, 0f, 2f}, a, DELTA);
    assertThrows(NullPointerException.class, () -> FloatArrays.addToFirst(null, b));
    assertThrows(NullPointerException.class, () -> FloatArrays.addToFirst(a, null));
    assertThrows(
        IllegalArgumentException.class, () -> FloatArrays.addToFirst(a, new float[] {1f}));
  }

  @Test
  public void scaleInPlaceMutatesAndValidates() {
    float[] a = {1.5f, -2f, 0f};
    FloatArrays.scaleInPlace(a, 2f);
    assertArrayEquals(new float[] {3f, -4f, 0f}, a, DELTA);
    assertThrows(IllegalArgumentException.class, () -> FloatArrays.scaleInPlace(null, 2f));
    assertThrows(
        IllegalArgumentException.class, () -> FloatArrays.scaleInPlace(new float[0], 2f));
  }

  @Test
  public void fromStringParsesTrimmedTokens() {
    assertArrayEquals(
        new float[] {1.5f, -2.25f, 3f}, FloatArrays.fromString("  1.5  -2.25  3 ", " "), DELTA);
    assertEquals(0, FloatArrays.fromString("   ", " ").length);
  }

  @Test
  public void serializeAndDeserializeRawRoundTrip() throws IOException {
    float[] data = {0f, -1.25f, 3.5f, Float.MAX_VALUE};
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (DataOutputStream dos = new DataOutputStream(baos)) {
      FloatArrays.serializeRaw(dos, data);
    }
    try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))) {
      assertArrayEquals(data, FloatArrays.deserializeRaw(dis, data.length), 0f);
    }
  }

  @Test
  public void clone2DAndTo1D() {
    float[][] m = {{1f, 2f}, {3f, 4f}};
    float[][] copy = FloatArrays.clone2D(m);
    assertNotSame(m, copy);
    assertNotSame(m[0], copy[0]);
    copy[0][0] = 99f;
    assertEquals(1f, m[0][0], 0f);

    assertArrayEquals(new float[] {1f, 2f, 3f, 4f}, FloatArrays.to1D(m), 0f);
    assertEquals(0, FloatArrays.to1D(new float[0][]).length);
    assertEquals(0, FloatArrays.to1D(new float[2][0]).length);
    assertThrows(
        IllegalStateException.class, () -> FloatArrays.to1D(new float[][] {{1f, 2f}, {3f}}));
  }
}
