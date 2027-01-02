package zemberek.morphology.analysis.format;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import zemberek.core.turkish.SecondaryPos;
import zemberek.morphology.analysis.AnalysisFormatter;
import zemberek.morphology.analysis.AnalysisFormatters;
import zemberek.morphology.analysis.SentenceAnalysis;
import zemberek.morphology.analysis.SentenceWordAnalysis;
import zemberek.morphology.analysis.SingleAnalysis;
import zemberek.morphology.analysis.SingleAnalysis.MorphemeData;
import zemberek.morphology.analysis.SingleAnalysis.MorphemeGroup;
import zemberek.morphology.analysis.WordAnalysis;
import zemberek.morphology.analysis.mwe.MweSpan;
import zemberek.morphology.lexicon.DictionaryItem;
import zemberek.morphology.morphotactics.Morpheme;

/**
 * Zero-dependency RFC 8259 JSON and JSON Lines ({@code JSONL}) serializer for Zemberek
 * morphological analyses ({@link SingleAnalysis}, {@link WordAnalysis}, and
 * {@link SentenceAnalysis}) including Inflectional Group ({@code IG}) structure and stand-off
 * {@link MweSpan} multi-word expressions.
 */
public final class JsonMorphologyFormatter implements AnalysisFormatter {

  public static final JsonMorphologyFormatter JSONL = builder().build();
  public static final JsonMorphologyFormatter PRETTY = builder().prettyPrint(true).build();
  public static final JsonMorphologyFormatter COMPACT = builder().includeGroups(false).build();
  public static final JsonMorphologyFormatter DETAILED = builder()
      .prettyPrint(true)
      .includeGroups(true)
      .includeMorphemeDetails(true)
      .includeAlternatives(true)
      .build();

  private final boolean prettyPrint;
  private final boolean includeGroups;
  private final boolean includeMorphemeDetails;
  private final boolean includeAlternatives;
  private final AnalysisFormatter analysisFormatter;

  private JsonMorphologyFormatter(Builder builder) {
    this.prettyPrint = builder.prettyPrint;
    this.includeGroups = builder.includeGroups;
    this.includeMorphemeDetails = builder.includeMorphemeDetails;
    this.includeAlternatives = builder.includeAlternatives;
    this.analysisFormatter = Objects.requireNonNull(builder.analysisFormatter, "analysisFormatter");
  }

  public static JsonMorphologyFormatter jsonl() {
    return JSONL;
  }

  public static JsonMorphologyFormatter pretty() {
    return PRETTY;
  }

  public static JsonMorphologyFormatter compact() {
    return COMPACT;
  }

  public static JsonMorphologyFormatter detailed() {
    return DETAILED;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private boolean prettyPrint = false;
    private boolean includeGroups = true;
    private boolean includeMorphemeDetails = false;
    private boolean includeAlternatives = false;
    private AnalysisFormatter analysisFormatter = AnalysisFormatters.DEFAULT;

    private Builder() {}

    public Builder prettyPrint(boolean prettyPrint) {
      this.prettyPrint = prettyPrint;
      return this;
    }

    public Builder includeGroups(boolean includeGroups) {
      this.includeGroups = includeGroups;
      return this;
    }

    public Builder includeMorphemeDetails(boolean includeMorphemeDetails) {
      this.includeMorphemeDetails = includeMorphemeDetails;
      return this;
    }

    public Builder includeAlternatives(boolean includeAlternatives) {
      this.includeAlternatives = includeAlternatives;
      return this;
    }

    public Builder analysisFormatter(AnalysisFormatter analysisFormatter) {
      this.analysisFormatter = Objects.requireNonNull(analysisFormatter, "analysisFormatter");
      return this;
    }

    public JsonMorphologyFormatter build() {
      return new JsonMorphologyFormatter(this);
    }
  }

  /** Formats a single {@link SingleAnalysis} as a JSON object. */
  @Override
  public String format(SingleAnalysis analysis) {
    Objects.requireNonNull(analysis, "analysis");
    JsonWriter w = new JsonWriter(prettyPrint, 160);
    writeSingleAnalysisObject(w, analysis);
    return w.toString();
  }

