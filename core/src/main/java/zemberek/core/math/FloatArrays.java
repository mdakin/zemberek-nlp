package zemberek.core.math;

import com.google.common.base.Splitter;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

/**
 * Minimal primitive {@code float[]} / {@code float[][]} utilities used across Zemberek modules.
 */
public final class FloatArrays {

  public static final float[] ZERO_LENGTH_ARRAY = new float[0];

  private FloatArrays() {}

  public static float max(float... input) {
    validateArray(input);
    float max = input[0];
    for (int i = 1; i < input.length; i++) {
      if (input[i] > max) {
        max = input[i];
      }
    }
    return max;
  }

  public static void addToFirst(float[] first, float[] second) {
    Objects.requireNonNull(first, "first array is null!");
    Objects.requireNonNull(second, "second array is null!");
    if (first.length != second.length) {
      throw new IllegalArgumentException(
          "Array sizes must be equal. But, first:" + first.length + ", and second:" + second.length);
    }
    for (int i = 0; i < first.length; i++) {
      first[i] += second[i];
    }
  }

  public static void scaleInPlace(float[] data, float factor) {
    validateArray(data);
    for (int i = 0; i < data.length; i++) {
      data[i] *= factor;
    }
  }

  public static float[] fromString(String str, String delimiter) {
    List<String> tokens =
        Splitter.on(delimiter).trimResults().omitEmptyStrings().splitToList(str);
    float[] result = new float[tokens.size()];
    for (int i = 0; i < result.length; i++) {
      result[i] = Float.parseFloat(tokens.get(i));
    }
    return result;
  }

  public static void serializeRaw(DataOutputStream dos, float[] data) throws IOException {
    for (float v : data) {
      dos.writeFloat(v);
    }
  }

  public static float[] deserializeRaw(DataInputStream dis, int amount) throws IOException {
    float[] result = new float[amount];
    for (int i = 0; i < amount; i++) {
      result[i] = dis.readFloat();
    }
    return result;
  }

  public static float[][] clone2D(float[][] matrix) {
    float[][] copy = new float[matrix.length][];
    for (int i = 0; i < copy.length; i++) {
      copy[i] = matrix[i].clone();
    }
    return copy;
  }

  public static float[] to1D(float[][] matrix) {
    if (matrix.length == 0) {
      return ZERO_LENGTH_ARRAY;
    }
    int dimension = matrix[0].length;
    if (dimension == 0) {
      return ZERO_LENGTH_ARRAY;
    }
    float[] result = new float[Math.multiplyExact(matrix.length, dimension)];
    for (int i = 0; i < matrix.length; i++) {
      float[] row = matrix[i];
      if (row.length != dimension) {
        throw new IllegalStateException("Unexpected array size.");
      }
      System.arraycopy(row, 0, result, i * dimension, dimension);
    }
    return result;
  }

  private static void validateArray(float[] input) {
    if (input == null) {
      throw new IllegalArgumentException("array is null!");
    }
    if (input.length == 0) {
      throw new IllegalArgumentException("array is empty!");
    }
  }
}
