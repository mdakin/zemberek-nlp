package zemberek.core.text;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

public class TextIO {

  public static String loadUtfAsString(Path filePath) throws IOException {
    return Files.readString(filePath, StandardCharsets.UTF_8);
  }

  /**
   * Loads lines from a UTF-8 encoded text file. Ignores empty lines.
   */
  public static List<String> loadLines(Path path) throws IOException {
    return loadLines(path, null);
  }

  public static long lineCount(Path p) throws IOException {
    try (BufferedReader br = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
      long count = 0;
      while (br.readLine() != null) {
        count++;
      }
      return count;
    }
  }

  public static List<String> loadLines(Path path, String ignorePrefix) throws IOException {
    try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
      return filterLines(lines, ignorePrefix);
    }
  }

  public static List<String> loadLinesFromCompressed(Path path) throws IOException {
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(path)), StandardCharsets.UTF_8))) {
      return filterLines(reader.lines(), null);
    }
  }

  public static long charCount(Path path, Charset charset) throws IOException {
    try (BufferedReader reader = Files.newBufferedReader(path, charset)) {
      char[] buf = new char[4096];
      long count = 0;
      int k;
      while ((k = reader.read(buf)) != -1) {
        count += k;
      }
      return count;
    }
  }

  public static List<String> loadLinesFromResource(String resourcePath) throws IOException {
    return loadLinesFromResource(resourcePath, null);
  }

  public static List<String> loadLinesFromCompressedResource(String resourcePath)
      throws IOException {
    String normalized = normalizeResourcePath(resourcePath);
    try (InputStream is = openResource(normalized);
        BufferedReader reader =
            new BufferedReader(
                new InputStreamReader(new GZIPInputStream(is), StandardCharsets.UTF_8))) {
      return filterLines(reader.lines(), null);
    }
  }

  public static List<String> loadLinesFromResource(String resourcePath, String ignorePrefix)
      throws IOException {
    String normalized = normalizeResourcePath(resourcePath);
    try (InputStream is = openResource(normalized);
        BufferedReader reader =
            new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
      return filterLines(reader.lines(), ignorePrefix);
    }
  }

  public static Path createTempFile(String content) throws IOException {
    return createTempFile(Collections.singletonList(content));
  }

  public static Path createTempFile(String... content) throws IOException {
    return createTempFile(Arrays.asList(content));
  }

  public static Path createTempFile(List<String> content) throws IOException {
    Path temp = Files.createTempFile("tmp", ".tmp");
    temp.toFile().deleteOnExit();
    Files.write(temp, content, StandardCharsets.UTF_8);
    return temp;
  }

  private static String normalizeResourcePath(String resourcePath) {
    return resourcePath.startsWith("/") ? resourcePath : "/" + resourcePath;
  }

  private static InputStream openResource(String normalizedPath) throws IOException {
    InputStream is = TextIO.class.getResourceAsStream(normalizedPath);
    if (is == null) {
      throw new IOException("Resource not found: " + normalizedPath);
    }
    return is;
  }

  private static List<String> filterLines(Stream<String> lines, String ignorePrefix) {
    boolean checkPrefix = ignorePrefix != null && !ignorePrefix.isEmpty();
    return lines
        .filter(s -> !s.isBlank() && (!checkPrefix || !s.trim().startsWith(ignorePrefix)))
        .collect(Collectors.toCollection(ArrayList::new));
  }
}
