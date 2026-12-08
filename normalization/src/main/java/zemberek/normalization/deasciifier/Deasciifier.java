package zemberek.normalization.deasciifier;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import zemberek.core.collections.IntIntMap;
import zemberek.core.collections.UIntMap;

/**
 * This class provides functionality to deasciify a given ASCII based Turkish text. <p> <p> Note:
 * Adapted from Emre Sevinc's Turkish deasciifier for Python which was influenced from Deniz Yuret's
 * Emacs Turkish Mode implementation which is was inspired by Gokhan Tur's Turkish Text Deasciifier.
 * </p> <p> <p> See: <a href="http://denizyuret.blogspot.com/2006/11/emacs-turkish-mode.html">Deniz
 * Yuret's Emacs Turkish Mode</a><br /> <a href="http://ileriseviye.org/blog/?p=3274">Turkish
 * Deasciifier on Emre Sevinc's Blog</a><br /> <a href="http://github.com/emres/turkish-deasciifier/">Turkish
 * Deasciifier for Python on Emre Sevinc's Github Repo</a><br /> </p> <p> <p> <h3>Usage</h3> <p>
 * <pre>
 * String deasciified = Deasciifier.deasciify(&quot;Hadi bir masal uyduralim, icinde mutlu, doygun, 
 * telassiz durdugumuz.&quot;);
 * System.out.println(deasciified);
 * </pre>
 * <p> </p>
 *
 * @author Ahmet Alp Balkan <ahmet at ahmetalpbalkan.com>
 */
public final class Deasciifier {

  private static volatile UIntMap<PatternMap> turkishPatternTable =
      getPatternTableFromResource();

  private static final IntIntMap turkishAsciifyTable = new IntIntMap(16);
  private static final IntIntMap turkishDowncaseAsciifyTable = new IntIntMap(128);
  private static final IntIntMap turkishUpcaseAccentsTable = new IntIntMap(128);
  private static final IntIntMap turkishToggleAccentTable = new IntIntMap(32);

  static {
    turkishAsciifyTable.put('ç', 'c');
    turkishAsciifyTable.put('Ç', 'C');
    turkishAsciifyTable.put('ğ', 'g');
    turkishAsciifyTable.put('Ğ', 'G');
    turkishAsciifyTable.put('ö', 'o');
    turkishAsciifyTable.put('Ö', 'O');
    turkishAsciifyTable.put('ı', 'i');
    turkishAsciifyTable.put('İ', 'I');
    turkishAsciifyTable.put('ş', 's');
    turkishAsciifyTable.put('Ş', 'S');
  }

  static {
    for (char c = 'A'; c <= 'Z'; c++) {
      char lowerCaseCharacter = Character.toLowerCase(c);
      turkishDowncaseAsciifyTable.put(c, lowerCaseCharacter);
      turkishDowncaseAsciifyTable.put(lowerCaseCharacter, lowerCaseCharacter);
    }

    turkishDowncaseAsciifyTable.put('ç', 'c');
    turkishDowncaseAsciifyTable.put('Ç', 'c');
    turkishDowncaseAsciifyTable.put('ğ', 'g');
    turkishDowncaseAsciifyTable.put('Ğ', 'g');
    turkishDowncaseAsciifyTable.put('ö', 'o');
    turkishDowncaseAsciifyTable.put('Ö', 'o');
    turkishDowncaseAsciifyTable.put('ı', 'i');
    turkishDowncaseAsciifyTable.put('İ', 'i');
    turkishDowncaseAsciifyTable.put('ş', 's');
    turkishDowncaseAsciifyTable.put('Ş', 's');
    turkishDowncaseAsciifyTable.put('ü', 'u');
    turkishDowncaseAsciifyTable.put('Ü', 'u');
  }

  static {
    for (char c = 'A'; c <= 'Z'; c++) {
      char lowerCaseCharacter = Character.toLowerCase(c);
      turkishUpcaseAccentsTable.put(c, lowerCaseCharacter);
      turkishUpcaseAccentsTable.put(lowerCaseCharacter, lowerCaseCharacter);
    }

    turkishUpcaseAccentsTable.put('ç', 'C');
    turkishUpcaseAccentsTable.put('Ç', 'C');
    turkishUpcaseAccentsTable.put('ğ', 'G');
    turkishUpcaseAccentsTable.put('Ğ', 'G');
    turkishUpcaseAccentsTable.put('ö', 'O');
    turkishUpcaseAccentsTable.put('Ö', 'O');
    turkishUpcaseAccentsTable.put('ı', 'I');
    turkishUpcaseAccentsTable.put('İ', 'i');
    turkishUpcaseAccentsTable.put('ş', 'S');
    turkishUpcaseAccentsTable.put('Ş', 'S');
    turkishUpcaseAccentsTable.put('ü', 'U');
    turkishUpcaseAccentsTable.put('Ü', 'U');
  }

