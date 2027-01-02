package zemberek.morphology.analysis.format;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.SentenceAnalysis;
import zemberek.morphology.analysis.WordAnalysis;
import zemberek.morphology.analysis.mwe.MweMode;
import zemberek.morphology.analysis.mwe.MweSpan;
import zemberek.morphology.analysis.mwe.MweType;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

public class JsonMorphologyFormatterTest {

  private static TurkishMorphology plainMorphology;
  private static TurkishMorphology informalMorphology;
  private static TurkishMorphology spanMorphology;
  private static TurkishMorphology mergeMorphology;

  @BeforeClass
  public static void setUp() {
    plainMorphology = TurkishMorphology.createWithDefaults();
    informalMorphology = TurkishMorphology.builder()
        .setLexicon(plainMorphology.getLexicon())
        .useInformalAnalysis()
        .build();
    spanMorphology = TurkishMorphology.builder()
        .setLexicon(plainMorphology.getLexicon())
        .setMorphotactics(plainMorphology.getMorphotactics())
        .setAmbiguityResolver(plainMorphology.getAmbiguityResolver())
        .enableMultiWordExpressions()
        .build();
    mergeMorphology = TurkishMorphology.builder()
        .setLexicon(plainMorphology.getLexicon())
        .setMorphotactics(plainMorphology.getMorphotactics())
        .setAmbiguityResolver(plainMorphology.getAmbiguityResolver())
        .enableMultiWordExpressions(MweMode.MERGE)
        .build();
  }

  @Test
  @SuppressWarnings("unchecked")
  public void sentenceJsonCoversDerivationsZeroGroupsMwesAndCurlyQuoteOffsets() {
    String raw = "“İstanbul’daki” konu göz önünde bulunduruldu ve gözlüklüler geldi.";
    SentenceAnalysis base = spanMorphology.analyzeAndDisambiguate(raw);
    List<MweSpan> spans = MweSpan.sortAndAssignIds(List.of(
        MweSpan.candidate(
            MweType.LVC,
            "göz önünde bulundurmak",
            new int[]{4, 5, 6},
            6,
            List.of(TurkishMorphotactics.pass)),
        MweSpan.candidate(MweType.COMPOUND, "göz önü", new int[]{4, 5}, 5, List.of())));
    SentenceAnalysis sa = new SentenceAnalysis(raw, base.getWordAnalyses(), spans);

    String json = JsonMorphologyFormatter.PRETTY.formatSentence(sa);
    Map<String, Object> root = (Map<String, Object>) TinyJsonParser.parse(json);

    Assert.assertEquals(raw, root.get("text"));
    List<Map<String, Object>> tokens = (List<Map<String, Object>>) root.get("tokens");
    Assert.assertEquals(11, tokens.size());

    // Curly quote & apostrophe offsets slice back into raw text accurately.
    Map<String, Object> openQuote = tokens.get(0);
    Assert.assertEquals(0, ((Number) openQuote.get("index")).intValue());
    Assert.assertEquals("“", raw.substring(
        ((Number) openQuote.get("start")).intValue(),
        ((Number) openQuote.get("end")).intValue()));

    Map<String, Object> istTok = tokens.get(1);
    Assert.assertEquals("İstanbul’daki", raw.substring(
        ((Number) istTok.get("start")).intValue(),
        ((Number) istTok.get("end")).intValue()));
    Assert.assertEquals("Prop", istTok.get("secondaryPos"));

    // Derived passive verb ("bulunduruldu": bulundur | ul:Pass+du:Past+A3sg)
    Map<String, Object> verbTok = tokens.get(6);
    Assert.assertEquals(6, ((Number) verbTok.get("index")).intValue());
    Assert.assertEquals("bulunduruldu", verbTok.get("surface"));
    Assert.assertEquals("bulundurmak", verbTok.get("lemma"));
    Assert.assertEquals("bulundur", verbTok.get("root"));
    Assert.assertEquals("bulundur", verbTok.get("stem"));
    Assert.assertEquals("uldu", verbTok.get("ending"));
    Assert.assertEquals(List.of("bulundur", "bulundurul"), verbTok.get("lemmas"));
    Assert.assertEquals("Verb", verbTok.get("pos"));
    Assert.assertEquals("Verb", verbTok.get("dictPos"));
    Assert.assertEquals(List.of(1L), verbTok.get("mweIds"));

    List<Map<String, Object>> verbGroups = (List<Map<String, Object>>) verbTok.get("groups");
    Assert.assertEquals(2, verbGroups.size());
    Assert.assertNull(verbGroups.get(0).get("derivation"));
    Assert.assertEquals("bulundur", verbGroups.get(0).get("lemma"));
    Assert.assertEquals("bulundur", verbGroups.get(0).get("surface"));
    Assert.assertEquals("Pass", verbGroups.get(1).get("derivation"));
    Assert.assertEquals("bulundurul", verbGroups.get(1).get("lemma"));
    Assert.assertEquals("uldu", verbGroups.get(1).get("surface"));
    Assert.assertEquals(List.of("Past", "A3sg"), verbGroups.get(1).get("morphemes"));

    // 3-group Zero-derived noun ("gözlüklüler": gözlük -> gözlüklü -> Zero+A3pl)
    Map<String, Object> zeroTok = tokens.get(8);
    Assert.assertEquals("gözlük", zeroTok.get("lemma"));
    Assert.assertEquals("Noun", zeroTok.get("dictPos"));
    Assert.assertEquals("Noun", zeroTok.get("pos"));
    Assert.assertEquals(List.of("gözlük", "gözlüklü"), zeroTok.get("lemmas"));
    List<Map<String, Object>> zeroGroups = (List<Map<String, Object>>) zeroTok.get("groups");
    Assert.assertEquals(3, zeroGroups.size());
    Assert.assertEquals("Zero", zeroGroups.get(2).get("derivation"));
    Assert.assertEquals("gözlüklü", zeroGroups.get(2).get("lemma"));
    Assert.assertEquals(List.of("A3pl"), zeroGroups.get(2).get("morphemes"));

    // MWE array
    List<Map<String, Object>> mwes = (List<Map<String, Object>>) root.get("mwes");
    Assert.assertEquals(2, mwes.size());
    Assert.assertEquals(1L, mwes.get(0).get("id"));
    Assert.assertEquals("LVC", mwes.get(0).get("type"));
    Assert.assertEquals("göz önünde bulundurmak", mwes.get(0).get("lemma"));
    Assert.assertEquals("göz önünde bulunduruldu", mwes.get(0).get("surface"));
    Assert.assertEquals(List.of(4L, 5L, 6L), mwes.get(0).get("tokens"));
    Assert.assertEquals(6L, mwes.get(0).get("head"));
    Assert.assertEquals(Boolean.TRUE, mwes.get(0).get("contiguous"));
    Assert.assertEquals(List.of("Pass"), mwes.get(0).get("voice"));

    Assert.assertEquals(List.of(1L, 2L), tokens.get(4).get("mweIds"));
  }

