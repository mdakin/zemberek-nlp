package zemberek.morphology.analysis.mwe;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import zemberek.core.turkish.PrimaryPos;
import zemberek.core.turkish.RootAttribute;
import zemberek.morphology.analysis.SentenceWordAnalysis;
import zemberek.morphology.analysis.SingleAnalysis;
import zemberek.morphology.analysis.SingleAnalysis.MorphemeData;
import zemberek.morphology.analysis.SingleAnalysis.MorphemeGroup;
import zemberek.morphology.analysis.WordAnalysis;
import zemberek.morphology.analysis.mwe.VerbalMweLexicon.ComplementSlot;
import zemberek.morphology.analysis.mwe.VerbalMweLexicon.Entry;
import zemberek.morphology.analysis.mwe.VerbalMweLexicon.PossConstraint;
import zemberek.morphology.morphotactics.Morpheme;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

/**
 * Post-disambiguation Layer-2 recognizer for Turkish Light-Verb Constructions ({@link MweType#LVC})
 * and Verbal Idioms ({@link MweType#VID}).
 */
public final class VerbalMweAnalyzer {

  /** Maximum token lookback before a verb head within the same clause. */
  private static final int MAX_CLAUSE_LOOKBACK = 8;

  /** Bounded cache capacity for token surface -> matching final-slot complement stems. */
  private static final int DEFAULT_STEM_CACHE_MAX_SIZE = 8_192;
  private static final int DEFAULT_STEM_CACHE_INITIAL_CAPACITY = 256;

  private static final String[] EMPTY_STRINGS = new String[0];

  private static final Set<String> CLAUSE_BARRIER_PUNC = Set.of(",", ";", ":", "—", "–");

  private static final Set<Morpheme> VOICE_MORPHEMES = Set.of(
      TurkishMorphotactics.caus,
      TurkishMorphotactics.pass,
      TurkishMorphotactics.recip,
      TurkishMorphotactics.reflex,
      TurkishMorphotactics.able);

  private record VerbCandidate(String normalizedVerbRoot, List<Morpheme> voiceDerivations) {}

  private final VerbalMweLexicon lexicon;
  private final Cache<String, String[]> stemCache;

  public VerbalMweAnalyzer(VerbalMweLexicon lexicon) {
    this(lexicon, DEFAULT_STEM_CACHE_MAX_SIZE);
  }

  public VerbalMweAnalyzer(VerbalMweLexicon lexicon, int maxStemCacheSize) {
    this.lexicon = Objects.requireNonNull(lexicon, "lexicon");
    this.stemCache = maxStemCacheSize > 0
        ? Caffeine.newBuilder()
            .initialCapacity(Math.min(DEFAULT_STEM_CACHE_INITIAL_CAPACITY, maxStemCacheSize))
            .maximumSize(maxStemCacheSize)
            .build()
        : null;
  }

  public VerbalMweLexicon getLexicon() {
    return lexicon;
  }

  /** Scans disambiguated sentence tokens left-to-right and returns unnumbered Layer-2 {@link MweSpan} candidates. */
  public List<MweSpan> findCandidateSpans(List<SentenceWordAnalysis> words) {
    if (lexicon.isEmpty() || words == null || words.size() < 2) {
      return List.of();
    }

    int n = words.size();
    boolean[] consumedComplement = null;
    String[][] tokenStemCache = null;
    List<MweSpan> matches = null;

    for (int vIdx = 1; vIdx < n; vIdx++) {
      var verbCandidates = extractVerbCandidates(words.get(vIdx));
      if (verbCandidates.isEmpty()) {
        continue;
      }

      int clauseStart = findClauseWindowStart(words, vIdx);
      if (clauseStart >= vIdx) {
        continue;
      }

      if (consumedComplement == null) {
        consumedComplement = new boolean[n];
        tokenStemCache = new String[n][];
      }

      MweSpan bestForVerb =
          matchVerbAt(words, clauseStart, vIdx, verbCandidates, consumedComplement, tokenStemCache);
      if (bestForVerb != null) {
        for (int idx : bestForVerb.tokenIndices()) {
          if (idx != vIdx) {
            consumedComplement[idx] = true;
          }
        }
        if (matches == null) {
          matches = new ArrayList<>(2);
        }
        matches.add(bestForVerb);
      }
    }
    return matches == null ? List.of() : matches;
  }