  /** Formats all candidate analyses of a {@link WordAnalysis} as a JSON object. */
  public String format(WordAnalysis wordAnalysis) {
    Objects.requireNonNull(wordAnalysis, "wordAnalysis");
    JsonWriter w = new JsonWriter(prettyPrint, 256);
    w.beginObject();
    w.field("surface", wordAnalysis.getInput());
    w.field("normalized", wordAnalysis.getNormalizedInput());
    w.field("correct", wordAnalysis.isCorrect());
    w.name("analyses");
    List<SingleAnalysis> results = wordAnalysis.getAnalysisResults();
    if (results.isEmpty()) {
      w.emptyArray();
    } else {
      w.beginArray();
      for (SingleAnalysis analysis : results) {
        w.arrayElement();
        writeSingleAnalysisObject(w, analysis);
      }
      w.endArray();
    }
    w.endObject();
    return w.toString();
  }

  /** Formats a disambiguated {@link SentenceAnalysis} as a JSON object. */
  public String formatSentence(SentenceAnalysis sentenceAnalysis) {
    return formatSentence(null, sentenceAnalysis);
  }

  /** Formats a disambiguated {@link SentenceAnalysis} with an optional {@code sentId}. */
  public String formatSentence(String sentId, SentenceAnalysis sentenceAnalysis) {
    Objects.requireNonNull(sentenceAnalysis, "sentenceAnalysis");
    JsonWriter w =
        new JsonWriter(prettyPrint, Math.max(256, sentenceAnalysis.size() * 220));
    writeSentenceObject(w, sentId, sentenceAnalysis);
    return w.toString();
  }

  /**
   * Formats a list of sentences in strict JSON Lines ({@code JSONL}) format: one compact
   * single-line JSON object per sentence separated by {@code '\n'}.
   */
  public String formatJsonLines(List<SentenceAnalysis> sentences) {
    Objects.requireNonNull(sentences, "sentences");
    if (sentences.isEmpty()) {
      return "";
    }
    JsonMorphologyFormatter singleLine = prettyPrint ? withPrettyPrint(false) : this;
    StringBuilder sb = new StringBuilder(sentences.size() * 512);
    for (int i = 0, n = sentences.size(); i < n; i++) {
      if (i > 0) {
        sb.append('\n');
      }
      String id = n > 1 ? String.valueOf(i + 1) : null;
      JsonWriter w = new JsonWriter(false, Math.max(256, sentences.get(i).size() * 180));
      singleLine.writeSentenceObject(w, id, sentences.get(i));
      sb.append(w);
    }
    return sb.toString();
  }

  /** Formats a list of sentences as a single JSON array ({@code [...]}). */
  public String formatJsonArray(List<SentenceAnalysis> sentences) {
    Objects.requireNonNull(sentences, "sentences");
    if (sentences.isEmpty()) {
      return "[]";
    }
    JsonWriter w = new JsonWriter(prettyPrint, sentences.size() * 512);
    w.beginArray();
    for (int i = 0, n = sentences.size(); i < n; i++) {
      w.arrayElement();
      String id = n > 1 ? String.valueOf(i + 1) : null;
      writeSentenceObject(w, id, sentences.get(i));
    }
    w.endArray();
    return w.toString();
  }

  private JsonMorphologyFormatter withPrettyPrint(boolean pretty) {
    return builder()
        .prettyPrint(pretty)
        .includeGroups(includeGroups)
        .includeMorphemeDetails(includeMorphemeDetails)
        .includeAlternatives(includeAlternatives)
        .analysisFormatter(analysisFormatter)
        .build();
  }

  private void writeSentenceObject(
      JsonWriter w, String sentId, SentenceAnalysis sentenceAnalysis) {
    String rawText = sentenceAnalysis.getSentence() != null ? sentenceAnalysis.getSentence() : "";
    List<SentenceWordAnalysis> words = sentenceAnalysis.getWordAnalyses();
    List<MweSpan> mweSpans = sentenceAnalysis.getMweSpans();
    int[][] offsets = locateTokenOffsets(rawText, words);
    Map<Integer, List<Integer>> mweIdsByWord = indexMweIdsByWord(mweSpans);

    w.beginObject();
    if (sentId != null && !sentId.isEmpty()) {
      w.field("sentId", sentId);
    }
    w.field("text", rawText);

    w.name("tokens");
    if (words.isEmpty()) {
      w.emptyArray();
    } else {
      w.beginArray();
      for (int i = 0, n = words.size(); i < n; i++) {
        w.arrayElement();
        writeTokenObject(
            w,
            i,
            words.get(i),
            offsets[0][i],
            offsets[1][i],
            mweIdsByWord.getOrDefault(i, List.of()));
      }
      w.endArray();
    }

    w.name("mwes");
    if (mweSpans.isEmpty()) {
      w.emptyArray();
    } else {
      w.beginArray();
      for (MweSpan span : mweSpans) {
        w.arrayElement();
        writeMweObject(w, span, words);
      }
      w.endArray();
    }

    w.endObject();
  }

