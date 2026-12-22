package zemberek.morphology.analysis.mwe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import zemberek.core.text.TextUtil;
import zemberek.core.turkish.PrimaryPos;
import zemberek.core.turkish.RootAttribute;
import zemberek.core.turkish.SecondaryPos;
import zemberek.core.turkish.Turkish;
import zemberek.core.turkish.TurkishAlphabet;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.RuleBasedAnalyzer;
import zemberek.morphology.analysis.SingleAnalysis;
import zemberek.morphology.analysis.StemTransitions;
import zemberek.morphology.analysis.WordAnalysis;
import zemberek.morphology.lexicon.DictionaryItem;
import zemberek.morphology.lexicon.RootLexicon;
import zemberek.morphology.morphotactics.StemTransition;
import zemberek.morphology.morphotactics.TurkishMorphotactics;
import zemberek.tokenization.Token;

/**
 * Thread-safe sentence-level Multi-Word Expression (MWE) analyzer.
 *
 * <p>Compiles a {@link MultiWordExpressionLexicon} into an immutable prefix Trie of precomputed
 * {@link StemTransition}s without mutating the shared {@link RootLexicon}. Supports:
 * <ul>
 *   <li>Longest-match Trie lookup with full Turkish suffix/derivation analysis on the head token
 *       ({@code CompoundP3sg}, {@code ImplicitPlural}, {@code NoVoicing}, {@code Pr:...},
 *       apostrophes, and diacritic-tolerant matching).</li>
 *   <li>Hyphenated 2-word MWE tokens (e.g. {@code "Runge-Kutta'nın"}).</li>
 *   <li>Optional productive Turkish {@code m}-reduplication (e.g. {@code "kitap mitaplar"},
 *       {@code "kitap mitabı"}).</li>
 * </ul>
 */
public final class MultiWordExpressionAnalyzer {

  private static final TurkishAlphabet ALPHABET = TurkishAlphabet.INSTANCE;

  private record CompiledEntry(
      MultiWordExpression mwe,
      Locale locale,
      List<StemTransition> headTransitions) {}

  private record PrefixMatch(int prefixLength, List<CompiledEntry> entries) {}

  private record SpanMatch(int tokenCount, WordAnalysis analysis) {}

  private static final class TrieNode {
    final Map<String, TrieNode> children = new HashMap<>();
    final List<CompiledEntry> entries = new ArrayList<>();
  }

  private final MultiWordExpressionLexicon mweLexicon;
  private final RuleBasedAnalyzer analyzer;
  private final StemTransitions stemTransitions;
  private final boolean ignoreDiacritics;
  private final boolean enableProductiveMReduplication;
  private final TrieNode trieRoot;

  public MultiWordExpressionAnalyzer(
      MultiWordExpressionLexicon mweLexicon,
      TurkishMorphotactics morphotactics,
      RuleBasedAnalyzer analyzer,
      boolean ignoreDiacritics,
      boolean enableProductiveMReduplication) {
    this.mweLexicon = Objects.requireNonNull(mweLexicon, "mweLexicon");
    this.analyzer = Objects.requireNonNull(analyzer, "analyzer");
    this.stemTransitions = Objects.requireNonNull(morphotactics, "morphotactics").getStemTransitions();
    this.ignoreDiacritics = ignoreDiacritics;
    this.enableProductiveMReduplication = enableProductiveMReduplication;
    this.trieRoot = buildTrie(mweLexicon, morphotactics.getRootLexicon(), stemTransitions);
  }

  public MultiWordExpressionLexicon getMweLexicon() {
    return mweLexicon;
  }

  public boolean isProductiveMReduplicationEnabled() {
    return enableProductiveMReduplication;
  }

  /**
   * Analyzes a token sequence, merging recognized MWE spans into unified {@link WordAnalysis}
   * items and delegating non-MWE tokens to {@code morphology}.
   */
  public List<WordAnalysis> analyzeTokens(List<Token> tokens, TurkishMorphology morphology) {
    if (tokens == null || tokens.isEmpty()) {
      return List.of();
    }
    var result = new ArrayList<WordAnalysis>(tokens.size());
    for (int i = 0, n = tokens.size(); i < n; ) {
      var span = matchAt(tokens, i, morphology);
      if (span != null) {
        result.add(span.analysis());
        i += span.tokenCount();
      } else {
        result.add(morphology.analyze(tokens.get(i)));
        i++;
      }
    }
    return result;
  }

  /**
   * Analyzes an entire token list as a single MWE span (used by {@code morphology.analyze(String)}).
   * Returns {@code null} unless the MWE covers every token in {@code tokens}.
   */
  public WordAnalysis analyzeSingleExpression(List<Token> tokens, TurkishMorphology morphology) {
    if (tokens == null || tokens.isEmpty()) {
      return null;
    }
    var span = matchAt(tokens, 0, morphology);
    return (span != null && span.tokenCount() == tokens.size()) ? span.analysis() : null;
  }