  /** Finds the highest-priority lexicon entry matching {@code verbCandidates} at {@code vIdx}. */
  private MweSpan matchVerbAt(
      List<SentenceWordAnalysis> words,
      int clauseStart,
      int vIdx,
      List<VerbCandidate> verbCandidates,
      boolean[] consumedComplement,
      String[][] tokenStemCache) {
    for (var vc : verbCandidates) {
      Map<String, List<Entry>> byFinalSlot =
          lexicon.getEntriesByFinalSlotForVerbRoot(vc.normalizedVerbRoot());
      if (byFinalSlot.isEmpty()) {
        continue;
      }

      Entry singleCandidate = null;
      List<Entry> multiCandidates = null;

      for (int i = vIdx - 1; i >= clauseStart; i--) {
        if (consumedComplement[i]) {
          continue;
        }
        String[] stems = tokenStemCache[i];
        if (stems == null) {
          stems = resolveCandidateStems(words.get(i));
          tokenStemCache[i] = stems;
        }
        for (String stem : stems) {
          List<Entry> bucket = byFinalSlot.get(stem);
          if (bucket == null) {
            continue;
          }
          for (int b = 0, bs = bucket.size(); b < bs; b++) {
            Entry cand = bucket.get(b);
            if (singleCandidate == null && multiCandidates == null) {
              singleCandidate = cand;
            } else if (multiCandidates == null) {
              if (cand != singleCandidate) {
                multiCandidates = new ArrayList<>(4);
                multiCandidates.add(singleCandidate);
                multiCandidates.add(cand);
                singleCandidate = null;
              }
            } else if (!multiCandidates.contains(cand)) {
              multiCandidates.add(cand);
            }
          }
        }
      }

      if (singleCandidate != null) {
        int[] matchedIndices =
            matchEntrySlots(singleCandidate, words, clauseStart, vIdx, consumedComplement);
        if (matchedIndices != null) {
          return MweSpan.candidate(
              singleCandidate.type(),
              singleCandidate.lemma(),
              matchedIndices,
              vIdx,
              vc.voiceDerivations());
        }
      } else if (multiCandidates != null) {
        multiCandidates.sort((a, b) -> Integer.compare(b.slots().size(), a.slots().size()));
        for (int c = 0, cs = multiCandidates.size(); c < cs; c++) {
          Entry entry = multiCandidates.get(c);
          int[] matchedIndices =
              matchEntrySlots(entry, words, clauseStart, vIdx, consumedComplement);
          if (matchedIndices != null) {
            return MweSpan.candidate(
                entry.type(), entry.lemma(), matchedIndices, vIdx, vc.voiceDerivations());
          }
        }
      }
    }
    return null;
  }

  private String[] resolveCandidateStems(SentenceWordAnalysis swa) {
    var best = swa.getBestAnalysis();
    var wa = swa.getWordAnalysis();
    if (stemCache != null && !best.isMwe() && isCacheableWordAnalysis(wa)) {
      return stemCache.get(wa.getInput(), k -> computeCandidateStems(swa));
    }
    return computeCandidateStems(swa);
  }

  private static boolean isCacheableWordAnalysis(WordAnalysis wa) {
    if (!wa.isCorrect()) {
      return false;
    }
    List<SingleAnalysis> results = wa.getAnalysisResults();
    for (int i = 0, size = results.size(); i < size; i++) {
      SingleAnalysis a = results.get(i);
      if (a.isMwe() || a.isRuntime()) {
        return false;
      }
    }
    return true;
  }

