package zemberek.morphology.analysis.mwe;

import java.util.ArrayList;
import java.util.List;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.core.turkish.PrimaryPos;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.generator.WordGenerator.Result;
import zemberek.morphology.lexicon.DictionaryItem;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

public class VerbalMweLexiconIntegrityTest {

  private static TurkishMorphology spanMorphology;

  @BeforeClass
  public static void setUp() {
    spanMorphology = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions()
        .build();
  }

  @Test
  public void allBundledVerbalMweEntriesLoadAndMatchFiniteSentences() {
    var lexicon = VerbalMweLexicon.getDefault();
    Assert.assertTrue("Expected >= 6000 verbal MWE entries", lexicon.size() >= 6000);

    List<String> failures = new ArrayList<>();
    for (var entry : lexicon.getEntries()) {
      String citation = entry.lemma();
      int lastSpace = citation.lastIndexOf(' ');
      if (lastSpace <= 0) {
        failures.add("Single-token citation: " + citation);
        continue;
      }
      String compSurface = citation.substring(0, lastSpace);
      String finiteVerb = generatePast3sg(entry.verbLemma());
      if (finiteVerb == null) {
        failures.add("Cannot inflect verb '" + entry.verbLemma() + "' for: " + citation);
        continue;
      }

      String sentence = "Dün " + compSurface + " " + finiteVerb + ".";
      var sa = spanMorphology.analyzeAndDisambiguate(sentence);
      boolean matched = sa.getMweSpans().stream()
          .anyMatch(s -> s.type().isVerbalPredicate());
      if (!matched) {
        // Retry with narrative "-miş/-muş" when 3sg past is a noun homograph (e.g. "kondu:Noun").
        String narrVerb = generateVerbForm(entry.verbLemma(), TurkishMorphotactics.narr);
        if (narrVerb != null) {
          sa = spanMorphology.analyzeAndDisambiguate("Dün " + compSurface + " " + narrVerb + ".");
          matched = sa.getMweSpans().stream().anyMatch(s -> s.type().isVerbalPredicate());
        }
      }
      if (!matched) {
        failures.add(
            citation
                + " [sent='" + sentence + "'] -> analyses="
                + sa.bestAnalysis()
                + ", spans="
                + sa.getMweSpans());
      }
    }

    Assert.assertTrue(
        "Verbal MWE entries failed sentence matching ("
            + failures.size()
            + "/"
            + lexicon.size()
            + "): "
            + failures.subList(0, Math.min(35, failures.size())),
        failures.isEmpty());
  }

  private static String generatePast3sg(String verbLemma) {
    String generated = generateVerbForm(verbLemma, TurkishMorphotactics.past);
    if (generated != null) {
      return generated;
    }
    if (verbLemma.length() > 3 && (verbLemma.endsWith("mak") || verbLemma.endsWith("mek"))) {
      String stem = verbLemma.substring(0, verbLemma.length() - 3);
      char last = stem.charAt(stem.length() - 1);
      char cons = "fstkçşhp".indexOf(last) >= 0 ? 't' : 'd';
      char vowel = 'i';
      for (int i = stem.length() - 1; i >= 0; i--) {
        char c = stem.charAt(i);
        if ("aıâ".indexOf(c) >= 0) {
          vowel = 'ı';
          break;
        } else if ("eiî".indexOf(c) >= 0) {
          vowel = 'i';
          break;
        } else if ("ouû".indexOf(c) >= 0) {
          vowel = 'u';
          break;
        } else if ("öü".indexOf(c) >= 0) {
          vowel = 'ü';
          break;
        }
      }
      return stem + cons + vowel;
    }
    return null;
  }

  private static String generateVerbForm(
      String verbLemma, zemberek.morphology.morphotactics.Morpheme tense) {
    for (DictionaryItem item : spanMorphology.getLexicon().getMatchingItems(verbLemma)) {
      if (item.primaryPos == PrimaryPos.Verb) {
        List<Result> results = spanMorphology
            .getWordGenerator()
            .generate(item, tense, TurkishMorphotactics.a3sg);
        if (!results.isEmpty()) {
          return results.getFirst().surface;
        }
      }
    }
    return null;
  }

  private static String capitalizeFirst(String text) {
    if (text.isEmpty()) {
      return text;
    }
    return text.substring(0, 1).toUpperCase(zemberek.core.turkish.Turkish.LOCALE)
        + text.substring(1);
  }
}