  @Test
  @SuppressWarnings("unchecked")
  public void detailedInformalUnknownMergeAndJsonlModesParseCleanly() {
    // 1. Informal + morphemeDetails + WordAnalysis
    WordAnalysis infWa = informalMorphology.analyze("geliyom");
    String wordJson = JsonMorphologyFormatter.DETAILED.format(infWa);
    Map<String, Object> wordObj = (Map<String, Object>) TinyJsonParser.parse(wordJson);
    Assert.assertEquals("geliyom", wordObj.get("surface"));
    Assert.assertEquals(Boolean.TRUE, wordObj.get("correct"));
    List<Map<String, Object>> analyses = (List<Map<String, Object>>) wordObj.get("analyses");
    Assert.assertFalse(analyses.isEmpty());
    Assert.assertEquals(Boolean.TRUE, analyses.getFirst().get("informal"));
    List<Map<String, Object>> groups =
        (List<Map<String, Object>>) analyses.getFirst().get("groups");
    List<Map<String, Object>> details =
        (List<Map<String, Object>>) groups.getFirst().get("morphemeDetails");
    Assert.assertTrue(
        details.stream().anyMatch(d -> "Prog1".equals(d.get("canonicalId"))));

    // 2. Unknown word + control/quote escaping + alternatives
    SentenceAnalysis unkAndAmbig =
        mergeMorphology.analyzeAndDisambiguate("Hafta sonlarında zzxxyyqq \"yüz\" gördük.");
    String detailedSent = JsonMorphologyFormatter.DETAILED.formatSentence(unkAndAmbig);
    Map<String, Object> parsedSent = (Map<String, Object>) TinyJsonParser.parse(detailedSent);
    List<Map<String, Object>> toks = (List<Map<String, Object>>) parsedSent.get("tokens");
    Assert.assertEquals("Compound", toks.get(0).get("mweType"));
    Assert.assertEquals("Hafta sonlarında", toks.get(0).get("surface"));
    Assert.assertEquals(0L, toks.get(0).get("start"));
    Assert.assertEquals(16L, toks.get(0).get("end"));

    Map<String, Object> unkTok = toks.get(1);
    Assert.assertEquals(Boolean.TRUE, unkTok.get("unknown"));
    Assert.assertEquals("UNK", unkTok.get("lemma"));
    Assert.assertEquals("Unk", unkTok.get("pos"));
    Assert.assertNull(unkTok.get("secondaryPos"));

    // Ambiguous word "yüz" includes non-empty alternatives
    Map<String, Object> yuzTok = toks.get(3);
    List<Object> alts = (List<Object>) yuzTok.get("alternatives");
    Assert.assertFalse(alts.isEmpty());

    // 3. Compact JSONL (strict 1 line per sentence, no groups)
    SentenceAnalysis s2 = plainMorphology.analyzeAndDisambiguate("Tab\tve \"tırnak\" testi.");
    String jsonl = JsonMorphologyFormatter.COMPACT.formatJsonLines(List.of(unkAndAmbig, s2));
    String[] lines = jsonl.split("\n");
    Assert.assertEquals(2, lines.length);
    Map<String, Object> l1 = (Map<String, Object>) TinyJsonParser.parse(lines[0]);
    Map<String, Object> l2 = (Map<String, Object>) TinyJsonParser.parse(lines[1]);
    Assert.assertEquals("1", l1.get("sentId"));
    Assert.assertEquals("2", l2.get("sentId"));
    List<Map<String, Object>> l1Toks = (List<Map<String, Object>>) l1.get("tokens");
    Assert.assertFalse(l1Toks.getFirst().containsKey("groups"));

    // 4. JSON Array
    List<Object> arr = (List<Object>) TinyJsonParser.parse(
        JsonMorphologyFormatter.PRETTY.formatJsonArray(List.of(unkAndAmbig, s2)));
    Assert.assertEquals(2, arr.size());
  }

