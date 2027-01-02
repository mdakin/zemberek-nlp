package zemberek.morphology.analysis.mwe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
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
  private final Map<String, List<Entry>> byVerbRoot;
  private final Map<String, Map<String, List<Entry>>> byVerbAndFinalSlot;
  private final Set<String> knownFinalSlotLemmas;

  private VerbalMweLexicon(List<Entry> rawEntries) {
    this.entries = canonicalizeEntries(rawEntries);
    var rootMap = new HashMap<String, List<Entry>>();
    var slotMap = new HashMap<String, Map<String, List<Entry>>>();
    var finalSlotSet = new HashSet<String>();
    for (var entry : this.entries) {
      rootMap.computeIfAbsent(entry.normalizedVerbRoot(), k -> new ArrayList<>()).add(entry);
      var finalLemma = entry.slots().getLast().normalizedLemma();
      finalSlotSet.add(finalLemma);
      slotMap
          .computeIfAbsent(entry.normalizedVerbRoot(), k -> new HashMap<>())
          .computeIfAbsent(finalLemma, k -> new ArrayList<>())
          .add(entry);
    }
    this.byVerbRoot = freezeSortedMap(rootMap);
    var frozenSlotMap = new HashMap<String, Map<String, List<Entry>>>(slotMap.size() * 2);
    for (var e : slotMap.entrySet()) {
      frozenSlotMap.put(e.getKey(), freezeSortedMap(e.getValue()));
    }
    this.byVerbAndFinalSlot = Map.copyOf(frozenSlotMap);
    this.knownFinalSlotLemmas = Set.copyOf(finalSlotSet);
  }

  /** Deduplicates repeated verb strings and {@link ComplementSlot} records across entries. */
  private static List<Entry> canonicalizeEntries(List<Entry> rawEntries) {
    if (rawEntries.isEmpty()) {
      return List.of();
    }
    var stringPool = new HashMap<String, String>(Math.min(rawEntries.size(), 4096));
    var slotPool = new HashMap<ComplementSlot, ComplementSlot>(Math.min(rawEntries.size(), 4096));
    Function<String, String> internStr = s -> {
      var existing = stringPool.putIfAbsent(s, s);
      return existing != null ? existing : s;
    };
    var out = new ArrayList<Entry>(rawEntries.size());
    for (var e : rawEntries) {
      var rawSlots = e.slots();
      var canonSlots = new ArrayList<ComplementSlot>(rawSlots.size());
      for (var s : rawSlots) {
        var normSlot = new ComplementSlot(
            internStr.apply(s.normalizedLemma()),
            s.requiredCase(),
            s.possConstraint(),
            s.allowPossessedAccOnNom());
        var existingSlot = slotPool.putIfAbsent(normSlot, normSlot);
        canonSlots.add(existingSlot != null ? existingSlot : normSlot);
      }
      var combined = canonSlots.size() == 1
          ? canonSlots.getFirst().normalizedLemma()
          : internStr.apply(e.combinedComplementStem());
      out.add(new Entry(
          e.lemma(),
          canonSlots,
          combined,
          internStr.apply(e.verbLemma()),
          internStr.apply(e.normalizedVerbLemma()),
          internStr.apply(e.normalizedVerbRoot()),
          e.type(),
          e.possFlex()));
    }
    return List.copyOf(out);
  }

  private static Map<String, List<Entry>> freezeSortedMap(Map<String, List<Entry>> source) {
    // Order longer complement sequences ahead of shorter ones per verb head.
    var frozen = new HashMap<String, List<Entry>>(source.size() * 2);
    for (var e : source.entrySet()) {
      List<Entry> list = e.getValue();
      if (list.size() > 1) {
        list.sort((a, b) -> Integer.compare(b.slots().size(), a.slots().size()));
      }
      frozen.put(e.getKey(), List.copyOf(list));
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
    if (entries.isEmpty()) {
      return List.of();
    }
    var matched = new ArrayList<Entry>();
    for (var entry : entries) {
      if (entry.normalizedVerbLemma().equals(normalizedVerbLemma)) {
        matched.add(entry);
      }
    }
    if (matched.size() > 1) {
      matched.sort((a, b) -> Integer.compare(b.slots().size(), a.slots().size()));
    }
    return List.copyOf(matched);
  }

  public List<Entry> getEntriesForVerbRoot(String normalizedVerbRoot) {
    return byVerbRoot.getOrDefault(normalizedVerbRoot, List.of());
  }

  public Map<String, List<Entry>> getEntriesByFinalSlotForVerbRoot(String normalizedVerbRoot) {
    return byVerbAndFinalSlot.getOrDefault(normalizedVerbRoot, Map.of());
  }

  public boolean hasVerbRoot(String normalizedVerbRoot) {
    return byVerbAndFinalSlot.containsKey(normalizedVerbRoot);
  }

  public boolean isKnownFinalSlotLemma(String normalizedStem) {
    return knownFinalSlotLemmas.contains(normalizedStem);
  }

  public int size() {
    return entries.size();
  }

  public boolean isEmpty() {
    return entries.isEmpty();
  }

  /**
   * Fast path for {@link MultiWordExpressionLexicon#normalizeToken(String, java.util.Locale)} under
   * {@link Turkish#LOCALE}: returns {@code token} as-is when already clean lowercase Turkish.
   */
  static String fastNormalizeTurkish(String token) {
    for (int i = 0, len = token.length(); i < len; i++) {
      char c = token.charAt(i);
      if ((c >= 'a' && c <= 'z') || c == ' ' || c == '-') {
        continue;
      }
      if (c != 'ç' && c != 'ğ' && c != 'ı' && c != 'ö' && c != 'ş' && c != 'ü') {
        return MultiWordExpressionLexicon.normalizeToken(token, Turkish.LOCALE);
      }
    }
    return token;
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
      var key = fastNormalizeTurkish(entry.lemma());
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
    var rawCitation = line.substring(0, open).trim();
    var citation = hasConsecutiveOrNonSpaceWhitespace(rawCitation)
        ? String.join(" ", WHITESPACE.split(rawCitation))
        : rawCitation;

    String compRaw = null;
    String verbRaw = null;
    String rootRaw = null;
    String defaultCaseSpec = "Nom";
    String mweRaw = "LVC";
    boolean possFlex = false;

    int pos = open + 1;
    while (pos < close) {
      int semi = line.indexOf(';', pos);
      int segEnd = (semi < 0 || semi > close) ? close : semi;
      int s = trimStart(line, pos, segEnd);
      int e = trimEnd(line, s, segEnd);
      if (s < e) {
        int colon = line.indexOf(':', s);
        if (colon <= s || colon >= e) {
          throw new LexiconException(
              "Malformed verbal MWE metadata '" + line.substring(s, e) + "' in: " + line);
        }
        int keyEnd = trimEnd(line, s, colon);
        int valStart = trimStart(line, colon + 1, e);
        String val = line.substring(valStart, e);
        int keyLen = keyEnd - s;
        if (keyLen == 4 && line.regionMatches(true, s, "comp", 0, 4)) {
          compRaw = val;
        } else if (keyLen == 4 && line.regionMatches(true, s, "verb", 0, 4)) {
          verbRaw = val;
        } else if (keyLen == 4 && line.regionMatches(true, s, "case", 0, 4)) {
          defaultCaseSpec = val;
        } else if (keyLen == 4 && line.regionMatches(true, s, "root", 0, 4)) {
          rootRaw = val;
        } else if (keyLen == 3 && line.regionMatches(true, s, "mwe", 0, 3)) {
          mweRaw = val;
        } else if (keyLen == 8 && line.regionMatches(true, s, "possflex", 0, 8)) {
          possFlex = Boolean.parseBoolean(val);
        }
      }
      pos = segEnd + 1;
    }

    if (compRaw == null || compRaw.isEmpty() || verbRaw == null || verbRaw.isEmpty()) {
      throw new LexiconException("Verbal MWE line missing Comp: or Verb: in: " + line);
    }

    var type = MweType.fromString(mweRaw);
    if (type == null || !type.isVerbalPredicate()) {
      throw new LexiconException("Verbal MWE type must be LVC or VID in: " + line);
    }

    var slots = parseSlots(compRaw, defaultCaseSpec, possFlex, line);
    String combinedComp;
    if (slots.size() == 1) {
      combinedComp = slots.getFirst().normalizedLemma();
    } else {
      var sb = new StringBuilder(compRaw.length());
      for (int i = 0; i < slots.size(); i++) {
        if (i > 0) {
          sb.append(' ');
        }
        sb.append(slots.get(i).normalizedLemma());
      }
      combinedComp = sb.toString();
    }

    var normVerbLemma = fastNormalizeTurkish(verbRaw);
    String normRoot;
    if (rootRaw != null && !rootRaw.isEmpty()) {
      normRoot = fastNormalizeTurkish(rootRaw);
    } else if (normVerbLemma.length() > 3
        && (normVerbLemma.endsWith("mak") || normVerbLemma.endsWith("mek"))) {
      normRoot = normVerbLemma.substring(0, normVerbLemma.length() - 3);
    } else {
      normRoot = normVerbLemma;
    }

    return new Entry(
        citation, slots, combinedComp, verbRaw, normVerbLemma, normRoot, type, possFlex);
  }

  private static boolean hasConsecutiveOrNonSpaceWhitespace(String s) {
    boolean prevSpace = false;
    for (int i = 0, len = s.length(); i < len; i++) {
      char c = s.charAt(i);
      if (c == ' ') {
        if (prevSpace) {
          return true;
        }
        prevSpace = true;
      } else if (Character.isWhitespace(c)) {
        return true;
      } else {
        prevSpace = false;
      }
    }
    return false;
  }

  private static int trimStart(String s, int from, int to) {
    while (from < to && s.charAt(from) <= ' ') {
      from++;
    }
    return from;
  }

  private static int trimEnd(String s, int from, int to) {
    while (to > from && s.charAt(to - 1) <= ' ') {
      to--;
    }
    return to;
  }

  /** Parses either single/multi-word preverbs or comma-separated multi-argument idiom slots. */
  private static List<ComplementSlot> parseSlots(
      String compRaw, String defaultCaseSpec, boolean possFlex, String line) {
    var slots = new ArrayList<ComplementSlot>(2);
    if (compRaw.indexOf(',') >= 0 || compRaw.indexOf(':') >= 0) {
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
    var trimmed = wordsPart.trim();
    if (trimmed.indexOf(' ') < 0 && !hasConsecutiveOrNonSpaceWhitespace(trimmed)) {
      out.add(buildSlot(fastNormalizeTurkish(trimmed), finalCaseSpec, possFlex, line));
      return;
    }
    var words = WHITESPACE.split(trimmed);
    for (int i = 0; i < words.length - 1; i++) {
      out.add(new ComplementSlot(fastNormalizeTurkish(words[i]), null, PossConstraint.NONE, false));
    }
    out.add(buildSlot(fastNormalizeTurkish(words[words.length - 1]), finalCaseSpec, possFlex, line));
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