  static {
    turkishToggleAccentTable.put('c', 'ç'); // initial direction
    turkishToggleAccentTable.put('C', 'Ç');
    turkishToggleAccentTable.put('g', 'ğ');
    turkishToggleAccentTable.put('G', 'Ğ');
    turkishToggleAccentTable.put('o', 'ö');
    turkishToggleAccentTable.put('O', 'Ö');
    turkishToggleAccentTable.put('u', 'ü');
    turkishToggleAccentTable.put('U', 'Ü');
    turkishToggleAccentTable.put('i', 'ı');
    turkishToggleAccentTable.put('I', 'İ');
    turkishToggleAccentTable.put('s', 'ş');
    turkishToggleAccentTable.put('S', 'Ş');
    turkishToggleAccentTable.put('ç', 'c'); // other direction
    turkishToggleAccentTable.put('Ç', 'C');
    turkishToggleAccentTable.put('ğ', 'g');
    turkishToggleAccentTable.put('Ğ', 'G');
    turkishToggleAccentTable.put('ö', 'o');
    turkishToggleAccentTable.put('Ö', 'O');
    turkishToggleAccentTable.put('ü', 'u');
    turkishToggleAccentTable.put('Ü', 'U');
    turkishToggleAccentTable.put('ı', 'i');
    turkishToggleAccentTable.put('İ', 'I');
    turkishToggleAccentTable.put('ş', 's');
    turkishToggleAccentTable.put('Ş', 'S');
  }

  private Deasciifier() {
    // prevent instances
  }

  private static char turkishToggleAccent(final char c) {
    final int mapped = turkishToggleAccentTable.get(c);
    return mapped != IntIntMap.NO_RESULT ? (char) mapped : c;
  }

  private static boolean turkishMatchPattern(
      final char[] buffer,
      final PatternMap dlist,
      final int point,
      final int turkishContextSize,
      final char[] context) {
    int rank = dlist.size * 2;
    final int contextLength = turkishGetContext(buffer, turkishContextSize, point, context);
    int start = 0;
    while (start <= turkishContextSize) {
      int hash = 0;
      for (int i = start; i < turkishContextSize; i++) {
        hash = 31 * hash + context[i];
      }
      int end = turkishContextSize + 1;
      while (end <= contextLength) {
        hash = 31 * hash + context[end - 1];
        final int r = dlist.get(context, start, end - start, hash);
        if (r != 0 && Math.abs(r) < Math.abs(rank)) {
          rank = r;
        }
        end++;
      }
      start++;
    }
    return rank > 0;
  }

  private static int turkishGetContext(
      final char[] buffer, final int size, final int point, final char[] s) {
    Arrays.fill(s, ' ');
    s[size] = 'X';

    int i = size + 1;
    boolean space = false;
    int index = point + 1;

    while (i < s.length && !space && index < buffer.length) {
      char currentChar = buffer[index];
      final int mapped = turkishDowncaseAsciifyTable.get(currentChar);
      if (mapped != IntIntMap.NO_RESULT) {
        s[i] = (char) mapped;
      } else {
        space = true;
      }
      i++;
      index++;
    }

    final int contextLength = i;

    index = point - 1;
    i = size - 1;
    space = false;

    while (i >= 0 && index >= 0) {
      final char currentChar = buffer[index];
      final int mapped = turkishUpcaseAccentsTable.get(currentChar);
      if (mapped != IntIntMap.NO_RESULT) {
        s[i] = (char) mapped;
        i--;
        space = false;
      } else {
        if (!space) {
          i--;
          space = true;
        }
      }
      index--;
    }
    return contextLength;
  }

  private static boolean turkishNeedCorrection(
      final char[] buffer,
      final char c,
      final int point,
      final int turkishContextSize,
      final char[] context) {

    final int asciified = turkishAsciifyTable.get(c);
    final char tr = asciified != IntIntMap.NO_RESULT ? (char) asciified : c;

    final UIntMap<PatternMap> patternTable = turkishPatternTable;
    final PatternMap pl =
        patternTable != null ? patternTable.get(Character.toLowerCase(tr)) : null;

    boolean m = false;
    if (pl != null) {
      m = turkishMatchPattern(buffer, pl, point, turkishContextSize, context);
    }

    if (tr == 'I') {
      return c == tr ? !m : m;
    }
    return c == tr ? m : !m;
  }

  /**
   * Convert a string with ASCII-only letters into one with Turkish letters.
   *
   * @return Deasciified text.
   */
  public static String deasciify(final String asciiString, final int turkishContextSize) {
    final char[] buffer = asciiString.toCharArray();
    deasciify(buffer, buffer.length, turkishContextSize);
    return new String(buffer);
  }

