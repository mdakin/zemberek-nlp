package zemberek.morphology.analysis.format;

import java.util.List;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.AnalysisFormatters;
import zemberek.morphology.analysis.SentenceAnalysis;
import zemberek.morphology.analysis.mwe.MweMode;
import zemberek.morphology.analysis.mwe.MweSpan;
import zemberek.morphology.analysis.mwe.MweType;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

public class ZemberekSentenceFormatterTest {

  private static TurkishMorphology plainMorphology;
  private static TurkishMorphology spanMorphology;
  private static TurkishMorphology mergeMorphology;

  @BeforeClass
  public static void setUp() {
    plainMorphology = TurkishMorphology.createWithDefaults();
    spanMorphology = TurkishMorphology.builder()
        .setLexicon(plainMorphology.getLexicon())
        .setMorphotactics(plainMorphology.getMorphotactics())
        .setAmbiguityResolver(plainMorphology.getAmbiguityResolver())
        .enableMultiWordExpressions()
        .build();
    mergeMorphology = TurkishMorphology.builder()
        .setLexicon(plainMorphology.getLexicon())
        .setMorphotactics(plainMorphology.getMorphotactics())
        .setAmbiguityResolver(plainMorphology.getAmbiguityResolver())
        .enableMultiWordExpressions(MweMode.MERGE)
        .build();
  }

  @Test
  public void plainSentenceOmitsMweHeaderAndMarksTokensWithStar() {
    SentenceAnalysis sa = plainMorphology.analyzeAndDisambiguate("Eve geldik.");
    String formatted = sa.format();
    String[] lines = formatted.split("\n");

    Assert.assertEquals("# text = Eve geldik.", lines[0]);
    Assert.assertTrue(lines[1].startsWith("0\tEve\t[ev:Noun]") && lines[1].endsWith("\t*"));
    Assert.assertTrue(lines[2].startsWith("1\tgeldik\t[gelmek:Verb]") && lines[2].endsWith("\t*"));
    Assert.assertEquals("2\t.\t[.:Punc] .:Punc\t*", lines[3]);
  }

  @Test
  public void formatsLayer1MweSpansInBothSpanAndMergeModes() {
    SentenceAnalysis spanSa =
        spanMorphology.analyzeAndDisambiguate("Hafta sonlarında kitap mitap okuduk.");
    String spanOut = spanSa.format();
    Assert.assertTrue(spanOut.contains("# mwe 1 = Compound \"hafta sonu\" tokens=[0,1] head=1\n"));
    Assert.assertTrue(spanOut.contains("# mwe 2 = MRedup \"kitap mitap\" tokens=[2,3] head=3\n"));
    Assert.assertTrue(
        "Unexpected spanOut:\n" + spanOut,
        spanOut.contains("\n0\tHafta\t[hafta:Noun,Time] hafta:Noun+A3sg\t1:Compound\n"));
    Assert.assertTrue(spanOut.contains("\n1\tsonlarında\t") && spanOut.contains("\t1\n"));
    Assert.assertTrue(spanOut.contains("\n2\tkitap\t[kitap:Noun] kitap:Noun+A3sg\t2:MRedup\n"));
    Assert.assertTrue(spanOut.contains("\n3\tmitap\t") && spanOut.contains("\t2\n"));
    Assert.assertTrue(spanOut.contains("\n4\tokuduk\t") && spanOut.contains("\t*\n"));

    String lexicalOut = spanSa.format(AnalysisFormatters.DEFAULT_LEXICAL);
    Assert.assertTrue(
        "Unexpected lexicalOut:\n" + lexicalOut,
        lexicalOut.contains("\n0\tHafta\t[hafta:Noun,Time] Noun+A3sg\t1:Compound\n"));

    SentenceAnalysis mergeSa =
        mergeMorphology.analyzeAndDisambiguate("Hafta sonlarında gezeriz.");
    String mergeOut = mergeSa.format();
    Assert.assertTrue(mergeOut.contains("# mwe 1 = Compound \"hafta sonu\" tokens=[0] head=0\n"));
    Assert.assertTrue(
        mergeOut.contains("\n0\tHafta sonlarında\t[hafta sonu:Noun;Compound]")
            && mergeOut.contains("\t1:Compound\n"));
  }