  private void writeTokenObject(
      JsonWriter w,
      int index,
      SentenceWordAnalysis swa,
      int charStart,
      int charEnd,
      List<Integer> mweIds) {
    WordAnalysis wa = swa.getWordAnalysis();
    SingleAnalysis best = swa.getBestAnalysis();

    w.beginObject();
    w.field("index", index);
    w.field("surface", wa.getInput());
    w.field("normalized", wa.getNormalizedInput());
    w.field("start", charStart);
    w.field("end", charEnd);
    writeAnalysisFields(w, best);
    w.intArrayField("mweIds", mweIds);
    w.field("analysis", analysisFormatter.format(best));
    if (includeGroups) {
      w.name("groups");
      writeGroupsArray(w, best);
    }
    if (includeAlternatives) {
      w.name("alternatives");
      List<SingleAnalysis> all = wa.getAnalysisResults();
      List<SingleAnalysis> alts = new ArrayList<>(Math.max(0, all.size() - 1));
      for (SingleAnalysis cand : all) {
        if (!cand.equals(best)) {
          alts.add(cand);
        }
      }
      if (alts.isEmpty()) {
        w.emptyArray();
      } else {
        w.beginArray();
        for (SingleAnalysis alt : alts) {
          w.arrayElement();
          writeSingleAnalysisObject(w, alt);
        }
        w.endArray();
      }
    }
    w.endObject();
  }

  private void writeSingleAnalysisObject(JsonWriter w, SingleAnalysis analysis) {
    w.beginObject();
    writeAnalysisFields(w, analysis);
    w.field("analysis", analysisFormatter.format(analysis));
    if (includeGroups) {
      w.name("groups");
      writeGroupsArray(w, analysis);
    }
    w.endObject();
  }

  private static void writeAnalysisFields(JsonWriter w, SingleAnalysis analysis) {
    boolean unknown = analysis.isUnknown();
    DictionaryItem item = analysis.getDictionaryItem();
    String stem = analysis.getStem();
    String ending = unknown ? "" : analysis.getEnding();
    List<String> lemmas = unknown ? List.of() : analysis.getLemmas();
    String pos = unknown ? PrimaryPosShort.UNK : analysis.getPos().shortForm;
    String dictPos = unknown ? PrimaryPosShort.UNK : item.primaryPos.shortForm;
    String secondaryPos =
        (item.secondaryPos == null
                || item.secondaryPos == SecondaryPos.None
                || item.secondaryPos == SecondaryPos.UnknownSec)
            ? null
            : item.secondaryPos.shortForm;
    String mweType = analysis.isMwe() ? analysis.getMweType().getStringForm() : null;

    w.field("lemma", item.lemma);
    w.field("root", item.root);
    w.field("stem", stem);
    w.field("ending", ending);
    w.stringArrayField("lemmas", lemmas);
    w.field("pos", pos);
    w.field("dictPos", dictPos);
    w.nullableField("secondaryPos", secondaryPos);
    w.nullableField("mweType", mweType);
    w.field("unknown", unknown);
    w.field("runtime", !unknown && analysis.isRuntime());
    w.field("informal", !unknown && analysis.containsInformalMorpheme());
  }

