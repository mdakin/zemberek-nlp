package zemberek.core.io;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class KeyValueReader {

  private final String separator;
  private final String ignorePrefix;

  public KeyValueReader(String separator) {
    this(separator, "#");
  }

  public KeyValueReader(String separator, String ignorePrefix) {
    if (separator == null || separator.isEmpty()) {
      throw new IllegalArgumentException("Separator is null or empty!");
    }
    this.separator = separator;
    this.ignorePrefix = ignorePrefix;
  }

  public Map<String, String> loadFromPath(Path path) throws IOException {
    return loadFromPath(path, StandardCharsets.UTF_8);
  }

  public Map<String, String> loadFromPath(Path path, Charset charset) throws IOException {
    try (BufferedReader reader = Files.newBufferedReader(path, charset)) {
      return loadFromReader(reader);
    }
  }

  public Map<String, String> loadFromResource(String resource) throws IOException {
    String normalized = resource.startsWith("/") ? resource : "/" + resource;
    try (InputStream is = KeyValueReader.class.getResourceAsStream(normalized)) {
      if (is == null) {
        throw new IOException("Resource not found: " + normalized);
      }
      return loadFromStream(is);
    }
  }

  public Map<String, String> loadFromFile(File file) throws IOException {
    return loadFromPath(file.toPath(), StandardCharsets.UTF_8);
  }

  public Map<String, String> loadFromFile(File file, String encoding) throws IOException {
    return loadFromPath(file.toPath(), Charset.forName(encoding));
  }

  public Map<String, String> loadFromStream(InputStream is) throws IOException {
    return loadFromStream(is, StandardCharsets.UTF_8);
  }

  public Map<String, String> loadFromStream(InputStream is, String encoding) throws IOException {
    return loadFromStream(is, Charset.forName(encoding));
  }

  public Map<String, String> loadFromStream(InputStream is, Charset charset) throws IOException {
    if (is == null) {
      throw new IllegalArgumentException("Input stream cannot be null.");
    }
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, charset))) {
      return loadFromReader(reader);
    }
  }

  private Map<String, String> loadFromReader(BufferedReader reader) throws IOException {
    Map<String, String> result = new LinkedHashMap<>();
    boolean checkPrefix = ignorePrefix != null && !ignorePrefix.isEmpty();
    String line;
    while ((line = reader.readLine()) != null) {
      String trimmed = line.trim();
      if (trimmed.isEmpty() || (checkPrefix && trimmed.startsWith(ignorePrefix))) {
        continue;
      }
      int idx = trimmed.indexOf(separator);
      if (idx < 0) {
        throw new IllegalArgumentException(
            "line: [" + trimmed + "] has no separator:" + separator);
      }
      String key = trimmed.substring(0, idx).trim();
      String value = trimmed.substring(idx + separator.length()).trim();
      result.put(key, value);
    }
    return result.isEmpty() ? Collections.emptyMap() : result;
  }
}