  @Test
  public void formatsDiscontinuousNestedAndVoiceDerivedSpans() {
    SentenceAnalysis base = plainMorphology.analyzeAndDisambiguate(
        "Ok bir kere yaydan çıkmıştı ve konu göz önünde bulunduruldu.");
    List<MweSpan> spans = MweSpan.sortAndAssignIds(List.of(
        MweSpan.candidate(MweType.VID, "ok yaydan çıkmak", new int[]{0, 3, 4}, 4, List.of()),
        MweSpan.candidate(MweType.FIXED, "bir kere", new int[]{1, 2}, 2, List.of()),
        MweSpan.candidate(
            MweType.LVC,
            "göz önünde bulundurmak",
            new int[]{7, 8, 9},
            9,
            List.of(TurkishMorphotactics.pass)),
        MweSpan.candidate(MweType.COMPOUND, "göz önü", new int[]{7, 8}, 8, List.of())));
    SentenceAnalysis annotated =
        new SentenceAnalysis(base.getSentence(), base.getWordAnalyses(), spans);

    String out = annotated.format();
    Assert.assertTrue(
        out.contains("# mwe 1 = VID \"ok yaydan çıkmak\" tokens=[0,3,4] head=4\n"));
    Assert.assertTrue(
        out.contains("# mwe 2 = Fixed \"bir kere\" tokens=[1,2] head=2\n"));
    Assert.assertTrue(
        out.contains(
            "# mwe 3 = LVC \"göz önünde bulundurmak\" voice=Pass tokens=[7,8,9] head=9\n"));
    Assert.assertTrue(
        out.contains("# mwe 4 = Compound \"göz önü\" tokens=[7,8] head=8\n"));
    Assert.assertTrue(out.contains("\n0\tOk\t") && out.contains("\t1:VID\n"));
    Assert.assertTrue(out.contains("\n1\tbir\t") && out.contains("\t2:Fixed\n"));
    Assert.assertTrue(out.contains("\n3\tyaydan\t") && out.contains("\t1\n"));
    Assert.assertTrue(out.contains("\n4\tçıkmıştı\t") && out.contains("\t1\n"));
    Assert.assertTrue(out.contains("\n7\tgöz\t") && out.contains("\t3:LVC;4:Compound\n"));
    Assert.assertTrue(out.contains("\n8\tönünde\t") && out.contains("\t3;4\n"));
    Assert.assertTrue(out.contains("\n9\tbulunduruldu\t") && out.contains("\t3\n"));
  }

  @Test
  public void multiSentenceAndHeaderlessOptionsWorkCleanly() {
    SentenceAnalysis s1 = plainMorphology.analyzeAndDisambiguate("Ali geldi.");
    SentenceAnalysis s2 = plainMorphology.analyzeAndDisambiguate("Ayşe gitti.");
    String doc = ZemberekSentenceFormatter.DEFAULT.formatSentences(List.of(s1, s2));
    Assert.assertTrue(doc.startsWith("# sent_id = 1\n# text = Ali geldi.\n"));
    Assert.assertTrue(doc.contains("\n\n# sent_id = 2\n# text = Ayşe gitti.\n"));

    ZemberekSentenceFormatter bare = ZemberekSentenceFormatter.builder()
        .includeHeader(false)
        .includeMweColumn(false)
        .build();
    String bareOut = bare.formatSentence(s1);
    Assert.assertFalse(bareOut.startsWith("#"));
    Assert.assertEquals(3, bareOut.split("\n")[0].split("\t").length);
  }
}