  private SpanMatch matchAt(List<Token> tokens, int index, TurkishMorphology morphology) {
    var dictMatch = matchLongestDictionaryMwe(tokens, index);
    if (dictMatch != null) {
      return dictMatch;
    }
    var hyphenMatch = tryHyphenatedMwe(tokens.get(index));
    if (hyphenMatch != null) {
      return new SpanMatch(1, hyphenMatch);
    }
    if (enableProductiveMReduplication && index + 1 < tokens.size()) {
      var redupMatch = tryProductiveMReduplication(tokens.get(index), tokens.get(index + 1), morphology);
      if (redupMatch != null) {
        return new SpanMatch(2, redupMatch);
      }
    }
    return null;
  }

  private SpanMatch matchLongestDictionaryMwe(List<Token> tokens, int startIdx) {
    if (mweLexicon.isEmpty() || startIdx + 1 >= tokens.size()) {
      return null;
    }
    int maxPrefixLen = Math.min(mweLexicon.getMaxTokenCount() - 1, tokens.size() - startIdx - 1);
    var prefixMatches = new ArrayList<PrefixMatch>(maxPrefixLen);

    var node = trieRoot;
    for (int offset = 0; offset < maxPrefixLen; offset++) {
      var tok = tokens.get(startIdx + offset);
      if (!isWordLike(tok)) {
        break;
      }
      node = stepTrie(node, tok.getText());
      if (node == null) {
        break;
      }
      if (!node.entries.isEmpty()) {
        prefixMatches.add(new PrefixMatch(offset + 1, node.entries));
      }
    }

    for (var match : prefixMatches.reversed()) {
      var headToken = tokens.get(startIdx + match.prefixLength());
      if (!isWordLike(headToken)) {
        continue;
      }
      var analyses = analyzeCandidates(match.entries(), headToken.getText());
      if (!analyses.isEmpty()) {
        int spanLen = match.prefixLength() + 1;
        var surface = tokens.subList(startIdx, startIdx + spanLen).stream()
            .map(Token::getText)
            .collect(Collectors.joining(" "));
        var normalized = normalizeDisplay(surface, displayLocaleFor(analyses));
        return new SpanMatch(spanLen, new WordAnalysis(surface, normalized, analyses));
      }
    }
    return null;
  }

  /**
   * Matches a single hyphenated token (e.g. {@code "Runge-Kutta'nın"}) against 2-word MWEs.
   */
  public WordAnalysis tryHyphenatedMwe(Token token) {
    if (mweLexicon.isEmpty()) {
      return null;
    }
    var text = token.getText();
    int dash = text.indexOf('-');
    if (dash <= 0 || dash >= text.length() - 1 || text.indexOf('-', dash + 1) >= 0) {
      return null;
    }
    var left = text.substring(0, dash);
    var node = stepTrie(trieRoot, left);
    if (node == null || node.entries.isEmpty()) {
      return null;
    }
    var right = text.substring(dash + 1);
    var analyses = analyzeCandidates(node.entries, right);
    if (analyses.isEmpty()) {
      return null;
    }
    var normalized = normalizeDisplay(left + " " + right, displayLocaleFor(analyses));
    return new WordAnalysis(text, normalized, analyses);
  }

  private List<SingleAnalysis> analyzeCandidates(List<CompiledEntry> candidates, String headSurface) {
    var combined = new LinkedHashSet<SingleAnalysis>();
    for (var entry : candidates) {
      var headAnalyses = analyzeHeadText(headSurface, entry.locale(), entry.headTransitions());
      for (var headAnalysis : headAnalyses) {
        var fullStem = entry.mwe().normalizedPrefix() + " " + headAnalysis.getStem();
        combined.add(headAnalysis.copyFor(entry.mwe().fullItem(), fullStem));
      }
    }
    return combined.isEmpty() ? List.of() : List.copyOf(combined);
  }

  private List<SingleAnalysis> analyzeHeadText(
      String headText, Locale locale, List<StemTransition> candidates) {
    var normalized = TextUtil.normalizeApostrophes(headText.toLowerCase(locale));
    var withoutDots = normalized.replace(".", "");
    if (!withoutDots.isEmpty()) {
      normalized = withoutDots;
    }
    if (normalized.isEmpty()) {
      return List.of();
    }
    if (!ALPHABET.containsApostrophe(normalized)) {
      return analyzer.analyzeWithCandidates(normalized, candidates);
    }

    var normQuote = ALPHABET.normalizeApostrophe(normalized);
    int quoteIdx = normQuote.lastIndexOf('\'');
    if (quoteIdx <= 0 || quoteIdx == normQuote.length() - 1) {
      return List.of();
    }
    var stemPart = ALPHABET.normalizeCircumflex(normQuote.substring(0, quoteIdx).replace("'", ""));
    var withoutQuote = normQuote.replace("'", "");
    return analyzer.analyzeWithCandidates(withoutQuote, candidates).stream()
        .filter(a -> isValidApostropheHeadParse(a, stemPart))
        .toList();
  }