  /** Extracts distinct normalized stems at {@code swa} that match known final complement lemmas. */
  private String[] computeCandidateStems(SentenceWordAnalysis swa) {
    List<String> matched = null;
    var best = swa.getBestAnalysis();
    if (best.isMwe()) {
      boolean isCompoundP3sg = best.getDictionaryItem().hasAttribute(RootAttribute.CompoundP3sg);
      matched = addMergedPreverbStems(matched, best.getDictionaryItem().root, isCompoundP3sg);
      matched = addMergedPreverbStems(matched, best.getStem(), isCompoundP3sg);
    }

    var wa = swa.getWordAnalysis();
    var waNorm = VerbalMweLexicon.fastNormalizeTurkish(wa.getNormalizedInput());
    if (waNorm.indexOf('\'') >= 0) {
      waNorm = waNorm.replace("'", "");
    }
    matched = addIfKnownFinalSlot(matched, waNorm);

    List<SingleAnalysis> analyses = wa.getAnalysisResults();
    for (int aIdx = 0, aSize = analyses.size(); aIdx < aSize; aIdx++) {
      SingleAnalysis analysis = analyses.get(aIdx);
      if (analysis.isUnknown()) {
        continue;
      }
      PrimaryPos pos = lastGroupPos(analysis);
      if (pos == PrimaryPos.Verb || pos == PrimaryPos.Punctuation) {
        continue;
      }
      if (!analysis.hasEnding()) {
        matched = addIfKnownFinalSlot(matched, VerbalMweLexicon.fastNormalizeTurkish(analysis.getStem()));
      }
      var item = analysis.getDictionaryItem();
      if (analysis.groupCount() == 1) {
        matched = addIfKnownFinalSlot(matched, VerbalMweLexicon.fastNormalizeTurkish(item.root));
        matched = addIfKnownFinalSlot(matched, VerbalMweLexicon.fastNormalizeTurkish(item.lemma));
      } else if (!hasCaseOrPossInEarlierGroups(analysis)) {
        var lemmas = analysis.getLemmas();
        if (!lemmas.isEmpty()) {
          matched =
              addIfKnownFinalSlot(matched, VerbalMweLexicon.fastNormalizeTurkish(lemmas.getLast()));
        }
        if (isPureZeroNominal(analysis)) {
          matched = addIfKnownFinalSlot(matched, VerbalMweLexicon.fastNormalizeTurkish(item.root));
          matched = addIfKnownFinalSlot(matched, VerbalMweLexicon.fastNormalizeTurkish(item.lemma));
        }
      }
    }
    return matched == null ? EMPTY_STRINGS : matched.toArray(EMPTY_STRINGS);
  }

  private List<String> addIfKnownFinalSlot(List<String> acc, String stem) {
    if (!lexicon.isKnownFinalSlotLemma(stem)) {
      return acc;
    }
    if (acc == null) {
      acc = new ArrayList<>(2);
      acc.add(stem);
      return acc;
    }
    if (!acc.contains(stem)) {
      acc.add(stem);
    }
    return acc;
  }

  private List<String> addMergedPreverbStems(
      List<String> acc, String raw, boolean isCompoundP3sg) {
    var norm = VerbalMweLexicon.fastNormalizeTurkish(raw);
    acc = addLastWordAndFull(acc, norm);
    if (isCompoundP3sg) {
      int len = norm.length();
      if (len > 2 && isTurkishHighVowel(norm.charAt(len - 1))) {
        String stripped1 = norm.substring(0, len - 1);
        acc = addLastWordAndFull(acc, stripped1);
        String devoiced = devoiceFinalStop(stripped1);
        if (devoiced != null) {
          acc = addLastWordAndFull(acc, devoiced);
        }
        if (len > 3 && norm.charAt(len - 2) == 's') {
          acc = addLastWordAndFull(acc, norm.substring(0, len - 2));
        }
      }
    }
    return acc;
  }

  private List<String> addLastWordAndFull(List<String> acc, String norm) {
    acc = addIfKnownFinalSlot(acc, norm);
    int sp = norm.lastIndexOf(' ');
    if (sp >= 0 && sp + 1 < norm.length()) {
      acc = addIfKnownFinalSlot(acc, norm.substring(sp + 1));
    }
    return acc;
  }

  private static boolean isTurkishHighVowel(char c) {
    return c == 'ı' || c == 'i' || c == 'u' || c == 'ü';
  }

  private static String devoiceFinalStop(String s) {
    if (s.isEmpty()) {
      return null;
    }
    char last = s.charAt(s.length() - 1);
    char repl = switch (last) {
      case 'ğ' -> 'k';
      case 'd' -> 't';
      case 'b' -> 'p';
      case 'c' -> 'ç';
      default -> 0;
    };
    return repl == 0 ? null : s.substring(0, s.length() - 1) + repl;
  }