  private void writeGroupsArray(JsonWriter w, SingleAnalysis analysis) {
    if (analysis.isUnknown()) {
      w.beginArray();
      w.arrayElement();
      w.beginObject();
      w.field("pos", PrimaryPosShort.UNK);
      w.nullableField("derivation", null);
      w.field("lemma", "UNK");
      w.field("surface", analysis.getStem());
      w.stringArrayField("morphemes", List.of());
      if (includeMorphemeDetails) {
        w.name("morphemeDetails");
        w.beginArray();
        w.arrayElement();
        w.beginObject();
        w.field("id", Morpheme.UNKNOWN.id);
        w.field("surface", analysis.getStem());
        w.endObject();
        w.endArray();
      }
      w.endObject();
      w.endArray();
      return;
    }

    int gc = analysis.groupCount();
    String[] groupLemmas = computeGroupLemmas(analysis);
    w.beginArray();
    for (int g = 0; g < gc; g++) {
      MorphemeGroup ig = analysis.getGroup(g);
      List<MorphemeData> igMds = ig.getMorphemes();
      String derivation =
          (g > 0 && !igMds.isEmpty() && igMds.getFirst().morpheme.derivational)
              ? igMds.getFirst().morpheme.id
              : null;

      List<String> inflIds = new ArrayList<>(igMds.size());
      for (int k = 0, mSize = igMds.size(); k < mSize; k++) {
        MorphemeData md = igMds.get(k);
        if (g == 0 && k == 0 && md.morpheme.pos != null) {
          continue;
        }
        if (g > 0 && k == 0 && md.morpheme.derivational) {
          continue;
        }
        if (g > 0 && k == 1 && md.morpheme.pos != null && md.surface.isEmpty()) {
          continue;
        }
        inflIds.add(md.morpheme.id);
      }

      w.arrayElement();
      w.beginObject();
      w.field("pos", ig.getPos().shortForm);
      w.nullableField("derivation", derivation);
      w.field("lemma", groupLemmas[g]);
      w.field("surface", ig.surfaceForm());
      w.stringArrayField("morphemes", inflIds);
      if (includeMorphemeDetails) {
        w.name("morphemeDetails");
        writeMorphemeDetailsArray(w, g, igMds);
      }
      w.endObject();
    }
    w.endArray();
  }

  private static void writeMorphemeDetailsArray(
      JsonWriter w, int groupIndex, List<MorphemeData> igMds) {
    w.beginArray();
    for (int k = 0, mSize = igMds.size(); k < mSize; k++) {
      MorphemeData md = igMds.get(k);
      if (groupIndex > 0 && k == 1 && md.morpheme.pos != null && md.surface.isEmpty()) {
        continue;
      }
      Morpheme m = md.morpheme;
      w.arrayElement();
      w.beginObject();
      w.field("id", m.id);
      w.field("surface", md.surface);
      if (m.derivational) {
        w.field("derivational", true);
      }
      if (m.informal) {
        w.field("informal", true);
        if (m.mappedMorpheme != null) {
          w.field("canonicalId", m.mappedMorpheme.id);
        }
      }
      w.endObject();
    }
    w.endArray();
  }

  private static void writeMweObject(
      JsonWriter w, MweSpan span, List<SentenceWordAnalysis> words) {
    int[] indices = span.tokenIndices();
    StringBuilder surfSb = new StringBuilder(span.lemma().length() + 6);
    for (int i = 0; i < indices.length; i++) {
      int tokIdx = indices[i];
      if (tokIdx >= 0 && tokIdx < words.size()) {
        if (!surfSb.isEmpty()) {
          surfSb.append(' ');
        }
        surfSb.append(words.get(tokIdx).getWordAnalysis().getInput());
      }
    }
    List<String> voices = span.voiceDerivations().isEmpty()
        ? List.of()
        : span.voiceDerivations().stream().map(m -> m.id).toList();

    w.beginObject();
    w.field("id", span.id());
    w.field("type", span.type().getStringForm());
    w.field("lemma", span.lemma());
    w.field("surface", surfSb.toString());
    w.intArrayField("tokens", indices);
    w.field("head", span.headTokenIndex());
    w.field("contiguous", span.isContiguous());
    w.stringArrayField("voice", voices);
    w.endObject();
  }

