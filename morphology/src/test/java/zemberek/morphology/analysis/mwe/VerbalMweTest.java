package zemberek.morphology.analysis.mwe;

import java.util.List;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

public class VerbalMweTest {

  private static TurkishMorphology spanMorphology;
  private static TurkishMorphology mergeMorphology;

  @BeforeClass
  public static void setUp() {
    spanMorphology = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions()
        .build();
    mergeMorphology = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions(MweMode.MERGE)
        .build();
  }

  @Test
  public void defaultVerbalMweLexiconLoadsCleanly() {
    Assert.assertTrue(VerbalMweLexicon.getDefault().size() >= 40);
    Assert.assertNotNull(spanMorphology.getVerbalMweAnalyzer());
  }

  @Test
  public void causativeVoicePreservesCanonicalRootAndStaysUnmerged() {
    var caus = spanMorphology.analyzeAndDisambiguate("Saçına fön çektirdi.");
    Assert.assertEquals(4, caus.size());
    Assert.assertEquals(1, caus.getMweSpans().size());
    MweSpan fon = caus.getMweSpans().getFirst();
    Assert.assertEquals(MweType.LVC, fon.type());
    Assert.assertEquals("fön çekmek", fon.lemma());
    Assert.assertArrayEquals(new int[]{1, 2}, fon.tokenIndices());
    Assert.assertEquals(2, fon.headTokenIndex());
    Assert.assertEquals(List.of(TurkishMorphotactics.caus), fon.voiceDerivations());

    // Layer-2 verbal MWEs never merge into single tokens even when Layer 1 uses MweMode.MERGE.
    var causMerge = mergeMorphology.analyzeAndDisambiguate("Saçına fön çektirdi.");
    Assert.assertEquals(4, causMerge.size());
    Assert.assertEquals(fon, causMerge.getMweSpans().getFirst());
  }

  @Test
  public void discontinuousFocusCliticAndPossFlexDifferentialMarking() {
    var disc = spanMorphology.analyzeAndDisambiguate("Bize yardım bile etmedi.");
    Assert.assertEquals(1, disc.getMweSpans().size());
    MweSpan yardim = disc.getMweSpans().getFirst();
    Assert.assertEquals("yardım etmek", yardim.lemma());
    Assert.assertArrayEquals(new int[]{1, 3}, yardim.tokenIndices());
    Assert.assertFalse(yardim.isContiguous());

    var possFlex = spanMorphology.analyzeAndDisambiguate("Bu durum dikkatimi çekti.");
    Assert.assertEquals(1, possFlex.getMweSpans().size());
    Assert.assertEquals("dikkat çekmek", possFlex.getMweSpans().getFirst().lemma());
    Assert.assertTrue(possFlex.bestAnalysis().get(2).containsMorpheme(TurkishMorphotactics.p1sg));
    Assert.assertTrue(possFlex.bestAnalysis().get(2).containsMorpheme(TurkishMorphotactics.acc));

    var bareFlex = spanMorphology.analyzeAndDisambiguate("Bu durum dikkat çekti.");
    Assert.assertEquals(1, bareFlex.getMweSpans().size());
    Assert.assertEquals("dikkat çekmek", bareFlex.getMweSpans().getFirst().lemma());
  }

  @Test
  public void nestedCompoundPreverbPassiveAndDiscontinuousVid() {
    // Nested outer LVC + inner COMPOUND ordered per PARSEME convention (outer id=1, inner id=2).
    var nested = spanMorphology.analyzeAndDisambiguate("Bu konu göz önünde bulundurulmalıdır.");
    Assert.assertEquals(2, nested.getMweSpans().size());
    MweSpan outerLvc = nested.getMweSpans().get(0);
    MweSpan innerComp = nested.getMweSpans().get(1);
    Assert.assertEquals(MweType.LVC, outerLvc.type());
    Assert.assertEquals("göz önünde bulundurmak", outerLvc.lemma());
    Assert.assertArrayEquals(new int[]{2, 3, 4}, outerLvc.tokenIndices());
    Assert.assertEquals(List.of(TurkishMorphotactics.pass), outerLvc.voiceDerivations());
    Assert.assertEquals(MweType.COMPOUND, innerComp.type());
    Assert.assertEquals("göz önü", innerComp.lemma());
    Assert.assertArrayEquals(new int[]{2, 3}, innerComp.tokenIndices());

    // MweMode.MERGE also matches Layer-2 verbal MWEs over an already-merged CompoundP3sg preverb.
    var nestedMerge = mergeMorphology.analyzeAndDisambiguate("Bu konu göz önünde bulundurulmalıdır.");
    Assert.assertEquals(5, nestedMerge.size());
    Assert.assertEquals(2, nestedMerge.getMweSpans().size());
    Assert.assertEquals("göz önünde bulundurmak", nestedMerge.getMweSpans().get(0).lemma());
    Assert.assertArrayEquals(new int[]{2, 3}, nestedMerge.getMweSpans().get(0).tokenIndices());
    Assert.assertEquals("göz önü", nestedMerge.getMweSpans().get(1).lemma());
    Assert.assertArrayEquals(new int[]{2}, nestedMerge.getMweSpans().get(1).tokenIndices());

    // Lexicalized passive verb entry ("alınmak" in master-dictionary.dict -> base "dikkate almak" + [Pass]).
    var lexPass = spanMorphology.analyzeAndDisambiguate("Bu öneri dikkate alındı.");
    Assert.assertEquals(1, lexPass.getMweSpans().size());
    Assert.assertEquals("dikkate almak", lexPass.getMweSpans().getFirst().lemma());
    Assert.assertEquals(
        List.of(TurkishMorphotactics.pass), lexPass.getMweSpans().getFirst().voiceDerivations());

    // Multi-argument discontinuous VID ("Ok bir kere yaydan çıkmıştı.").
    var vidSent = spanMorphology.analyzeAndDisambiguate("Ok bir kere yaydan çıkmıştı.");
    Assert.assertEquals(2, vidSent.getMweSpans().size());
    MweSpan vid = vidSent.getMweSpans().get(0);
    MweSpan birKere = vidSent.getMweSpans().get(1);
    Assert.assertEquals(MweType.VID, vid.type());
    Assert.assertEquals("ok yaydan çıkmak", vid.lemma());
    Assert.assertArrayEquals(new int[]{0, 3, 4}, vid.tokenIndices());
    Assert.assertEquals(MweType.FIXED, birKere.type());
    Assert.assertEquals("bir kere", birKere.lemma());
    Assert.assertArrayEquals(new int[]{1, 2}, birKere.tokenIndices());
  }