  /** Bounds lookback so verbal complements never cross clause punctuation or an earlier finite verb. */
  private static int findClauseWindowStart(List<SentenceWordAnalysis> words, int verbIdx) {
    int minStart = Math.max(0, verbIdx - MAX_CLAUSE_LOOKBACK);
    for (int i = verbIdx - 1; i >= minStart; i--) {
      var best = words.get(i).getBestAnalysis();
      var primaryPos = best.getDictionaryItem().primaryPos;
      if (primaryPos == PrimaryPos.Punctuation
          && CLAUSE_BARRIER_PUNC.contains(words.get(i).getWordAnalysis().getInput())) {
        return i + 1;
      }
      if (primaryPos == PrimaryPos.Verb && lastGroupPos(best) == PrimaryPos.Verb) {
        return i + 1;
      }
    }
    return minStart;
  }

  /** Matches an entry's ordered complement slots within {@code [clauseStart, verbIdx)}. */
  private static int[] matchEntrySlots(
      Entry entry,
      List<SentenceWordAnalysis> words,
      int clauseStart,
      int verbIdx,
      boolean[] consumedComplement) {
    var slots = entry.slots();
    int k = slots.size();

    // Compatibility with MweMode.MERGE when Layer 1 already collapsed a compound preverb ("göz önünde").
    if (k >= 2) {
      var lastSlot = slots.getLast();
      for (int i = verbIdx - 1; i >= clauseStart; i--) {
        if (!consumedComplement[i]) {
          var best = words.get(i).getBestAnalysis();
          if (best.isMwe()
              && matchesMergedCompoundPreverb(entry.combinedComplementStem(), lastSlot, best)) {
            return new int[]{i, verbIdx};
          }
        }
      }
    }

    if (verbIdx - clauseStart < k) {
      return null;
    }

    int[] chosen = new int[k + 1];
    chosen[k] = verbIdx;
    int searchUpper = verbIdx - 1;
    for (int s = k - 1; s >= 0; s--) {
      var slot = slots.get(s);
      int found = -1;
      for (int i = searchUpper; i >= clauseStart + s; i--) {
        if (!consumedComplement[i] && matchesSlot(slot, words.get(i))) {
          found = i;
          break;
        }
      }
      if (found < 0) {
        return null;
      }
      chosen[s] = found;
      searchUpper = found - 1;
    }
    return chosen;
  }

  private static boolean matchesMergedCompoundPreverb(
      String expectedCombinedStem, ComplementSlot finalSlot, SingleAnalysis best) {
    var item = best.getDictionaryItem();
    boolean isCompound = item.hasAttribute(RootAttribute.CompoundP3sg);
    var itemRoot = VerbalMweLexicon.fastNormalizeTurkish(item.root);
    var stemNorm = VerbalMweLexicon.fastNormalizeTurkish(best.getStem());
    if (!matchesMergedStemVariant(itemRoot, expectedCombinedStem, isCompound)
        && !matchesMergedStemVariant(stemNorm, expectedCombinedStem, isCompound)) {
      return false;
    }
    var mds = best.getMorphemeDataList();
    int group0End = firstGroupEndIndex(best, mds);
    return matchesCaseAndPoss(finalSlot, mds, 0, group0End, isCompound);
  }

  private static boolean matchesMergedStemVariant(
      String actual, String expected, boolean isCompoundP3sg) {
    if (actual.equals(expected)) {
      return true;
    }
    if (!isCompoundP3sg) {
      return false;
    }
    int len = actual.length();
    if (len > 2 && isTurkishHighVowel(actual.charAt(len - 1))) {
      String stripped1 = actual.substring(0, len - 1);
      if (stripped1.equals(expected)) {
        return true;
      }
      String devoiced = devoiceFinalStop(stripped1);
      if (devoiced != null && devoiced.equals(expected)) {
        return true;
      }
      if (len > 3 && actual.charAt(len - 2) == 's'
          && actual.substring(0, len - 2).equals(expected)) {
        return true;
      }
    }
    return false;
  }

  private static boolean matchesSlot(ComplementSlot slot, SentenceWordAnalysis swa) {
    var best = swa.getBestAnalysis();
    if (matchesSlotAnalysis(slot, best)) {
      return true;
    }
    List<SingleAnalysis> all = swa.getWordAnalysis().getAnalysisResults();
    for (int i = 0, size = all.size(); i < size; i++) {
      SingleAnalysis alt = all.get(i);
      if (alt != best && matchesSlotAnalysis(slot, alt)) {
        return true;
      }
    }
    return false;
  }