  /**
   * Convert a string with ASCII-only letters into one with Turkish letters.
   *
   * @return Deasciified text.
   */
  public static String deasciify(final String asciiString) {
    return deasciify(asciiString, 10);
  }

  /**
   * Convert a char buffer with ASCII-only letters into one with Turkish letters
   * (in-place).
   *
   * @return true if any modification has been made.
   */
  public static boolean deasciify(final char[] buffer, final int length, final int turkishContextSize) {
    final char[] context = new char[1 + (2 * turkishContextSize)];
    boolean altered = false;
    for (int i = 0; i < length; i++) {
      final char c = buffer[i];
      if (turkishNeedCorrection(buffer, c, i, turkishContextSize, context)) {
        buffer[i] = turkishToggleAccent(c);
        altered = true;
      } else {
        buffer[i] = c;
      }
    }
    return altered;
  }

  /**
   * Convert a char buffer with ASCII-only letters into one with Turkish letters
   * (in-place).
   *
   * @return true if any modification has been made.
   */
  public static boolean deasciify(final char[] buffer, final int length) {
    return deasciify(buffer, length, 10);
  }

  private static UIntMap<PatternMap> getPatternTableFromResource() {
    final InputStream is = Deasciifier.class.getResourceAsStream("/patterns/turkishPatternTable");
    return getPatternTable(is);
  }

  @SuppressWarnings("unchecked")
  private static UIntMap<PatternMap> getPatternTable(final InputStream is) {
    try (final ObjectInputStream ois = new ObjectInputStream(is)) {
      HashMap<Character, HashMap<String, Integer>> raw =
          (HashMap<Character, HashMap<String, Integer>>) ois.readObject();
      UIntMap<PatternMap> result = new UIntMap<>(Math.max(8, raw.size() * 2));
      for (Map.Entry<Character, HashMap<String, Integer>> entry : raw.entrySet()) {
        result.put(entry.getKey(), new PatternMap(entry.getValue()));
      }
      return result;
    } catch (final Exception e) {
      e.printStackTrace();
      return null;
    }
  }

  public static synchronized void loadPatternTable(final String filename) throws IOException {
    try (FileInputStream f = new FileInputStream(filename)) {
      turkishPatternTable = getPatternTable(f);
    }
  }

  public static void savePatternTable(final String filename) throws IOException {
    UIntMap<PatternMap> current = turkishPatternTable;
    HashMap<Character, HashMap<String, Integer>> raw = new HashMap<>();
    if (current != null) {
      for (int key : current.getKeyArraySorted()) {
        raw.put((char) key, current.get(key).toHashMap());
      }
    }
    try (FileOutputStream f = new FileOutputStream(filename);
        ObjectOutputStream out = new ObjectOutputStream(f)) {
      out.writeObject(raw);
    }
  }

  /**
   * Immutable open-addressed pattern map supporting zero-allocation {@code char[]} slice lookups
   * with cached {@link String#hashCode()} values to reject misses without chasing string contents.
   */
  private static final class PatternMap {
    final int size;
    private final String[] keys;
    private final int[] hashes;
    private final int[] values;
    private final int mask;

    PatternMap(Map<String, Integer> raw) {
      this.size = raw.size();
      int tableSize = Integer.highestOneBit(Math.max(4, size * 2 - 1)) << 1;
      this.keys = new String[tableSize];
      this.hashes = new int[tableSize];
      this.values = new int[tableSize];
      this.mask = tableSize - 1;
      for (Map.Entry<String, Integer> entry : raw.entrySet()) {
        String key = entry.getKey();
        int hash = key.hashCode();
        int slot = (hash ^ (hash >>> 16)) & mask;
        while (keys[slot] != null) {
          slot = (slot + 1) & mask;
        }
        keys[slot] = key;
        hashes[slot] = hash;
        values[slot] = entry.getValue();
      }
    }

    int get(char[] buf, int start, int len, int hash) {
      int slot = (hash ^ (hash >>> 16)) & mask;
      while (true) {
        String k = keys[slot];
        if (k == null) {
          return 0;
        }
        if (hashes[slot] == hash && matches(k, buf, start, len)) {
          return values[slot];
        }
        slot = (slot + 1) & mask;
      }
    }

    private static boolean matches(String k, char[] buf, int start, int len) {
      if (k.length() != len) {
        return false;
      }
      for (int i = 0; i < len; i++) {
        if (k.charAt(i) != buf[start + i]) {
          return false;
        }
      }
      return true;
    }

    HashMap<String, Integer> toHashMap() {
      HashMap<String, Integer> out = new HashMap<>(size * 4 / 3 + 1);
      for (int i = 0; i < keys.length; i++) {
        if (keys[i] != null) {
          out.put(keys[i], values[i]);
        }
      }
      return out;
    }
  }
}