  private boolean isValidApostropheHeadParse(SingleAnalysis analysis, String expectedStem) {
    if (analysis.getDictionaryItem().primaryPos != PrimaryPos.Noun) {
      return false;
    }
    if (analysis.containsMorpheme(TurkishMorphotactics.p3sg)) {
      return true;
    }
    return ignoreDiacritics
        ? ALPHABET.equalsIgnoreDiacritics(analysis.getStem(), expectedStem)
        : analysis.getStem().equals(expectedStem);
  }

  /**
   * Rule-based productive Turkish {@code m}-reduplication ({@code kitap mitaplar}, {@code kitap mitabı},
   * {@code ekmek mekmekten}, {@code şehir mehri}) when the second word is not in the standard lexicon.
   */
  private WordAnalysis tryProductiveMReduplication(
      Token firstToken, Token secondToken, TurkishMorphology morphology) {
    if (firstToken.getType() != Token.Type.Word || secondToken.getType() != Token.Type.Word) {
      return null;
    }
    var first = MultiWordExpressionLexicon.normalizeToken(firstToken.getText());
    var second = MultiWordExpressionLexicon.normalizeToken(secondToken.getText());
    if (first.length() < 3 || first.charAt(0) == 'm' || !second.startsWith("m")) {
      return null;
    }

    var echoStem = ALPHABET.isVowel(first.charAt(0)) ? "m" + first : "m" + first.substring(1);
    if (!matchesEchoPrefix(second, echoStem)) {
      return null;
    }
    // Do not swallow real Turkish dictionary words (e.g. "araba maraba"), while ignoring
    // uncapitalized ProperNoun/Abbreviation noise (e.g. "Mehr" blocking lowercase "şehir mehri").
    if (isKnownLexiconWord(second, secondToken.getText())) {
      return null;
    }

    var firstAnalysis = morphology.analyze(firstToken);
    if (!firstAnalysis.isCorrect()) {
      return null;
    }

    var results = new LinkedHashSet<SingleAnalysis>();
    for (var baseParse : firstAnalysis) {
      if (!isEligibleMRedupBase(baseParse)) {
        continue;
      }
      var baseItem = baseParse.getDictionaryItem();
      var attrs = sanitizeEchoAttributes(baseItem.attributes);

      var echoHead = new DictionaryItem(
          echoStem, echoStem, echoStem, baseItem.primaryPos, SecondaryPos.None, attrs);
      var echoParses = analyzer.analyzeWithCandidates(second, stemTransitions.generate(echoHead));
      if (echoParses.isEmpty()) {
        continue;
      }

      var fullLemma = baseItem.lemma + " " + echoStem;
      var fullRoot = baseItem.root + " " + echoStem;
      var fullItem = new DictionaryItem(
          fullLemma, fullRoot, fullRoot, baseItem.primaryPos, SecondaryPos.None, EnumSet.copyOf(attrs));
      for (var ep : echoParses) {
        results.add(ep.copyFor(fullItem, first + " " + ep.getStem()));
      }
    }

    return results.isEmpty()
        ? null
        : new WordAnalysis(
            firstToken.getText() + " " + secondToken.getText(),
            first + " " + second,
            List.copyOf(results));
  }

  private boolean matchesEchoPrefix(String second, String echoStem) {
    if (second.length() < echoStem.length()) {
      return false;
    }
    // Allow final consonant voicing (mitap -> mitabı) or last-vowel drop (mehir -> mehri).
    var requiredPrefix = echoStem.substring(0, Math.max(2, echoStem.length() - 2));
    return ignoreDiacritics
        ? ALPHABET.startsWithIgnoreDiacritics(second, requiredPrefix)
        : second.startsWith(requiredPrefix);
  }

