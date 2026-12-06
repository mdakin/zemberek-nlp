package zemberek.core.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static zemberek.core.io.Strings.containsNone;
import static zemberek.core.io.Strings.hasText;
import static zemberek.core.io.Strings.isNullOrEmpty;
import static zemberek.core.io.Strings.rightPad;
import static zemberek.core.io.Strings.subStringAfterFirst;
import static zemberek.core.io.Strings.subStringAfterLast;
import static zemberek.core.io.Strings.subStringUntilFirst;
import static zemberek.core.io.Strings.whiteSpacesToSingleSpace;

import org.junit.Test;

public class StringsTest {

  @Test
  public void isEmptyTest() {
    assertTrue(isNullOrEmpty(null));
    assertTrue(isNullOrEmpty(""));
    assertFalse(isNullOrEmpty("\n"));
    assertFalse(isNullOrEmpty("\t"));
    assertFalse(isNullOrEmpty(" "));
    assertFalse(isNullOrEmpty("a"));
    assertFalse(isNullOrEmpty("as"));
  }

  @Test
  public void hasTextTest() {
    assertFalse(hasText(null));
    assertTrue(hasText("a"));
    assertTrue(hasText("abc"));
    assertFalse(hasText(""));
    assertFalse(hasText(" "));
    assertFalse(hasText("\t"));
    assertFalse(hasText("\n"));
    assertFalse(hasText(" \t"));
  }

  @Test
  public void testRightPad() {
    assertNull(rightPad(null, 5));
    assertEquals("     ", rightPad("", 5));
    assertEquals("abc  ", rightPad("abc", 5));
    assertEquals("abc", rightPad("abc", 2));
    assertEquals("abc", rightPad("abc", -1));
  }

  @Test
  public void testWhiteSpacesToSingleSpace() {
    assertNull(whiteSpacesToSingleSpace(null));
    assertEquals("", whiteSpacesToSingleSpace(""));
    assertEquals("asd", whiteSpacesToSingleSpace("asd"));
    assertEquals("a a", whiteSpacesToSingleSpace("a  a"));
    assertEquals(" ", whiteSpacesToSingleSpace(" "));
    assertEquals(" ", whiteSpacesToSingleSpace("\t"));
    assertEquals(" ", whiteSpacesToSingleSpace("\n"));
    assertEquals(" ", whiteSpacesToSingleSpace("\t \n"));
    assertEquals(" ", whiteSpacesToSingleSpace("  \t  \n\r \f"));
    assertEquals(" a a a", whiteSpacesToSingleSpace("  a\t a\r\fa"));
  }

  @Test
  public void testContainsNone() {
    assertTrue(containsNone(null, "xyz"));
    assertTrue(containsNone("abc", null));
    assertTrue(containsNone("", "xyz"));
    assertTrue(containsNone("ab", ""));
    assertTrue(containsNone("abab", "xyz"));
    assertTrue(containsNone("ab1", "xyz"));
    assertFalse(containsNone("abz", "xyz"));
  }

  @Test
  public void testSubstringAfterFirst() {
    assertEquals("lo", subStringAfterFirst("hello", "el"));
    assertEquals("lohello", subStringAfterFirst("hellohello", "el"));
    assertEquals("", subStringAfterFirst("hello", "hello"));
    assertEquals("hello", subStringAfterFirst("hello", "zz"));
    assertEquals("hello", subStringAfterFirst("hello", ""));
    assertEquals("hello", subStringAfterFirst("hello", null));
    assertEquals("", subStringAfterFirst("", "el"));
    assertNull(subStringAfterFirst(null, "el"));
  }

  @Test
  public void testSubstringAfterLast() {
    assertEquals("world", subStringAfterLast("hello\\world", "\\"));
    assertEquals("lo", subStringAfterLast("hello", "el"));
    assertEquals("lo", subStringAfterLast("hellohello", "el"));
    assertEquals("", subStringAfterLast("hello", "hello"));
    assertEquals("hello", subStringAfterLast("hello", "zz"));
    assertEquals("hello", subStringAfterLast("hello", ""));
    assertEquals("hello", subStringAfterLast("hello", null));
    assertEquals("", subStringAfterLast("", "el"));
    assertNull(subStringAfterLast(null, "el"));
  }

  @Test
  public void testSubstringUntilFirst() {
    assertEquals("h", subStringUntilFirst("hello", "el"));
    assertEquals("h", subStringUntilFirst("hellohello", "el"));
    assertEquals("", subStringUntilFirst("hello", "hello"));
    assertEquals("hello", subStringUntilFirst("hello", "zz"));
    assertEquals("hello", subStringUntilFirst("hello", ""));
    assertEquals("hello", subStringUntilFirst("hello", null));
    assertEquals("", subStringUntilFirst("", "el"));
    assertNull(subStringUntilFirst(null, "el"));
  }
}
