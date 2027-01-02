package zemberek.morphology.analysis.mwe;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import zemberek.core.turkish.PrimaryPos;
import zemberek.core.turkish.Turkish;
import zemberek.morphology.analysis.SentenceWordAnalysis;
import zemberek.morphology.analysis.SingleAnalysis;
import zemberek.morphology.analysis.SingleAnalysis.MorphemeData;
import zemberek.morphology.analysis.SingleAnalysis.MorphemeGroup;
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

  private static final Set<String> CLAUSE_BARRIER_PUNC = Set.of(",", ";", ":", "—", "–");

  private static final Set<Morpheme> CASE_MORPHEMES = Set.of(
      TurkishMorphotactics.acc,
      TurkishMorphotactics.dat,
      TurkishMorphotactics.loc,
      TurkishMorphotactics.abl,
      TurkishMorphotactics.ins,
      TurkishMorphotactics.gen,
      TurkishMorphotactics.equ);

  private static final Set<Morpheme> POSS_MORPHEMES = Set.of(
      TurkishMorphotactics.p1sg,
      TurkishMorphotactics.p2sg,
      TurkishMorphotactics.p3sg,
      TurkishMorphotactics.p1pl,
      TurkishMorphotactics.p2pl,
      TurkishMorphotactics.p3pl);

  private static final Set<Morpheme> VOICE_MORPHEMES = Set.of(
      TurkishMorphotactics.caus,
      TurkishMorphotactics.pass,
      TurkishMorphotactics.recip,
      TurkishMorphotactics.reflex,
      TurkishMorphotactics.able);

  private record VerbCandidate(String normalizedVerbLemma, List<Morpheme> voiceDerivations) {}

  private final VerbalMweLexicon lexicon;

  public VerbalMweAnalyzer(VerbalMweLexicon lexicon) {
    this.lexicon = Objects.requireNonNull(lexicon, "lexicon");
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
    boolean[] consumedComplement = new boolean[n];
    var matches = new ArrayList<MweSpan>();

    for (int vIdx = 1; vIdx < n; vIdx++) {
      var verbCandidates = extractVerbCandidates(words.get(vIdx));
      if (verbCandidates.isEmpty()) {
        continue;
      }

      int clauseStart = findClauseWindowStart(words, vIdx);
      if (clauseStart >= vIdx) {
        continue;
      }

      MweSpan bestForVerb = matchVerbAt(words, clauseStart, vIdx, verbCandidates, consumedComplement);
      if (bestForVerb != null) {
        for (int idx : bestForVerb.tokenIndices()) {
          if (idx != vIdx) {
            consumedComplement[idx] = true;
          }
        }
        matches.add(bestForVerb);
      }
    }
    return matches;
  }

  /** Finds the highest-priority lexicon entry matching {@code verbCandidates} at {@code vIdx}. */
  private MweSpan matchVerbAt(
      List<SentenceWordAnalysis> words,
      int clauseStart,
      int vIdx,
      List<VerbCandidate> verbCandidates,
      boolean[] consumedComplement) {
    for (var vc : verbCandidates) {
      for (var entry : lexicon.getEntriesForVerbLemma(vc.normalizedVerbLemma())) {
        int[] matchedIndices = matchEntrySlots(entry, words, clauseStart, vIdx, consumedComplement);
        if (matchedIndices != null) {
          return MweSpan.candidate(
              entry.type(), entry.lemma(), matchedIndices, vIdx, vc.voiceDerivations());
        }
      }
    }
    return null;
  }

  /** Bounds lookback so verbal complements never cross clause punctuation or an earlier finite verb. */
  private static int findClauseWindowStart(List<SentenceWordAnalysis> words, int verbIdx) {
    int minStart = Math.max(0, verbIdx - MAX_CLAUSE_LOOKBACK);
    for (int i = verbIdx - 1; i >= minStart; i--) {
      var best = words.get(i).getBestAnalysis();
      if (best.getDictionaryItem().primaryPos == PrimaryPos.Punctuation
          && CLAUSE_BARRIER_PUNC.contains(words.get(i).getWordAnalysis().getInput())) {
        return i + 1;
      }
      if (best.getDictionaryItem().primaryPos == PrimaryPos.Verb && best.getPos() == PrimaryPos.Verb) {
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
          if (best.isMwe() && matchesMergedCompoundPreverb(entry.combinedComplementStem(), lastSlot, best)) {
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
    var itemRoot = MultiWordExpressionLexicon.normalizeToken(best.getDictionaryItem().root, Turkish.LOCALE);
    var stemNorm = MultiWordExpressionLexicon.normalizeToken(best.getStem(), Turkish.LOCALE);
    return (itemRoot.equals(expectedCombinedStem) || stemNorm.equals(expectedCombinedStem))
        && matchesCaseAndPoss(finalSlot, best.getGroup(0));
  }

  private static boolean matchesSlot(ComplementSlot slot, SentenceWordAnalysis swa) {
    var best = swa.getBestAnalysis();
    if (matchesSlotAnalysis(slot, best)) {
      return true;
    }
    for (var alt : swa.getWordAnalysis()) {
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
    var item = analysis.getDictionaryItem();
    if (item.primaryPos == PrimaryPos.Verb || item.primaryPos == PrimaryPos.Punctuation) {
      return false;
    }
    boolean bareSlot =
        slot.requiredCase() == null && slot.possConstraint() == PossConstraint.NONE;
    var surfaceNorm =
        MultiWordExpressionLexicon.normalizeToken(analysis.surfaceForm(), Turkish.LOCALE);

    if (analysis.groupCount() == 1) {
      var normLemma = MultiWordExpressionLexicon.normalizeToken(item.lemma, Turkish.LOCALE);
      var normRoot = MultiWordExpressionLexicon.normalizeToken(item.root, Turkish.LOCALE);
      boolean lemmaMatch = normLemma.equals(slot.normalizedLemma())
          || normRoot.equals(slot.normalizedLemma())
          || (bareSlot && surfaceNorm.equals(slot.normalizedLemma()));
      return lemmaMatch && matchesCaseAndPoss(slot, analysis.getGroup(0));
    }

    // Derived nominal/adjectival complements ("ev sahipliği" -> sahip+Ness, "ciddiye" -> ciddi+Zero->Noun,
    // "etkisiz" -> etki+Without) match when no earlier group carried case/possessive inflection and the
    // final derivational stem equals slot.normalizedLemma().
    var finalPos = analysis.getPos();
    if (finalPos == PrimaryPos.Verb || finalPos == PrimaryPos.Punctuation
        || hasCaseOrPossInEarlierGroups(analysis)) {
      return false;
    }
    var lemmas = analysis.getLemmas();
    var derivedLemma = lemmas.isEmpty()
        ? ""
        : MultiWordExpressionLexicon.normalizeToken(lemmas.getLast(), Turkish.LOCALE);
    boolean derivedMatch = derivedLemma.equals(slot.normalizedLemma())
        || (bareSlot && surfaceNorm.equals(slot.normalizedLemma()));
    return derivedMatch && matchesCaseAndPoss(slot, analysis.getLastGroup());
  }

  private static boolean hasCaseOrPossInEarlierGroups(SingleAnalysis analysis) {
    for (int g = 0, last = analysis.groupCount() - 1; g < last; g++) {
      for (MorphemeData md : analysis.getGroup(g).getMorphemes()) {
        if (CASE_MORPHEMES.contains(md.morpheme) || POSS_MORPHEMES.contains(md.morpheme)) {
          return true;
        }
      }
    }
    return false;
  }

  private static boolean matchesCaseAndPoss(ComplementSlot slot, MorphemeGroup group) {
    Morpheme actualCase = extractGroupMorpheme(group, CASE_MORPHEMES);
    Morpheme actualPoss = extractGroupMorpheme(group, POSS_MORPHEMES);

    boolean possOk = switch (slot.possConstraint()) {
      case NONE -> actualPoss == null;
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

  private static Morpheme extractGroupMorpheme(MorphemeGroup group, Set<Morpheme> target) {
    Morpheme found = null;
    for (MorphemeData md : group.getMorphemes()) {
      if (target.contains(md.morpheme)) {
        found = md.morpheme;
      }
    }
    return found;
  }

  /** Extracts canonical base verb lemma + voice derivations, falling back to derived parses for lexicalized passives. */
  private static List<VerbCandidate> extractVerbCandidates(SentenceWordAnalysis swa) {
    var best = swa.getBestAnalysis();
    if (best.isUnknown() || best.getDictionaryItem().primaryPos != PrimaryPos.Verb) {
      return List.of();
    }
    var out = new ArrayList<VerbCandidate>(2);
    out.add(toVerbCandidate(best));
    var bestPos = best.getPos();
    for (var alt : swa.getWordAnalysis()) {
      if (alt != best
          && alt.getDictionaryItem().primaryPos == PrimaryPos.Verb
          && !alt.getDictionaryItem().lemma.equals(best.getDictionaryItem().lemma)
          && alt.getPos() == bestPos
          && hasVoiceDerivation(alt)
          && alt.surfaceForm().equals(best.surfaceForm())) {
        var cand = toVerbCandidate(alt);
        if (out.stream().noneMatch(c -> c.normalizedVerbLemma().equals(cand.normalizedVerbLemma()))) {
          out.add(cand);
        }
      }
    }
    return out;
  }

  private static boolean hasVoiceDerivation(SingleAnalysis analysis) {
    for (int g = 1, gc = analysis.groupCount(); g < gc; g++) {
      MorphemeGroup grp = analysis.getGroup(g);
      var mds = grp.getMorphemes();
      if (!mds.isEmpty() && VOICE_MORPHEMES.contains(mds.getFirst().morpheme)) {
        return true;
      }
    }
    return false;
  }

  private static VerbCandidate toVerbCandidate(SingleAnalysis analysis) {
    var normVerb = MultiWordExpressionLexicon.normalizeToken(
        analysis.getDictionaryItem().lemma, Turkish.LOCALE);
    var voices = new ArrayList<Morpheme>(2);
    for (int g = 1, gc = analysis.groupCount(); g < gc; g++) {
      var mds = analysis.getGroup(g).getMorphemes();
      if (!mds.isEmpty() && VOICE_MORPHEMES.contains(mds.getFirst().morpheme)) {
        voices.add(mds.getFirst().morpheme);
      }
    }
    return new VerbCandidate(normVerb, voices);
  }
}
