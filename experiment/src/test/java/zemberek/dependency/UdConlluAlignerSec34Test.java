package zemberek.dependency;

import java.util.List;
import java.util.Random;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.format.ConlluFormatter;
import zemberek.morphology.analysis.format.ConlluFormatter.Dialect;
import zemberek.morphology.analysis.format.ConlluSentence;
import zemberek.morphology.analysis.format.ConlluToken;

public class UdConlluAlignerSec34Test {

  private static TurkishMorphology morphology;

  @BeforeClass
  public static void setUpClass() {
    morphology = TurkishMorphology.createWithDefaults();
  }

  @Test
  public void rescuesSplitDirCopulaEncliticsAcrossAllAllomorphs() {
    String[] forms = {"dir", "dır", "dur", "dür", "tir", "tır", "tur", "tür", "dirler", "dırlar", "turlar"};
    for (String f : forms) {
      ConlluToken dummy = ConlluToken.ofMorphology(2, f, "_", "AUX", "Zero", "_", "_", 0);
      ConlluToken rescued = UdConlluAligner.tryRescueBoundCopulaDir(dummy, Dialect.UD_TURKIC_BOUN);
      Assert.assertNotNull("Expected -dIr rescue for " + f, rescued);
      Assert.assertEquals("i", rescued.lemma());
      Assert.assertEquals("AUX", rescued.upos());
      Assert.assertEquals("Zero", rescued.xpos());
      Assert.assertTrue(rescued.feats().contains("Mood=Gen"));
      Assert.assertTrue(rescued.feats().contains(f.length() == 6 ? "Number=Plur" : "Number=Sing"));
    }

    // End-to-end alignTreebank fallback on split VERB + tur / tür / dır
    String conllu =
        "# sent_id = dir_1\n"
            + "# text = Sonuç verilmiştir.\n"
            + "1\tSonuç\tsonuç\tNOUN\t_\tCase=Nom|Number=Sing|Person=3\t2\tnsubj\t_\t_\n"
            + "2-3\tverilmiştir\t_\t_\t_\t_\t_\t_\t_\tSpaceAfter=No\n"
            + "2\tverilmiş\tver\tVERB\tPtcp\tEvident=Nfh|Polarity=Pos|Tense=Past|Voice=Pass\t0\troot\t_\t_\n"
            + "3\ttir\ti\tAUX\tZero\tMood=Gen|Number=Sing|Person=3|Tense=Pres\t2\tcop\t_\t_\n"
            + "4\t.\t.\tPUNCT\tStop\t_\t2\tpunct\t_\t_\n";
    List<ConlluSentence> gold = ConlluSentence.parseAll(conllu);
    UdConlluAligner aligner = new UdConlluAligner(morphology, ConlluFormatter.bounDefault());
    ConlluSentence aligned = aligner.alignTreebank(gold, false).alignedSentences().get(0);
    ConlluToken auxTok = aligned.tokenById(3);
    Assert.assertEquals("AUX", auxTok.upos());
    Assert.assertEquals("Zero", auxTok.xpos());
    Assert.assertEquals("i", auxTok.lemma());
    Assert.assertTrue(auxTok.feats().contains("Mood=Gen"));
  }

  @Test
  public void mwtUnsplitDropoutCollapsesEligibleMwtsAndPreservesTreeValidity() {
    String conllu =
        "# sent_id = drop_1\n"
            + "# text = Evdeki çocuk gidiyordu.\n"
            + "1-2\tEvdeki\t_\t_\t_\t_\t_\t_\t_\t_\n"
            + "1\tEvde\tev\tNOUN\t_\tCase=Loc|Number=Sing|Person=3\t3\tamod\t_\t_\n"
            + "2\tki\tki\tPART\tAttr\t_\t1\tdep:der\t_\t_\n"
            + "3\tçocuk\tçocuk\tNOUN\t_\tCase=Nom|Number=Sing|Person=3\t4\tnsubj\t_\t_\n"
            + "4-5\tgidiyordu\t_\t_\t_\t_\t_\t_\t_\tSpaceAfter=No\n"
            + "4\tgidiyor\tgit\tVERB\t_\tAspect=Prog|Number=Sing|Person=3|Polarity=Pos|Tense=Pres\t0\troot\t_\t_\n"
            + "5\tdu\ti\tAUX\tZero\tAspect=Perf|Evident=Fh|Number=Sing|Person=3|Tense=Past\t4\tcop\t_\t_\n"
            + "6\t.\t.\tPUNCT\tStop\t_\t4\tpunct\t_\t_\n";
    ConlluSentence sent = ConlluSentence.parseAll(conllu).get(0);
    UdConlluAligner aligner = new UdConlluAligner(morphology, ConlluFormatter.bounDefault());

    // Probability 1.0 collapses both eligible MWTs (Evdeki and gidiyordu) into 4 tokens total
    ConlluSentence collapsed = aligner.collapseSelectedMwts(sent, 1.0, new Random(1L));
    Assert.assertEquals(4, collapsed.size());
    Assert.assertTrue(collapsed.mwtSpans().isEmpty());
    Assert.assertEquals("Evdeki", collapsed.tokenById(1).form());
    Assert.assertEquals(2, collapsed.tokenById(1).head()); // points to 'çocuk' (was 3 -> now 2)
    Assert.assertEquals("çocuk", collapsed.tokenById(2).form());
    Assert.assertEquals(3, collapsed.tokenById(2).head()); // points to 'gidiyordu' (was 4 -> now 3)
    Assert.assertEquals("gidiyordu", collapsed.tokenById(3).form());
    Assert.assertEquals(0, collapsed.tokenById(3).head());
    Assert.assertEquals("root", collapsed.tokenById(3).deprel());
    Assert.assertEquals("VERB", collapsed.tokenById(3).upos());
    Assert.assertEquals(".", collapsed.tokenById(4).form());
    Assert.assertEquals(3, collapsed.tokenById(4).head());
    Assert.assertEquals("SpaceAfter=No", collapsed.tokenById(3).misc());

    // Probability 0.0 is a no-op
    ConlluSentence untouched = aligner.collapseSelectedMwts(sent, 0.0, new Random(1L));
    Assert.assertEquals(6, untouched.size());
    Assert.assertEquals(2, untouched.mwtSpans().size());
  }
}
