package zemberek.morphology.analysis.mwe;

import java.util.ArrayList;
import java.util.List;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.core.turkish.SecondaryPos;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.SentenceAnalysis;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

public class MweLexiconIntegrityTest {

  private static TurkishMorphology fullSpanMorphology;
  private static TurkishMorphology fullMergeMorphology;

  @BeforeClass
  public static void setUp() {
    fullSpanMorphology = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions(
            MweConfig.builder()
                .mode(MweMode.SPAN)
                .includeProperGazetteer(true)
                .includePersonGazetteer(true)
                .build())
        .build();
    fullMergeMorphology = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions(
            MweConfig.builder()
                .mode(MweMode.MERGE)
                .includeProperGazetteer(true)
                .includePersonGazetteer(true)
                .build())
        .build();
  }

  @Test
  public void allBundledMweDictionariesLoadAndAnalyzeOwnCitationForms() {
    var coreLex = MultiWordExpressionLexicon.getDefault();
    var properLex = MultiWordExpressionLexicon.builder().addDefaultProper().build();
    var personLex = MultiWordExpressionLexicon.builder().addDefaultPersonNames().build();

    Assert.assertTrue("Expected >= 3900 core MWE entries", coreLex.size() >= 3900);
    Assert.assertTrue("Expected >= 8500 proper MWE entries", properLex.size() >= 8500);
    Assert.assertTrue("Expected >= 11000 person MWE entries", personLex.size() >= 11000);

    var combined = fullSpanMorphology.getMweAnalyzer().getMweLexicon();
    Assert.assertEquals(
        coreLex.size() + properLex.size() + personLex.size(), combined.size());

    List<String> failures = new ArrayList<>();
    for (var entry : combined.getEntries()) {
      var wa = fullSpanMorphology.analyze(entry.lemma());
      boolean matched = wa.isCorrect()
          && wa.stream().anyMatch(
              a -> a.isMwe() && a.getDictionaryItem().lemma.equals(entry.lemma()));
      if (!matched) {
        failures.add(entry.toString() + " -> parses=" + wa.getAnalysisResults());
      }
    }
    Assert.assertTrue(
        "MWE entries failed self-analysis (" + failures.size() + "): "
            + failures.subList(0, Math.min(30, failures.size())),
        failures.isEmpty());
  }

  @Test
  public void properAndPersonGazetteersRespectCapitalizationGuard() {
    // Properly capitalized proper entities & person names match in both SPAN and MERGE modes.
    SentenceAnalysis properSent = fullSpanMorphology.analyzeAndDisambiguate(
        "Plan ve Bütçe Komisyonu'nda Deniz Gezmiş ve Merkez Bankası konuşuldu.");
    var lemmas = properSent.getMweSpans().stream().map(MweSpan::lemma).toList();
    Assert.assertTrue("Expected Plan ve Bütçe Komisyonu in " + lemmas,
        lemmas.contains("Plan ve Bütçe Komisyonu"));
    Assert.assertTrue("Expected Deniz Gezmiş in " + lemmas,
        lemmas.contains("Deniz Gezmiş"));
    Assert.assertTrue("Expected Merkez Bankası in " + lemmas,
        lemmas.contains("Merkez Bankası"));

    var gp = fullSpanMorphology.analyze("İstanbul Grand Prix'si");
    Assert.assertTrue(gp.isCorrect());
    Assert.assertEquals(
        SecondaryPos.ProperNoun, gp.getAnalysisResults().getFirst().getDictionaryItem().secondaryPos);

    var kayaci = fullSpanMorphology.analyze("Aysun Kayacı'ya");
    Assert.assertTrue(kayaci.isCorrect());
    Assert.assertTrue(
        kayaci.stream().anyMatch(a -> a.containsMorpheme(TurkishMorphotactics.dat)));

    // Sentence-initial or lowercase common words must NOT trigger Mwe:Proper / person names.
    SentenceAnalysis lowerVerb =
        fullSpanMorphology.analyzeAndDisambiguate("Deniz gezmiş ve eve dönmüş.");
    Assert.assertTrue(
        "Expected no false Deniz Gezmiş span on lowercase verb: " + lowerVerb.getMweSpans(),
        lowerVerb.getMweSpans().stream().noneMatch(s -> s.type() == MweType.PROPER));

    SentenceAnalysis lowerNoun =
        fullSpanMorphology.analyzeAndDisambiguate("Yeni şafak sökerken yola çıktık.");
    Assert.assertTrue(
        "Expected no false Yeni Şafak span on lowercase noun: " + lowerNoun.getMweSpans(),
        lowerNoun.getMweSpans().stream().noneMatch(s -> s.type() == MweType.PROPER));

    Assert.assertEquals(
        6, fullMergeMorphology.analyzeSentence("Deniz gezmiş ve eve dönmüş.").size());
    Assert.assertEquals(
        6, fullMergeMorphology.analyzeSentence("Yeni şafak sökerken yola çıktık.").size());
  }
}
