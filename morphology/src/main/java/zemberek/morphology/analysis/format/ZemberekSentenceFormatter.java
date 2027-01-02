package zemberek.morphology.analysis.format;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import zemberek.morphology.analysis.AnalysisFormatter;
import zemberek.morphology.analysis.AnalysisFormatters;
import zemberek.morphology.analysis.SentenceAnalysis;
import zemberek.morphology.analysis.SentenceWordAnalysis;
import zemberek.morphology.analysis.mwe.MweSpan;

/**
 * Native Zemberek sentence-level formatter that serializes {@link SentenceAnalysis} with 0-based
 * token indices, disambiguated morphological analyses, and stand-off {@link MweSpan} annotations.
 *
 * <pre>
 * # text = Saçına fön çektirdi.
 * # mwe 1 = LVC "fön çekmek" voice=Caus tokens=[1,2] head=2
 * 0	Saçına	[saç:Noun] saç:Noun+A3sg+ı:P3sg+na:Dat	*
 * 1	fön	[fön:Noun] fön:Noun+A3sg	1:LVC
 * 2	çektirdi	[çekmek:Verb] çek:Verb|tir:Caus→Verb+di:Past+A3sg	1
 * 3	.	[.:Punc] .:Punc	*
 * </pre>
 */
public final class ZemberekSentenceFormatter {

  public static final ZemberekSentenceFormatter DEFAULT =
      builder().wordFormatter(AnalysisFormatters.DEFAULT).build();

  public static final ZemberekSentenceFormatter LEXICAL =
      builder().wordFormatter(AnalysisFormatters.DEFAULT_LEXICAL).build();

  private final AnalysisFormatter wordFormatter;
  private final boolean includeHeader;
  private final boolean includeMweColumn;

  private ZemberekSentenceFormatter(Builder builder) {
    this.wordFormatter = Objects.requireNonNull(builder.wordFormatter, "wordFormatter");
    this.includeHeader = builder.includeHeader;
    this.includeMweColumn = builder.includeMweColumn;
  }

  public static ZemberekSentenceFormatter of(AnalysisFormatter wordFormatter) {
    if (wordFormatter == AnalysisFormatters.DEFAULT) {
      return DEFAULT;
    }
    if (wordFormatter == AnalysisFormatters.DEFAULT_LEXICAL) {
      return LEXICAL;
    }
    return builder().wordFormatter(wordFormatter).build();
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private AnalysisFormatter wordFormatter = AnalysisFormatters.DEFAULT;
    private boolean includeHeader = true;
    private boolean includeMweColumn = true;

    private Builder() {}

    public Builder wordFormatter(AnalysisFormatter wordFormatter) {
      this.wordFormatter = Objects.requireNonNull(wordFormatter, "wordFormatter");
      return this;
    }

    public Builder includeHeader(boolean includeHeader) {
      this.includeHeader = includeHeader;
      return this;
    }

    public Builder includeMweColumn(boolean includeMweColumn) {
      this.includeMweColumn = includeMweColumn;
      return this;
    }

    public ZemberekSentenceFormatter build() {
      return new ZemberekSentenceFormatter(this);
    }
  }

  public String formatSentence(SentenceAnalysis sentenceAnalysis) {
    return formatSentence(null, sentenceAnalysis);
  }

  public String formatSentence(String sentId, SentenceAnalysis sentenceAnalysis) {
    Objects.requireNonNull(sentenceAnalysis, "sentenceAnalysis");
    List<SentenceWordAnalysis> words = sentenceAnalysis.getWordAnalyses();
    List<MweSpan> mweSpans = sentenceAnalysis.getMweSpans();

    StringBuilder sb = new StringBuilder(words.size() * 56 + mweSpans.size() * 64 + 48);
    if (includeHeader) {
      if (sentId != null && !sentId.isEmpty()) {
        sb.append("# sent_id = ").append(sanitizeLine(sentId)).append('\n');
      }
      String text = sentenceAnalysis.getSentence();
      if (text != null && !text.isEmpty()) {
        sb.append("# text = ").append(sanitizeLine(text)).append('\n');
      }
      for (MweSpan span : mweSpans) {
        appendMweHeaderLine(sb, span);
      }
    }

    Map<Integer, List<MweSpan>> mweByWord =
        includeMweColumn ? indexMweSpansByWord(mweSpans) : Map.of();

    for (int i = 0, n = words.size(); i < n; i++) {
      if (i > 0) {
        sb.append('\n');
      }
      SentenceWordAnalysis swa = words.get(i);
      sb.append(i)
          .append('\t')
          .append(sanitizeCell(swa.getWordAnalysis().getInput()))
          .append('\t')
          .append(wordFormatter.format(swa.getBestAnalysis()));
      if (includeMweColumn) {
        sb.append('\t');
        List<MweSpan> wordSpans = mweByWord.get(i);
        if (wordSpans == null || wordSpans.isEmpty()) {
          sb.append('*');
        } else {
          appendMweColumnTag(sb, wordSpans, i);
        }
      }
    }
    return sb.toString();
  }

  public String formatSentences(List<SentenceAnalysis> sentences) {
    Objects.requireNonNull(sentences, "sentences");
    if (sentences.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder(sentences.size() * 240);
    for (int i = 0, n = sentences.size(); i < n; i++) {
      if (i > 0) {
        sb.append("\n\n");
      }
      String sentId = n > 1 ? String.valueOf(i + 1) : null;
      sb.append(formatSentence(sentId, sentences.get(i)));
    }
    return sb.toString();
  }

  private static void appendMweHeaderLine(StringBuilder sb, MweSpan span) {
    sb.append("# mwe ")
        .append(span.id())
        .append(" = ")
        .append(span.type().getStringForm())
        .append(" \"")
        .append(escapeQuoted(span.lemma()))
        .append('"');
    if (!span.voiceDerivations().isEmpty()) {
      String voice = span.voiceDerivations().stream()
          .map(m -> m.id)
          .collect(Collectors.joining("+"));
      sb.append(" voice=").append(voice);
    }
    sb.append(" tokens=[");
    int[] indices = span.tokenIndices();
    for (int i = 0; i < indices.length; i++) {
      if (i > 0) {
        sb.append(',');
      }
      sb.append(indices[i]);
    }
    sb.append("] head=").append(span.headTokenIndex()).append('\n');
  }

  private static void appendMweColumnTag(StringBuilder sb, List<MweSpan> wordSpans, int wordIdx) {
    for (int i = 0, size = wordSpans.size(); i < size; i++) {
      if (i > 0) {
        sb.append(';');
      }
      MweSpan span = wordSpans.get(i);
      sb.append(span.id());
      if (span.firstTokenIndex() == wordIdx) {
        sb.append(':').append(span.type().getStringForm());
      }
    }
  }

  private static Map<Integer, List<MweSpan>> indexMweSpansByWord(List<MweSpan> spans) {
    if (spans == null || spans.isEmpty()) {
      return Map.of();
    }
    Map<Integer, List<MweSpan>> map = new HashMap<>(spans.size() * 2);
    for (MweSpan span : spans) {
      for (int idx : span.tokenIndices()) {
        map.computeIfAbsent(idx, k -> new ArrayList<>(1)).add(span);
      }
    }
    return map;
  }

  private static String sanitizeLine(String s) {
    return s.replace("\r", " ").replace("\n", " ");
  }

  private static String sanitizeCell(String s) {
    return s.replace("\t", " ").replace("\r", " ").replace("\n", " ");
  }

  private static String escapeQuoted(String s) {
    return sanitizeLine(s).replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
