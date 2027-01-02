package zemberek.morphology.analysis.mwe;

import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.AnalysisFormatters;
import zemberek.morphology.analysis.SingleAnalysis;
import zemberek.morphology.analysis.format.ConlluFormatter;

public class MweFormattersTest {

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
  public void whitespaceDelimitedAndApertiumFormattersOnMergedMwes() {
    var merged = mergeMorphology.analyzeAndDisambiguate("Hafta sonlarında gezeriz.");
    SingleAnalysis hs = merged.bestAnalysis().get(0);

    Assert.assertEquals(
        "hafta_son+Noun+A3pl+P3sg+Loc",
        AnalysisFormatters.OFLAZER_STYLE.format(hs));
    Assert.assertTrue(
        AnalysisFormatters.OFLAZER_STRICT.format(hs).startsWith("hafta_sonu+Noun+"));
    Assert.assertEquals(
        "hafta_son lar ı nda",
        AnalysisFormatters.SURFACE_SEQUENCE.format(hs));
    Assert.assertEquals(
        "hafta_sonu lar ı nda",
        AnalysisFormatters.CANONICAL_SURFACE_SEQUENCE.format(hs));
    Assert.assertTrue(
        AnalysisFormatters.LEIPZIG_INTERLINEAR.format(hs).startsWith("hafta_son-lar-ı-nda\thafta_sonu-"));
    Assert.assertTrue(
        AnalysisFormatters.APERTIUM_TURKIC.format(hs).startsWith("hafta sonu<n>"));
  }

  @Test
  public void conlluMiscAndParsemeCuptProjectionAcrossMweTypes() {
    ConlluFormatter conllu = ConlluFormatter.singleToken();

    // 1. Causative LVC ("Saçına fön çektirdi.")
    var fonSent = spanMorphology.analyzeAndDisambiguate("Saçına fön çektirdi.");
    String conlluOut = conllu.formatSentence("s1", fonSent);
    Assert.assertTrue(conlluOut.contains("Mwe=1:LVC|MweLemma=fön_çekmek|MweVoice=Caus"));
    Assert.assertTrue(conlluOut.contains("\tçektirdi\tçek\tVERB\t"));
    Assert.assertTrue(conlluOut.contains("Voice=Cau"));
    Assert.assertTrue(conlluOut.contains("\tMwe=1|SpaceAfter=No\n"));

    String[] cuptLines = conllu.formatSentenceCupt("s1", fonSent).trim().split("\n");
    Assert.assertTrue(cuptLines[2].endsWith("\t*"));     // 1 Saçına
    Assert.assertTrue(cuptLines[3].endsWith("\t1:LVC")); // 2 fön
    Assert.assertTrue(cuptLines[4].endsWith("\t1"));     // 3 çektirdi
    Assert.assertTrue(cuptLines[5].endsWith("\t*"));     // 4 .

    // 2. Nested LVC + Compound ("Bu konu göz önünde bulundurulmalıdır.")
    var nestedSent = spanMorphology.analyzeAndDisambiguate("Bu konu göz önünde bulundurulmalıdır.");
    String nestedConllu = conllu.formatSentence(nestedSent);
    Assert.assertTrue(
        nestedConllu.contains(
            "Mwe=1:LVC;2:Compound|MweLemma=göz_önünde_bulundurmak;göz_önü|MweVoice=1:Pass"));
    String[] nestedLines = conllu.formatSentenceCupt(nestedSent).trim().split("\n");
    Assert.assertTrue(nestedLines[0].startsWith("# text = "));
    Assert.assertTrue(nestedLines[3].endsWith("\t1:LVC;2:Compound")); // 3 göz
    Assert.assertTrue(nestedLines[4].endsWith("\t1;2"));              // 4 önünde
    Assert.assertTrue(nestedLines[5].endsWith("\t1"));                // 5 bulundurulmalıdır

    // 3. Discontinuous VID + MWT copula split ("Ok bir kere yaydan çıkmıştı.")
    ConlluFormatter mwtConllu = ConlluFormatter.bounDefault();
    var vidSent = spanMorphology.analyzeAndDisambiguate("Ok bir kere yaydan çıkmıştı.");
    String vidCupt = mwtConllu.formatSentenceCupt("s2", vidSent);
    Assert.assertTrue(vidCupt.contains("\tOk\tok\tNOUN\t") && vidCupt.contains("\t1:VID\n"));
    Assert.assertTrue(vidCupt.contains("\tyaydan\tyay\tNOUN\t") && vidCupt.contains("\t1\n"));
    // Split bound copula auxiliary ('tı') must receive '*' rather than duplicating the lexical MWE tag.
    Assert.assertTrue(vidCupt.contains("5-6\tçıkmıştı\t_\t_\t_\t_\t_\t_\t_\tSpaceAfter=No\t*\n"));
  }
}
