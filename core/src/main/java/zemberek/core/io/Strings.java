package zemberek.core.io;

import java.util.regex.Pattern;

/**
 * Lightweight string helper methods used across Zemberek modules.
 */
public final class Strings {

  private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

  private Strings() {}

  public static boolean isNullOrEmpty(String str) {
    return str == null || str.isEmpty();
  }

  public static boolean hasText(String str) {
    return str != null && !str.isBlank();
  }

  public static String rightPad(String str, int size) {
    if (str == null) {
      return null;
    }
    int pads = size - str.length();
    return pads <= 0 ? str : str + " ".repeat(pads);
  }

  /**
   * Returns the substring before the first occurrence of {@code delimiter}, or {@code str} if not
   * found or if either argument is null/empty.
   */
  public static String subStringUntilFirst(String str, String delimiter) {
    if (isNullOrEmpty(str) || isNullOrEmpty(delimiter)) {
      return str;
    }
    int pos = str.indexOf(delimiter);
    return pos < 0 ? str : str.substring(0, pos);
  }

  /**
   * Returns the substring after the first occurrence of {@code delimiter}, or {@code str} if not
   * found or if either argument is null/empty.
   */
  public static String subStringAfterFirst(String str, String delimiter) {
    if (isNullOrEmpty(str) || isNullOrEmpty(delimiter)) {
      return str;
    }
    int pos = str.indexOf(delimiter);
    return pos < 0 ? str : str.substring(pos + delimiter.length());
  }

  /**
   * Returns the substring after the last occurrence of {@code delimiter}, or {@code str} if not
   * found or if either argument is null/empty.
   */
  public static String subStringAfterLast(String str, String delimiter) {
    if (isNullOrEmpty(str) || isNullOrEmpty(delimiter)) {
      return str;
    }
    int pos = str.lastIndexOf(delimiter);
    return pos < 0 ? str : str.substring(pos + delimiter.length());
  }

  /**
   * Returns {@code true} if {@code str} contains none of the characters in {@code invalidChars}, or
   * if either argument is null.
   */
  public static boolean containsNone(String str, String invalidChars) {
    if (str == null || invalidChars == null || invalidChars.isEmpty()) {
      return true;
    }
    for (int i = 0; i < str.length(); i++) {
      if (invalidChars.indexOf(str.charAt(i)) >= 0) {
        return false;
      }
    }
    return true;
  }

  public static String whiteSpacesToSingleSpace(String str) {
    if (isNullOrEmpty(str)) {
      return str;
    }
    return WHITESPACE_RUN.matcher(str).replaceAll(" ");
  }
}