  /** Computes cumulative derived lemmas per group index {@code 0..groupCount-1}. */
  private static String[] computeGroupLemmas(SingleAnalysis analysis) {
    int gc = analysis.groupCount();
    String[] out = new String[gc];
    DictionaryItem item = analysis.getDictionaryItem();
    out[0] = item.root;
    if (gc > 1) {
      String previousStem = analysis.getGroup(0).surfaceForm();
      String bareStem = previousStem;
      if (previousStem.endsWith("ğ")
          && (item.root.endsWith("k") || item.root.endsWith("g"))) {
        bareStem = previousStem.substring(0, previousStem.length() - 1)
            + item.root.charAt(item.root.length() - 1);
      }
      for (int g = 1; g < gc; g++) {
        MorphemeGroup ig = analysis.getGroup(g);
        String surface = ig.getMorphemes().getFirst().surface;
        String lemma;
        if (!surface.isEmpty()) {
          lemma = previousStem + surface;
          if (surface.endsWith("ğ")) {
            lemma = lemma.substring(0, lemma.length() - 1) + "k";
          }
        } else {
          lemma = bareStem;
        }
        out[g] = lemma;
        if (g + 1 < gc) {
          String igSurf = ig.surfaceForm();
          if (!igSurf.isEmpty()) {
            previousStem = previousStem + igSurf;
            bareStem = igSurf.equals(surface) ? lemma : previousStem;
          }
        }
      }
    }
    return out;
  }

  private static Map<Integer, List<Integer>> indexMweIdsByWord(List<MweSpan> spans) {
    if (spans == null || spans.isEmpty()) {
      return Map.of();
    }
    Map<Integer, List<Integer>> map = new HashMap<>(spans.size() * 2);
    for (MweSpan span : spans) {
      for (int idx : span.tokenIndices()) {
        map.computeIfAbsent(idx, k -> new ArrayList<>(1)).add(span.id());
      }
    }
    return map;
  }

  /**
   * Locates {@code [start, end)} character offsets in {@code sentence} for each token, tolerating
   * quote/hyphen normalizations ({@code ’ -> '}, {@code '' -> "}, {@code – -> -}) and multi-word
   * merged tokens.
   */
  private static int[][] locateTokenOffsets(String sentence, List<SentenceWordAnalysis> words) {
    int n = words.size();
    int[] starts = new int[n];
    int[] ends = new int[n];
    Arrays.fill(starts, -1);
    Arrays.fill(ends, -1);
    if (sentence == null || sentence.isEmpty() || n == 0) {
      return new int[][]{starts, ends};
    }
    int sLen = sentence.length();
    int cursor = 0;
    for (int i = 0; i < n; i++) {
      String token = words.get(i).getWordAnalysis().getInput();
      if (token == null || token.isEmpty()) {
        continue;
      }
      for (int p = cursor; p < sLen; p++) {
        int end = matchTokenAt(sentence, p, token);
        if (end >= 0) {
          starts[i] = p;
          ends[i] = end;
          cursor = end;
          break;
        }
      }
    }
    return new int[][]{starts, ends};
  }

  private static int matchTokenAt(String sentence, int pos, String token) {
    int sLen = sentence.length();
    int tLen = token.length();
    int si = pos;
    for (int ti = 0; ti < tLen; ti++) {
      if (si >= sLen) {
        return -1;
      }
      char tc = token.charAt(ti);
      char sc = sentence.charAt(si);
      if (sc == tc) {
        si++;
      } else if (tc == ' ') {
        if (!Character.isWhitespace(sc)) {
          return -1;
        }
        while (si < sLen && Character.isWhitespace(sentence.charAt(si))) {
          si++;
        }
      } else if (tc == '"') {
        if (sc == '\'' && si + 1 < sLen && sentence.charAt(si + 1) == '\'') {
          si += 2;
        } else if (isNormalizedDoubleQuote(sc)) {
          si++;
        } else {
          return -1;
        }
      } else if (tc == '\'' && isNormalizedSingleQuote(sc)) {
        si++;
      } else if (tc == '-' && isNormalizedHyphen(sc)) {
        si++;
      } else {
        return -1;
      }
    }
    return si;
  }

  private static boolean isNormalizedDoubleQuote(char c) {
    return switch (c) {
      case '\u201C', '\u201D', '\u00BB', '\u00AB', '\u2033', '\u0093', '\u0094' -> true;
      default -> false;
    };
  }

