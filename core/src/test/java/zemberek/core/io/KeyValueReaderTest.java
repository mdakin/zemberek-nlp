package zemberek.core.io;

import com.google.common.io.Resources;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.Assert;
import org.junit.Test;

public class KeyValueReaderTest {

  URL key_value_colon_separator = Resources.getResource("io/key-value-colon-separator.txt");

  @Test
  public void testReader() throws IOException {
    Map<String, String> map = new KeyValueReader(":")
        .loadFromFile(new File(key_value_colon_separator.getFile()));
    Assert.assertEquals(4, map.size());
    Assert.assertTrue(TestUtil.containsAllKeys(map, "1", "2", "3", "4"));
    Assert.assertTrue(TestUtil.containsAllValues(map, "bir", "iki", "uc", "dort"));

    Assert.assertEquals(
        map, new KeyValueReader(":").loadFromResource("io/key-value-colon-separator.txt"));
    Assert.assertEquals(
        map, new KeyValueReader(":").loadFromResource("/io/key-value-colon-separator.txt"));
  }

  @Test
  public void handlesEmptyAndNullIgnorePrefix() throws IOException {
    String data = "#k1 : v1\nk2 : v2\n\n";
    Map<String, String> emptyPrefix = new KeyValueReader(":", "")
        .loadFromStream(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)));
    Assert.assertEquals(Map.of("#k1", "v1", "k2", "v2"), emptyPrefix);

    Map<String, String> nullPrefix = new KeyValueReader(":", null)
        .loadFromStream(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)));
    Assert.assertEquals(Map.of("#k1", "v1", "k2", "v2"), nullPrefix);
  }

  @Test
  public void supportsCustomEncodingAndRejectsMissingSeparator() throws IOException {
    Charset latin5 = Charset.forName("ISO-8859-9");
    byte[] bytes = "şehir=İstanbul\n".getBytes(latin5);
    Map<String, String> map = new KeyValueReader("=")
        .loadFromStream(new ByteArrayInputStream(bytes), "ISO-8859-9");
    Assert.assertEquals(Map.of("şehir", "İstanbul"), map);

    Assert.assertThrows(
        IllegalArgumentException.class,
        () -> new KeyValueReader(":").loadFromStream(
            new ByteArrayInputStream("no-separator\n".getBytes(StandardCharsets.UTF_8))));
  }
}