  private static boolean matchesSlotAnalysis(ComplementSlot slot, SingleAnalysis analysis) {
    if (analysis.isUnknown()) {
      return false;
    }
    PrimaryPos finalPos = lastGroupPos(analysis);
    if (finalPos == PrimaryPos.Verb || finalPos == PrimaryPos.Punctuation) {
      return false;
    }
    boolean bareSlot =
        slot.requiredCase() == null && slot.possConstraint() == PossConstraint.NONE;
    if (bareSlot) {
      String surfaceNorm = analysis.hasEnding()
          ? VerbalMweLexicon.fastNormalizeTurkish(analysis.surfaceForm())
          : VerbalMweLexicon.fastNormalizeTurkish(analysis.getStem());
      if (surfaceNorm.equals(slot.normalizedLemma())) {
        return true;
      }
    }

    var item = analysis.getDictionaryItem();
    var normRoot = VerbalMweLexicon.fastNormalizeTurkish(item.root);
    var normLemma = item.lemma.equals(item.root)
        ? normRoot
        : VerbalMweLexicon.fastNormalizeTurkish(item.lemma);
    boolean isCompoundP3sgItem = item.hasAttribute(RootAttribute.CompoundP3sg);
    List<MorphemeData> mds = analysis.getMorphemeDataList();

    if (analysis.groupCount() == 1) {
      boolean lemmaMatch =
          normRoot.equals(slot.normalizedLemma()) || normLemma.equals(slot.normalizedLemma());
      return lemmaMatch && matchesCaseAndPoss(slot, mds, 0, mds.size(), isCompoundP3sgItem);
    }

    // Derived nominal/adjectival/infinitival complements ("ev sahipliği" -> sahip+Ness,
    // "garibine" -> garip+Zero->Noun, "iyileşme" -> iyi+Become+Inf2) match when no earlier group
    // carried case/possessive inflection and the final derivational stem equals slot.normalizedLemma().
    int lastStart = lastGroupStartIndex(analysis, mds);
    if (hasCaseOrPossBeforeIndex(mds, lastStart)) {
      return false;
    }
    var lemmas = analysis.getLemmas();
    var derivedLemma = lemmas.isEmpty()
        ? ""
        : VerbalMweLexicon.fastNormalizeTurkish(lemmas.getLast());
    boolean pureZeroNominal = isPureZeroNominal(analysis, mds, lastStart);
    boolean stemMatches = derivedLemma.equals(slot.normalizedLemma())
        || (pureZeroNominal
            && (normRoot.equals(slot.normalizedLemma())
                || normLemma.equals(slot.normalizedLemma())));
    return stemMatches && matchesCaseAndPoss(slot, mds, lastStart, mds.size(), false);
  }

  private static int firstGroupEndIndex(SingleAnalysis analysis, List<MorphemeData> mds) {
    if (analysis.groupCount() <= 1) {
      return mds.size();
    }
    for (int i = 1, size = mds.size(); i < size; i++) {
      if (mds.get(i).morpheme.derivational) {
        return i;
      }
    }
    return mds.size();
  }

  private static int lastGroupStartIndex(SingleAnalysis analysis, List<MorphemeData> mds) {
    if (analysis.groupCount() <= 1) {
      return 0;
    }
    for (int i = mds.size() - 1; i > 0; i--) {
      if (mds.get(i).morpheme.derivational) {
        return i;
      }
    }
    return 0;
  }

  private static PrimaryPos lastGroupPos(SingleAnalysis analysis) {
    List<MorphemeData> mds = analysis.getMorphemeDataList();
    int start = lastGroupStartIndex(analysis, mds);
    for (int i = start, size = mds.size(); i < size; i++) {
      PrimaryPos pos = mds.get(i).morpheme.pos;
      if (pos != null && pos != PrimaryPos.Unknown) {
        return pos;
      }
    }
    return PrimaryPos.Unknown;
  }

  private static boolean isPureZeroNominal(SingleAnalysis analysis) {
    List<MorphemeData> mds = analysis.getMorphemeDataList();
    return isPureZeroNominal(analysis, mds, lastGroupStartIndex(analysis, mds));
  }