  private boolean isKnownLexiconWord(String normalizedSecond, String rawSecond) {
    boolean capitalized = !rawSecond.isEmpty() && Character.isUpperCase(rawSecond.charAt(0));
    for (var parse : analyzer.analyze(normalizedSecond)) {
      var sec = parse.getDictionaryItem().secondaryPos;
      if (capitalized || (sec != SecondaryPos.ProperNoun && sec != SecondaryPos.Abbreviation)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isEligibleMRedupBase(SingleAnalysis parse) {
    var item = parse.getDictionaryItem();
    return !item.isUnknown()
        && !item.hasAttribute(RootAttribute.Runtime)
        && item.secondaryPos == SecondaryPos.None
        && (item.primaryPos == PrimaryPos.Noun || item.primaryPos == PrimaryPos.Adjective)
        && !parse.hasEnding();
  }

  private static EnumSet<RootAttribute> sanitizeEchoAttributes(EnumSet<RootAttribute> source) {
    var attrs = EnumSet.copyOf(source);
    attrs.remove(RootAttribute.CompoundP3sg);
    attrs.remove(RootAttribute.CompoundP3sgRoot);
    attrs.remove(RootAttribute.Dummy);
    attrs.add(RootAttribute.Runtime);
    return attrs;
  }

  private TrieNode buildTrie(
      MultiWordExpressionLexicon lexicon,
      RootLexicon mainLexicon,
      StemTransitions transitions) {
    var root = new TrieNode();
    for (var mwe : lexicon.getEntries()) {
      var node = root;
      for (var prefix : mwe.prefixTokens()) {
        node = node.children.computeIfAbsent(trieKey(prefix), k -> new TrieNode());
      }
      var locale = mwe.fullItem().hasAttribute(RootAttribute.LocaleEn)
          ? Locale.ENGLISH
          : Turkish.LOCALE;
      var headTransitions = buildHeadTransitions(mwe, mainLexicon, transitions);
      node.entries.add(new CompiledEntry(mwe, locale, headTransitions));
    }
    return root;
  }

  private static List<StemTransition> buildHeadTransitions(
      MultiWordExpression mwe, RootLexicon mainLexicon, StemTransitions transitions) {
    var list = new ArrayList<>(transitions.generate(mwe.headItem()));
    if (mwe.hasCompoundP3sg()) {
      list.addAll(transitions.generate(buildCompoundDummyHead(mwe, mainLexicon)));
    }
    return List.copyOf(list);
  }

  private static DictionaryItem buildCompoundDummyHead(
      MultiWordExpression mwe, RootLexicon mainLexicon) {
    var root = mwe.headRoot();
    var attrs = EnumSet.noneOf(RootAttribute.class);
    var refNoun = findBaseNoun(mainLexicon, root);
    if (refNoun != null) {
      attrs.addAll(refNoun.attributes);
    } else {
      MultiWordExpressionLexicon.inferHeadVoicing(root, PrimaryPos.Noun, SecondaryPos.None, attrs);
    }
    // Match TurkishDictionaryLoader: compound dummy roots only precede consonant-initial suffixes.
    attrs.remove(RootAttribute.Voicing);
    attrs.add(RootAttribute.CompoundP3sgRoot);
    attrs.add(RootAttribute.Dummy);

    var dummy = new DictionaryItem(root, root, root, PrimaryPos.Noun, SecondaryPos.None, attrs);
    dummy.setReferenceItem(mwe.headItem());
    return dummy;
  }

  private static DictionaryItem findBaseNoun(RootLexicon mainLexicon, String root) {
    if (mainLexicon == null || mainLexicon.isEmpty()) {
      return null;
    }
    return mainLexicon.getMatchingItems(root).stream()
        .filter(item -> item.primaryPos == PrimaryPos.Noun && item.secondaryPos == SecondaryPos.None)
        .min(Comparator.comparingInt(item -> item.index))
        .orElse(null);
  }

  private TrieNode stepTrie(TrieNode node, String rawToken) {
    var trKey = trieKey(MultiWordExpressionLexicon.normalizeToken(rawToken, Turkish.LOCALE));
    var next = node.children.get(trKey);
    if (next == null) {
      var enKey = trieKey(MultiWordExpressionLexicon.normalizeToken(rawToken, Locale.ENGLISH));
      if (!enKey.equals(trKey)) {
        next = node.children.get(enKey);
      }
    }
    return next;
  }

  private String trieKey(String normalizedToken) {
    return ignoreDiacritics ? ALPHABET.toAscii(normalizedToken) : normalizedToken;
  }

  private static boolean isWordLike(Token token) {
    return switch (token.getType()) {
      case Word, WordWithSymbol, WordAlphanumerical -> true;
      default -> false;
    };
  }

  private static Locale displayLocaleFor(List<SingleAnalysis> analyses) {
    return analyses.getFirst().getDictionaryItem().hasAttribute(RootAttribute.LocaleEn)
        ? Locale.ENGLISH
        : Turkish.LOCALE;
  }

  private static String normalizeDisplay(String text, Locale locale) {
    return ALPHABET.normalizeCircumflex(TextUtil.normalizeApostrophes(text.toLowerCase(locale)));
  }
}
