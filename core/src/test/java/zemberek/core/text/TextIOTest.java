package zemberek.core.text;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.Assert;
import org.junit.Test;
import zemberek.core.io.IOUtil;

public class TextIOTest {

  @Test
  public void loadsCountsAndFiltersLines() throws IOException {
    Path dir = Files.createTempDirectory("zemberek-textio-test");
    try {
      Path empty = dir.resolve("empty.txt");
      Files.writeString(empty, "", StandardCharsets.UTF_8);
      Assert.assertEquals(0L, TextIO.lineCount(empty));
      Assert.assertEquals(0L, TextIO.charCount(empty, StandardCharsets.UTF_8));
      Assert.assertTrue(TextIO.loadLines(empty).isEmpty());

      Path file = dir.resolve("sample.txt");
      String content = "# comment\n  indented  \n\nmerhaba\n";
      Files.writeString(file, content, StandardCharsets.UTF_8);
      Assert.assertEquals(content, TextIO.loadUtfAsString(file));
      Assert.assertEquals(4L, TextIO.lineCount(file));
      Assert.assertEquals(content.length(), TextIO.charCount(file, StandardCharsets.UTF_8));
      Assert.assertEquals(List.of("# comment", "  indented  ", "merhaba"), TextIO.loadLines(file));
      Assert.assertEquals(List.of("  indented  ", "merhaba"), TextIO.loadLines(file, "#"));
      Assert.assertEquals(
          List.of("# comment", "  indented  ", "merhaba"), TextIO.loadLines(file, ""));

      Path gz = dir.resolve("sample.txt.gz");
      try (OutputStream os = new GZIPOutputStream(Files.newOutputStream(gz))) {
        os.write("bir\n\niki\n".getBytes(StandardCharsets.UTF_8));
      }
      Assert.assertEquals(List.of("bir", "iki"), TextIO.loadLinesFromCompressed(gz));
    } finally {
      IOUtil.deleteTempDir(dir);
    }
    Assert.assertFalse(Files.exists(dir));
  }

  @Test
  public void loadsResourcesWithOrWithoutLeadingSlash() throws IOException {
    List<String> noSlash = TextIO.loadLinesFromResource("io/key-value-colon-separator.txt", "#");
    List<String> withSlash = TextIO.loadLinesFromResource("/io/key-value-colon-separator.txt", "#");
    Assert.assertEquals(noSlash, withSlash);
    Assert.assertEquals(4, noSlash.size());
    Assert.assertThrows(
        IOException.class, () -> TextIO.loadLinesFromResource("io/does-not-exist.txt"));
    Assert.assertThrows(
        IOException.class, () -> TextIO.loadLinesFromCompressedResource("io/does-not-exist.gz"));
  }
}