  private static boolean isPureZeroNominal(
      SingleAnalysis analysis, List<MorphemeData> mds, int lastGroupStart) {
    return analysis.groupCount() == 2
        && lastGroupStart < mds.size()
        && mds.get(lastGroupStart).morpheme == TurkishMorphotactics.zero;
  }

  private static boolean hasCaseOrPossInEarlierGroups(SingleAnalysis analysis) {
    List<MorphemeData> mds = analysis.getMorphemeDataList();
    return hasCaseOrPossBeforeIndex(mds, lastGroupStartIndex(analysis, mds));
  }

  private static boolean hasCaseOrPossBeforeIndex(List<MorphemeData> mds, int limit) {
    for (int i = 0; i < limit; i++) {
      Morpheme m = mds.get(i).morpheme;
      if (isCaseMorpheme(m) || isPossMorpheme(m)) {
        return true;
      }
    }
    return false;
  }

  private static boolean matchesCaseAndPoss(
      ComplementSlot slot,
      List<MorphemeData> mds,
      int startIdx,
      int endIdx,
      boolean isCompoundP3sgItem) {
    Morpheme actualCase = null;
    Morpheme actualPoss = null;
    for (int i = startIdx; i < endIdx; i++) {
      Morpheme m = mds.get(i).morpheme;
      if (isCaseMorpheme(m)) {
        actualCase = m;
      } else if (isPossMorpheme(m)) {
        actualPoss = m;
      }
    }

    boolean possOk = switch (slot.possConstraint()) {
      case NONE -> actualPoss == null
          || (isCompoundP3sgItem && actualPoss == TurkishMorphotactics.p3sg);
      case P3SG -> actualPoss == TurkishMorphotactics.p3sg;
      case ANY_REQUIRED -> actualPoss != null;
      case FLEXIBLE -> true;
    };
    if (!possOk) {
      return false;
    }
    if (slot.allowPossessedAccOnNom() && actualPoss != null) {
      return actualCase == null || actualCase == TurkishMorphotactics.acc;
    }
    return actualCase == slot.requiredCase();
  }

  private static boolean isCaseMorpheme(Morpheme m) {
    return m == TurkishMorphotactics.acc
        || m == TurkishMorphotactics.dat
        || m == TurkishMorphotactics.loc
        || m == TurkishMorphotactics.abl
        || m == TurkishMorphotactics.ins
        || m == TurkishMorphotactics.gen
        || m == TurkishMorphotactics.equ;
  }

  private static boolean isPossMorpheme(Morpheme m) {
    return m == TurkishMorphotactics.p1sg
        || m == TurkishMorphotactics.p2sg
        || m == TurkishMorphotactics.p3sg
        || m == TurkishMorphotactics.p1pl
        || m == TurkishMorphotactics.p2pl
        || m == TurkishMorphotactics.p3pl;
  }

  /**
   * Extracts canonical and derived verb roots + subsequent voice derivations, including denominal
   * verbs ({@code gerçekleştirmek}), derived causatives ({@code uyandırmak}), lexicalized passives
   * ({@code dikkate alındı}), and {@code var:Adj|Zero->Verb} vs {@code varmak:Verb} homographs.
   */
  private List<VerbCandidate> extractVerbCandidates(SentenceWordAnalysis swa) {
    var best = swa.getBestAnalysis();
    var item = best.getDictionaryItem();
    if (item.isUnknown()) {
      return List.of();
    }
    int gc = best.groupCount();
    if (item.primaryPos != PrimaryPos.Verb && gc == 1) {
      return List.of();
    }
    PrimaryPos bestPos = lastGroupPos(best);
    if (bestPos != PrimaryPos.Verb
        && item.primaryPos != PrimaryPos.Verb
        && !hasLexicalVerbGroup(best)) {
      return List.of();
    }

    List<VerbCandidate> out = appendVerbCandidates(best, null);
    List<SingleAnalysis> all = swa.getWordAnalysis().getAnalysisResults();
    if (all.size() > 1) {
      String bestSurface = null;
      for (int i = 0, size = all.size(); i < size; i++) {
        SingleAnalysis alt = all.get(i);
        if (alt == best || lastGroupPos(alt) != bestPos) {
          continue;
        }
        if (bestSurface == null) {
          bestSurface = best.surfaceForm();
        }
        if (alt.surfaceForm().equals(bestSurface)) {
          out = appendVerbCandidates(alt, out);
        }
      }
    }
    return out == null ? List.of() : out;
  }