  @Test
  public void verbalMweLayerCanBeDisabledIndependentlyInMweConfig() {
    var layer1Only = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions(MweConfig.builder().enableVerbalMwes(false).build())
        .build();

    Assert.assertNull(layer1Only.getVerbalMweAnalyzer());
    Assert.assertTrue(
        layer1Only.analyzeAndDisambiguate("Saçına fön çektirdi.").getMweSpans().isEmpty());
    Assert.assertEquals(
        1,
        layer1Only.analyzeAndDisambiguate("Hafta sonlarında gezeriz.").getMweSpans().size());
  }

  @Test
  public void derivedAndZeroNominalizedComplementsMatchWithoutFalseRelatives() {
    // "sahipliği" is derived (sahip+Ness+P3sg) with groupCount == 2.
    var derivedNoun = spanMorphology.analyzeAndDisambiguate("Türkiye turnuvaya ev sahipliği yaptı.");
    Assert.assertEquals(1, derivedNoun.getMweSpans().size());
    Assert.assertEquals("ev sahipliği yapmak", derivedNoun.getMweSpans().getFirst().lemma());
    Assert.assertArrayEquals(new int[]{2, 3, 4}, derivedNoun.getMweSpans().getFirst().tokenIndices());

    // Adjective inflected via Zero->Noun ("açığa çıkmak") and -sız adjective slot ("etkisiz hale getirmek").
    var customLex = VerbalMweLexicon.builder()
        .addDefault()
        .addLines(
            "açığa çıkmak [Comp:açık; Case:Dat; Verb:çıkmak; Root:çık; Mwe:VID; PossFlex:false]",
            "etkisiz hale getirmek [Comp:etkisiz hal; Case:Dat; Verb:getirmek; Root:getir; Mwe:LVC; PossFlex:false]",
            "yankı uyandırmak [Comp:yankı; Case:Nom; Verb:uyandırmak; Root:uyandır; Mwe:LVC; PossFlex:false]",
            "ziyaret gerçekleştirmek [Comp:ziyaret; Case:Nom; Verb:gerçekleştirmek; Root:gerçekleştir; Mwe:LVC; PossFlex:false]",
            "karara varmak [Comp:karar; Case:Dat; Verb:varmak; Root:var; Mwe:LVC; PossFlex:false]")
        .build();
    var customMorph = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions(MweConfig.builder().verbalMweLexicon(customLex).build())
        .build();

    var zeroNoun = customMorph.analyzeAndDisambiguate("Gizli belgeler açığa çıktı.");
    Assert.assertEquals(1, zeroNoun.getMweSpans().size());
    Assert.assertEquals("açığa çıkmak", zeroNoun.getMweSpans().getFirst().lemma());

    var derivedAdj = customMorph.analyzeAndDisambiguate("Ekipler düzeneği etkisiz hale getirdi.");
    Assert.assertEquals(1, derivedAdj.getMweSpans().size());
    Assert.assertEquals("etkisiz hale getirmek", derivedAdj.getMweSpans().getFirst().lemma());

    // Derived causative and denominal verbs ("uyandırmak" from "uyanmak", "gerçekleştirmek" from "gerçek:Adj").
    var causLex = customMorph.analyzeAndDisambiguate("Konuşma büyük yankı uyandırdı.");
    Assert.assertEquals(1, causLex.getMweSpans().size());
    Assert.assertEquals("yankı uyandırmak", causLex.getMweSpans().getFirst().lemma());
    Assert.assertTrue(causLex.getMweSpans().getFirst().voiceDerivations().isEmpty());

    var denomPass = customMorph.analyzeAndDisambiguate("Resmi ziyaret gerçekleştirildi.");
    Assert.assertEquals(1, denomPass.getMweSpans().size());
    Assert.assertEquals("ziyaret gerçekleştirmek", denomPass.getMweSpans().getFirst().lemma());
    Assert.assertEquals(
        List.of(TurkishMorphotactics.pass), denomPass.getMweSpans().getFirst().voiceDerivations());

    // Frozen cranberry complement ("satın almak") and "vardı" (var:Adj|Zero->Verb vs varmak:Verb).
    Assert.assertEquals(
        "satın almak",
        customMorph.analyzeAndDisambiguate("Yeni bir ev satın aldı.").getMweSpans().getFirst().lemma());
    Assert.assertEquals(
        "karara varmak",
        customMorph.analyzeAndDisambiguate("Kurul sonunda karara vardı.").getMweSpans().getFirst().lemma());

    // Guard: Loc+ki relative ("katkıdaki") must NOT match Loc complement ("katkıda bulunmak").
    var relGuard = customMorph.analyzeAndDisambiguate("Bu katkıdaki payı bulundu.");
    Assert.assertTrue(relGuard.getMweSpans().isEmpty());
  }
}