  /** Strict recursive-descent RFC 8259 JSON parser for zero-dependency test verification. */
  private static final class TinyJsonParser {
    private final String s;
    private int p = 0;

    private TinyJsonParser(String s) {
      this.s = s;
    }

    static Object parse(String json) {
      TinyJsonParser parser = new TinyJsonParser(json);
      Object v = parser.readValue();
      parser.skipWs();
      Assert.assertEquals("Trailing characters in JSON", parser.s.length(), parser.p);
      return v;
    }

    private Object readValue() {
      skipWs();
      char c = s.charAt(p);
      return switch (c) {
        case '{' -> readObject();
        case '[' -> readArray();
        case '"' -> readString();
        case 't' -> {
          expect("true");
          yield Boolean.TRUE;
        }
        case 'f' -> {
          expect("false");
          yield Boolean.FALSE;
        }
        case 'n' -> {
          expect("null");
          yield null;
        }
        default -> readNumber();
      };
    }

    private Map<String, Object> readObject() {
      p++; // '{'
      skipWs();
      Map<String, Object> map = new LinkedHashMap<>();
      if (s.charAt(p) == '}') {
        p++;
        return map;
      }
      while (true) {
        skipWs();
        String key = readString();
        skipWs();
        Assert.assertEquals(':', s.charAt(p++));
        Object val = readValue();
        Assert.assertFalse("Duplicate JSON key: " + key, map.containsKey(key));
        map.put(key, val);
        skipWs();
        char ch = s.charAt(p++);
        if (ch == '}') {
          return map;
        }
        Assert.assertEquals(',', ch);
      }
    }

    private List<Object> readArray() {
      p++; // '['
      skipWs();
      List<Object> list = new ArrayList<>();
      if (s.charAt(p) == ']') {
        p++;
        return list;
      }
      while (true) {
        list.add(readValue());
        skipWs();
        char ch = s.charAt(p++);
        if (ch == ']') {
          return list;
        }
        Assert.assertEquals(',', ch);
      }
    }

    private String readString() {
      Assert.assertEquals('"', s.charAt(p++));
      StringBuilder sb = new StringBuilder();
      while (true) {
        char c = s.charAt(p++);
        if (c == '"') {
          return sb.toString();
        }
        Assert.assertTrue("Unescaped control char in JSON string", c >= 0x20);
        if (c == '\\') {
          char esc = s.charAt(p++);
          switch (esc) {
            case '"' -> sb.append('"');
            case '\\' -> sb.append('\\');
            case '/' -> sb.append('/');
            case 'b' -> sb.append('\b');
            case 'f' -> sb.append('\f');
            case 'n' -> sb.append('\n');
            case 'r' -> sb.append('\r');
            case 't' -> sb.append('\t');
            case 'u' -> {
              String hex = s.substring(p, p + 4);
              p += 4;
              sb.append((char) Integer.parseInt(hex, 16));
            }
            default -> Assert.fail("Invalid JSON escape: \\" + esc);
          }
        } else {
          sb.append(c);
        }
      }
    }

    private Long readNumber() {
      int start = p;
      if (s.charAt(p) == '-') {
        p++;
      }
      while (p < s.length() && Character.isDigit(s.charAt(p))) {
        p++;
      }
      return Long.parseLong(s.substring(start, p));
    }

    private void expect(String lit) {
      Assert.assertTrue(s.startsWith(lit, p));
      p += lit.length();
    }

    private void skipWs() {
      while (p < s.length()) {
        char c = s.charAt(p);
        if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
          p++;
        } else {
          break;
        }
      }
    }
  }
}