  private static boolean isNormalizedSingleQuote(char c) {
    return switch (c) {
      case '\u0091', '\u0092', '\u2032', '\u00B4', '`', '\u2019', '\u2018' -> true;
      default -> false;
    };
  }

  private static boolean isNormalizedHyphen(char c) {
    return c == '\u0096' || c == '\u0097' || c == '\u2013' || c == '\u2014';
  }

  private static final class PrimaryPosShort {
    static final String UNK = "Unk";
  }

  /** Minimal RFC 8259 JSON writer supporting both compact single-line and 2-space pretty output. */
  private static final class JsonWriter {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final StringBuilder sb;
    private final boolean pretty;
    private int depth = 0;
    private boolean needsComma = false;

    JsonWriter(boolean pretty, int initialCapacity) {
      this.pretty = pretty;
      this.sb = new StringBuilder(initialCapacity);
    }

    void beginObject() {
      sb.append('{');
      depth++;
      needsComma = false;
    }

    void endObject() {
      depth--;
      if (pretty && needsComma) {
        sb.append('\n');
        indent();
      }
      sb.append('}');
      needsComma = true;
    }

    void beginArray() {
      sb.append('[');
      depth++;
      needsComma = false;
    }

    void endArray() {
      depth--;
      if (pretty && needsComma) {
        sb.append('\n');
        indent();
      }
      sb.append(']');
      needsComma = true;
    }

    void emptyArray() {
      sb.append("[]");
      needsComma = true;
    }

    void name(String key) {
      beforeEntry();
      writeEscapedString(sb, key);
      sb.append(pretty ? ": " : ":");
      needsComma = false;
    }

    void arrayElement() {
      beforeEntry();
      needsComma = false;
    }

    void field(String key, String value) {
      name(key);
      writeEscapedString(sb, value);
      needsComma = true;
    }

    void nullableField(String key, String value) {
      name(key);
      if (value == null) {
        sb.append("null");
      } else {
        writeEscapedString(sb, value);
      }
      needsComma = true;
    }

    void field(String key, int value) {
      name(key);
      sb.append(value);
      needsComma = true;
    }

    void field(String key, boolean value) {
      name(key);
      sb.append(value);
      needsComma = true;
    }

    void stringArrayField(String key, List<String> values) {
      name(key);
      sb.append('[');
      for (int i = 0, n = values.size(); i < n; i++) {
        if (i > 0) {
          sb.append(pretty ? ", " : ",");
        }
        writeEscapedString(sb, values.get(i));
      }
      sb.append(']');
      needsComma = true;
    }

    void intArrayField(String key, List<Integer> values) {
      name(key);
      sb.append('[');
      for (int i = 0, n = values.size(); i < n; i++) {
        if (i > 0) {
          sb.append(pretty ? ", " : ",");
        }
        sb.append(values.get(i));
      }
      sb.append(']');
      needsComma = true;
    }

    void intArrayField(String key, int[] values) {
      name(key);
      sb.append('[');
      for (int i = 0; i < values.length; i++) {
        if (i > 0) {
          sb.append(pretty ? ", " : ",");
        }
        sb.append(values[i]);
      }
      sb.append(']');
      needsComma = true;
    }

    private void beforeEntry() {
      if (needsComma) {
        sb.append(',');
      }
      if (pretty) {
        sb.append('\n');
        indent();
      }
    }

    private void indent() {
      for (int i = 0; i < depth; i++) {
        sb.append("  ");
      }
    }

    private static void writeEscapedString(StringBuilder out, String s) {
      if (s == null) {
        out.append("null");
        return;
      }
      out.append('"');
      for (int i = 0, len = s.length(); i < len; i++) {
        char c = s.charAt(i);
        switch (c) {
          case '"' -> out.append("\\\"");
          case '\\' -> out.append("\\\\");
          case '\b' -> out.append("\\b");
          case '\f' -> out.append("\\f");
          case '\n' -> out.append("\\n");
          case '\r' -> out.append("\\r");
          case '\t' -> out.append("\\t");
          default -> {
            if (c < 0x20) {
              out.append("\\u00").append(HEX[(c >> 4) & 0xF]).append(HEX[c & 0xF]);
            } else {
              out.append(c);
            }
          }
        }
      }
      out.append('"');
    }

    @Override
    public String toString() {
      return sb.toString();
    }
  }
}
