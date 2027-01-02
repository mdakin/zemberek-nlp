package zemberek.morphology.analysis.mwe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import zemberek.core.text.TextIO;
import zemberek.core.turkish.Turkish;
import zemberek.morphology.lexicon.LexiconException;
import zemberek.morphology.morphotactics.Morpheme;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

/**
 * Immutable lexicon of Layer-2 Turkish verbal multi-word expressions (Light-Verb Constructions
 * {@link MweType#LVC} and Verbal Idioms {@link MweType#VID}) parsed from {@code tr/lvc.dict} syntax.
 */
public final class VerbalMweLexicon {

  public static final String DEFAULT_LVC_RESOURCE = "tr/lvc.dict";

  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  /** Possessive constraint required on a verbal MWE's nominal complement slot. */
  public enum PossConstraint {
    /** Unpossessed complement required (e.g. {@code yardım etmek}). */
    NONE,
    /** 3rd-person singular compound/idiom marker required (e.g. {@code göz önünde bulundurmak}). */
    P3SG,
    /** Any possessive suffix required (e.g. {@code hoşuna gitmek}, {@code hoşuma gitti}). */
    ANY_REQUIRED,
    /** Bare or possessed allowed; permits differential {@code Acc} when possessed (e.g. {@code dikkat çekti} / {@code dikkatimi çekti}). */
    FLEXIBLE
  }

  public record ComplementSlot(
      String normalizedLemma,
      Morpheme requiredCase,
      PossConstraint possConstraint,
      boolean allowPossessedAccOnNom) {

    public ComplementSlot {
      Objects.requireNonNull(normalizedLemma, "normalizedLemma");
      Objects.requireNonNull(possConstraint, "possConstraint");
    }
  }

  public record Entry(
      String lemma,
      List<ComplementSlot> slots,
      String combinedComplementStem,
      String verbLemma,
      String normalizedVerbLemma,
      String normalizedVerbRoot,
      MweType type,
      boolean possFlex) {

    public Entry {
      Objects.requireNonNull(lemma, "lemma");
      slots = List.copyOf(Objects.requireNonNull(slots, "slots"));
      if (slots.isEmpty()) {
        throw new IllegalArgumentException("Verbal MWE requires at least 1 complement slot: " + lemma);
      }
      Objects.requireNonNull(combinedComplementStem, "combinedComplementStem");
      Objects.requireNonNull(verbLemma, "verbLemma");
      Objects.requireNonNull(normalizedVerbLemma, "normalizedVerbLemma");
      Objects.requireNonNull(normalizedVerbRoot, "normalizedVerbRoot");
      Objects.requireNonNull(type, "type");
    }
  }

  private static final class DefaultHolder {
    static final VerbalMweLexicon INSTANCE = loadDefault();

    private static VerbalMweLexicon loadDefault() {
      try {
        return loadFromResource(DEFAULT_LVC_RESOURCE);
      } catch (IOException e) {
        throw new IllegalStateException(
            "Cannot load default verbal MWE dictionary: " + DEFAULT_LVC_RESOURCE, e);
      }
    }
  }

  private final List<Entry> entries;
  private final Map<String, List<Entry>> byVerbLemma;
  private final Map<String, List<Entry>> byVerbRoot;

  private VerbalMweLexicon(List<Entry> entries) {
    this.entries = List.copyOf(entries);
    var lemmaMap = new HashMap<String, List<Entry>>();
    var rootMap = new HashMap<String, List<Entry>>();
    for (var entry : this.entries) {
      lemmaMap.computeIfAbsent(entry.normalizedVerbLemma(), k -> new ArrayList<>()).add(entry);
      rootMap.computeIfAbsent(entry.normalizedVerbRoot(), k -> new ArrayList<>()).add(entry);
    }
    this.byVerbLemma = freezeSortedMap(lemmaMap);
    this.byVerbRoot = freezeSortedMap(rootMap);
  }

  private static Map<String, List<Entry>> freezeSortedMap(Map<String, List<Entry>> source) {
    // Order longer complement sequences ahead of shorter ones per verb head.
    var frozen = new HashMap<String, List<Entry>>(source.size() * 2);
    for (var e : source.entrySet()) {
      e.getValue().sort((a, b) -> Integer.compare(b.slots().size(), a.slots().size()));
      frozen.put(e.getKey(), List.copyOf(e.getValue()));
    }
    return Map.copyOf(frozen);
  }

  public static VerbalMweLexicon getDefault() {
    return DefaultHolder.INSTANCE;
  }