  private static boolean hasLexicalVerbGroup(SingleAnalysis analysis) {
    if (analysis.getDictionaryItem().primaryPos == PrimaryPos.Verb) {
      return true;
    }
    List<MorphemeData> mds = analysis.getMorphemeDataList();
    for (int i = 1, size = mds.size(); i < size; i++) {
      Morpheme m = mds.get(i).morpheme;
      if (m.derivational && m != TurkishMorphotactics.zero && m.pos == PrimaryPos.Verb) {
        return true;
      }
    }
    return false;
  }

  private List<VerbCandidate> appendVerbCandidates(
      SingleAnalysis analysis, List<VerbCandidate> out) {
    int gc = analysis.groupCount();
    var item = analysis.getDictionaryItem();

    if (gc == 1) {
      if (item.primaryPos == PrimaryPos.Verb) {
        String root = stripInfinitive(item.lemma);
        if (lexicon.hasVerbRoot(root)) {
          out = addUniqueVerbCandidate(out, root, List.of());
        }
      }
      return out;
    }

    var verbGroupIndices = new ArrayList<Integer>(gc);
    var verbGroupRoots = new ArrayList<String>(gc);

    if (item.primaryPos == PrimaryPos.Verb) {
      verbGroupIndices.add(0);
      verbGroupRoots.add(stripInfinitive(item.lemma));
    }

    String surfacePrefix = analysis.getGroup(0).surfaceForm();
    for (int g = 1; g < gc; g++) {
      MorphemeGroup ig = analysis.getGroup(g);
      var mds = ig.getMorphemes();
      if (!mds.isEmpty()) {
        var first = mds.getFirst();
        if (ig.getPos() == PrimaryPos.Verb && first.morpheme != TurkishMorphotactics.zero) {
          verbGroupIndices.add(g);
          verbGroupRoots.add(
              VerbalMweLexicon.fastNormalizeTurkish(surfacePrefix + first.surface));
        }
      }
      if (g + 1 < gc) {
        var igSurf = ig.surfaceForm();
        if (!igSurf.isEmpty()) {
          surfacePrefix = surfacePrefix + igSurf;
        }
      }
    }

    // Emit most-derived verb root first (e.g. "uyandır", "gerçekleştir") before base root + voice ("uyan"+[Caus]).
    for (int idx = verbGroupIndices.size() - 1; idx >= 0; idx--) {
      String root = verbGroupRoots.get(idx);
      if (!lexicon.hasVerbRoot(root)) {
        continue;
      }
      int startGroup = verbGroupIndices.get(idx);
      List<Morpheme> voices = null;
      for (int g = startGroup + 1; g < gc; g++) {
        var mds = analysis.getGroup(g).getMorphemes();
        if (!mds.isEmpty() && VOICE_MORPHEMES.contains(mds.getFirst().morpheme)) {
          if (voices == null) {
            voices = new ArrayList<>(2);
          }
          voices.add(mds.getFirst().morpheme);
        }
      }
      out = addUniqueVerbCandidate(
          out, root, voices == null ? List.of() : List.copyOf(voices));
    }
    return out;
  }

  private static List<VerbCandidate> addUniqueVerbCandidate(
      List<VerbCandidate> out, String root, List<Morpheme> voices) {
    if (out == null) {
      out = new ArrayList<>(2);
      out.add(new VerbCandidate(root, voices));
      return out;
    }
    for (int i = 0, size = out.size(); i < size; i++) {
      if (out.get(i).normalizedVerbRoot().equals(root)) {
        return out;
      }
    }
    out.add(new VerbCandidate(root, voices));
    return out;
  }

  private static String stripInfinitive(String verbLemma) {
    var norm = VerbalMweLexicon.fastNormalizeTurkish(verbLemma);
    return (norm.length() > 3 && (norm.endsWith("mak") || norm.endsWith("mek")))
        ? norm.substring(0, norm.length() - 3)
        : norm;
  }
}
