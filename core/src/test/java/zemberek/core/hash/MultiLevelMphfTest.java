package zemberek.core.hash;

import com.google.common.base.Stopwatch;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.Assert;
import org.junit.Test;
import zemberek.core.io.TestUtil;

public class MultiLevelMphfTest {

  @Test
  public void intKeys() throws IOException {
    int[] limits = {1, 2, 10, 100, 1000, 50000, 100000};
    int arraySize = 5;
    for (int limit : limits) {
      System.out.println("Key amount: " + limit);
      final int[][] arr = new int[limit][arraySize];
      for (int i = 0; i < limit; i++) {
        for (int j = 0; j < arraySize; j++) {
          arr[i][j] = i;
        }
      }
      generateAndTest(new IntArrayKeyProvider(arr));
    }
  }

  @Test
  public void stringKeys() throws IOException {
    int[] limits = {1, 2, 10, 100, 1000, 50000, 100000};
    int strSize = 5;
    for (int limit : limits) {
      System.out.println("Key amount: " + limit);
      Stopwatch sw = Stopwatch.createStarted();
      StringHashKeyProvider provider = new StringHashKeyProvider(
          TestUtil.uniqueStrings(limit, strSize));
      System.out.println("Generation:" + sw.elapsed(TimeUnit.MILLISECONDS));
      generateAndTest(provider);
    }
  }

  private void generateAndTest(IntHashKeyProvider provider) {

    long start = System.currentTimeMillis();
    MultiLevelMphf fmph = MultiLevelMphf.generate(provider);
    System.out.println("Time to generate:" + (System.currentTimeMillis() - start));

    System.out.println("Bits per key:" + fmph.averageBitsPerKey());
    System.out.println("Hash levels:" + fmph.getLevelCount());
    start = System.currentTimeMillis();

    final int keyAmount = provider.keyAmount();
    int[] values = new int[keyAmount];
    for (int i = 0; i < keyAmount; i++) {
      values[i] = fmph.get(provider.getKey(i));
    }

    System.out.println("Time to query:" + (System.currentTimeMillis() - start));

    Set<Integer> results = new HashSet<>(keyAmount);
    for (int i = 0; i < keyAmount; i++) {
      Assert.assertTrue(i + ":" + values[i], results.add(values[i]));
    }
  }

  @Test
  public void stringRangeHashAndGetParity() {
    Set<String> keys = TestUtil.uniqueStrings(2000, 5);
    MultiLevelMphf mphf = MultiLevelMphf.generate(new StringHashKeyProvider(keys));
    Assert.assertTrue(mphf.getLevelCount() > 1);
    String prefix = "öçşığü-😀-", suffix = "-日本語";
    int[] seeds = {-1, 0, 7, 42, Integer.MAX_VALUE};
    for (String key : keys) {
      String wrapped = prefix + key + suffix;
      int start = prefix.length(), len = key.length();
      for (int seed : seeds) {
        Assert.assertEquals(MultiLevelMphf.hash(key, seed),
            MultiLevelMphf.hash(wrapped, start, len, seed));
      }
      int h = MultiLevelMphf.hash(wrapped, start, len, -1);
      Assert.assertEquals(mphf.get(key), mphf.get(wrapped, start, len, h));
    }
    String unicode = "İıöç😀日a";
    for (int s = 0; s <= unicode.length(); s++) {
      for (int l = 0; s + l <= unicode.length(); l++) {
        Assert.assertEquals(MultiLevelMphf.hash(unicode.substring(s, s + l), -1),
            MultiLevelMphf.hash(unicode, s, l, -1));
      }
    }
    for (int[] bad : new int[][]{{-1, 1}, {1, -1}, {2, 2}, {4, 0}, {Integer.MAX_VALUE, 1}}) {
      Assert.assertThrows(IndexOutOfBoundsException.class,
          () -> MultiLevelMphf.hash("abc", bad[0], bad[1], -1));
    }
  }
}