  public static VerbalMweLexicon empty() {
    return new VerbalMweLexicon(List.of());
  }

  public static VerbalMweLexicon loadFromResource(String resourcePath) throws IOException {
    return fromLines(TextIO.loadLinesFromResource(resourcePath, "##"));
  }

  public static VerbalMweLexicon loadFromFile(Path path) throws IOException {
    return fromLines(Files.readAllLines(path, StandardCharsets.UTF_8));
  }

  public static VerbalMweLexicon fromLines(String... lines) {
    return fromLines(Arrays.asList(lines));
  }

  public static VerbalMweLexicon fromLines(Iterable<String> lines) {
    return builder().addLines(lines).build();
  }

  public static Builder builder() {
    return new Builder();
  }

  public List<Entry> getEntries() {
    return entries;
  }

  public List<Entry> getEntriesForVerbLemma(String normalizedVerbLemma) {
    return byVerbLemma.getOrDefault(normalizedVerbLemma, List.of());
  }

  public List<Entry> getEntriesForVerbRoot(String normalizedVerbRoot) {
    return byVerbRoot.getOrDefault(normalizedVerbRoot, List.of());
  }

  public int size() {
    return entries.size();
  }

  public boolean isEmpty() {
    return entries.isEmpty();
  }

  public static final class Builder {
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public Builder addDefault() {
      for (var entry : getDefault().entries) {
        putIfAbsent(entry);
      }
      return this;
    }

    public Builder addFromResource(String resourcePath) throws IOException {
      return addLines(TextIO.loadLinesFromResource(resourcePath, "##"));
    }

    public Builder addFromFile(Path path) throws IOException {
      return addLines(Files.readAllLines(path, StandardCharsets.UTF_8));
    }

    public Builder addLines(String... lines) {
      return addLines(Arrays.asList(lines));
    }

    public Builder addLines(Iterable<String> lines) {
      for (var raw : lines) {
        if (raw == null) {
          continue;
        }
        var line = raw.trim();
        if (!line.isEmpty() && !line.startsWith("##")) {
          putIfAbsent(parseLine(line));
        }
      }
      return this;
    }

    public Builder addEntry(Entry entry) {
      putIfAbsent(Objects.requireNonNull(entry, "entry"));
      return this;
    }

    private void putIfAbsent(Entry entry) {
      var key = MultiWordExpressionLexicon.normalizeToken(entry.lemma(), Turkish.LOCALE);
      entries.putIfAbsent(key, entry);
    }

    public VerbalMweLexicon build() {
      return new VerbalMweLexicon(List.copyOf(entries.values()));
    }
  }

  /** Parses a single {@code tr/lvc.dict} line into an immutable {@link Entry}. */
  static Entry parseLine(String line) {
    int open = line.indexOf('[');
    int close = line.lastIndexOf(']');
    if (open <= 0 || close <= open) {
      throw new LexiconException("Verbal MWE line requires [Comp:...; Verb:...] metadata: " + line);
    }
    var citation = String.join(" ", WHITESPACE.split(line.substring(0, open).trim()));
    var metaStr = line.substring(open + 1, close).trim();
    var meta = new HashMap<String, String>();
    for (var part : metaStr.split(";")) {
      var chunk = part.trim();
      if (chunk.isEmpty()) {
        continue;
      }
      int colon = chunk.indexOf(':');
      if (colon <= 0) {
        throw new LexiconException("Malformed verbal MWE metadata '" + chunk + "' in: " + line);
      }
      meta.put(
          chunk.substring(0, colon).trim().toLowerCase(Locale.ENGLISH),
          chunk.substring(colon + 1).trim());
    }

    var compRaw = meta.get("comp");
    var verbRaw = meta.get("verb");
    if (compRaw == null || compRaw.isEmpty() || verbRaw == null || verbRaw.isEmpty()) {
      throw new LexiconException("Verbal MWE line missing Comp: or Verb: in: " + line);
    }

    boolean possFlex = Boolean.parseBoolean(meta.getOrDefault("possflex", "false"));
    var defaultCaseSpec = meta.getOrDefault("case", "Nom");
    var type = MweType.fromString(meta.getOrDefault("mwe", "LVC"));
    if (type == null || !type.isVerbalPredicate()) {
      throw new LexiconException("Verbal MWE type must be LVC or VID in: " + line);
    }

    var slots = parseSlots(compRaw, defaultCaseSpec, possFlex, line);
    var combinedComp = slots.stream()
        .map(ComplementSlot::normalizedLemma)
        .reduce((a, b) -> a + " " + b)
        .orElse("");

    var normVerbLemma = MultiWordExpressionLexicon.normalizeToken(verbRaw, Turkish.LOCALE);
    var rootRaw = meta.get("root");
    String normRoot;
    if (rootRaw != null && !rootRaw.isEmpty()) {
      normRoot = MultiWordExpressionLexicon.normalizeToken(rootRaw, Turkish.LOCALE);
    } else if (normVerbLemma.endsWith("mak") || normVerbLemma.endsWith("mek")) {
      normRoot = normVerbLemma.substring(0, normVerbLemma.length() - 3);
    } else {
      normRoot = normVerbLemma;
    }

    return new Entry(
        citation, slots, combinedComp, verbRaw, normVerbLemma, normRoot, type, possFlex);
  }

  /** Parses either single/multi-word preverbs or comma-separated multi-argument idiom slots. */
  private static List<ComplementSlot> parseSlots(
      String compRaw, String defaultCaseSpec, boolean possFlex, String line) {
    var slots = new ArrayList<ComplementSlot>();
    if (compRaw.contains(",") || compRaw.contains(":")) {
      for (var item : compRaw.split(",")) {
        var trimmed = item.trim();
        if (trimmed.isEmpty()) {
          continue;
        }
        int colon = trimmed.indexOf(':');
        String wordPart = colon > 0 ? trimmed.substring(0, colon).trim() : trimmed;
        String caseSpec = colon > 0 ? trimmed.substring(colon + 1).trim() : defaultCaseSpec;
        appendWordsWithFinalSpec(slots, wordPart, caseSpec, possFlex, line);
      }
    } else {
      appendWordsWithFinalSpec(slots, compRaw, defaultCaseSpec, possFlex, line);
    }
    if (slots.isEmpty()) {
      throw new LexiconException("Empty Comp: specification in: " + line);
    }
    return slots;
  }

  private static void appendWordsWithFinalSpec(
      List<ComplementSlot> out,
      String wordsPart,
      String finalCaseSpec,
      boolean possFlex,
      String line) {
    var words = WHITESPACE.split(wordsPart.trim());
    for (int i = 0; i < words.length - 1; i++) {
      var norm = MultiWordExpressionLexicon.normalizeToken(words[i], Turkish.LOCALE);
      out.add(new ComplementSlot(norm, null, PossConstraint.NONE, false));
    }
    var lastNorm = MultiWordExpressionLexicon.normalizeToken(words[words.length - 1], Turkish.LOCALE);
    out.add(buildSlot(lastNorm, finalCaseSpec, possFlex, line));
  }

  private static ComplementSlot buildSlot(
      String normLemma, String caseSpec, boolean possFlex, String line) {
    String caseName = caseSpec;
    PossConstraint poss = possFlex ? PossConstraint.FLEXIBLE : PossConstraint.NONE;
    if (caseSpec.startsWith("P3sg+")) {
      caseName = caseSpec.substring("P3sg+".length());
      poss = possFlex ? PossConstraint.FLEXIBLE : PossConstraint.P3SG;
    } else if (caseSpec.startsWith("Poss+")) {
      caseName = caseSpec.substring("Poss+".length());
      poss = PossConstraint.ANY_REQUIRED;
    }

    Morpheme reqCase = switch (caseName) {
      case "Nom" -> null;
      case "Acc" -> TurkishMorphotactics.acc;
      case "Dat" -> TurkishMorphotactics.dat;
      case "Loc" -> TurkishMorphotactics.loc;
      case "Abl" -> TurkishMorphotactics.abl;
      case "Ins" -> TurkishMorphotactics.ins;
      case "Gen" -> TurkishMorphotactics.gen;
      case "Equ" -> TurkishMorphotactics.equ;
      default -> throw new LexiconException(
          "Unsupported Case '" + caseSpec + "' in verbal MWE line: " + line);
    };

    // Differential object marking for flexible nominal LVCs ("dikkat çekti" vs. "dikkatimi çekti").
    boolean allowPossAcc = possFlex && (reqCase == null || reqCase == TurkishMorphotactics.acc);
    if (possFlex && caseSpec.equals("Poss+Acc")) {
      poss = PossConstraint.FLEXIBLE;
      reqCase = null;
    }
    return new ComplementSlot(normLemma, reqCase, poss, allowPossAcc);
  }
}
