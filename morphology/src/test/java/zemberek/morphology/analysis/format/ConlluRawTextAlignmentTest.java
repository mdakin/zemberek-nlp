package zemberek.morphology.analysis.format;

import java.util.List;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.SentenceAnalysis;
import zemberek.tokenization.TurkishTokenizer;

public class ConlluRawTextAlignmentTest {

  private static TurkishMorphology morphology;

  @BeforeClass
  public static void setUpClass() {
    morphology = TurkishMorphology.createWithDefaults();
  }

  @Test
  public void durationNounCopulaGuardBlocksAdverbialSplitsWhileKeepingPredicates() {
    ConlluFormatter boun = ConlluFormatter.bounDefault();

    // Temporal duration adverbials stay single-token
    for (String duration : new String[]{"yıldır", "yıllardır", "gündür", "aydır", "süredir", "zamandır"}) {
      ConlluSentence sent = boun.projectSentence(
          morphology.analyzeAndDisambiguate("Üç " + duration + " bekliyoruz."));
      Assert.assertTrue(
          "Expected duration noun not to split: " + duration + " -> " + sent.toConllu(),
          sent.mwtSpans().isEmpty());
      Assert.assertTrue(
          sent.tokens().stream().anyMatch(t -> duration.equals(t.form())));
    }

    // Predicative possessive / past / non-duration copulas still split normally
    ConlluSentence pastDur = boun.projectSentence(
        morphology.analyzeAndDisambiguate("Güzel bir gündü."));
    Assert.assertEquals(1, pastDur.mwtSpans().size());
    Assert.assertEquals("gündü", pastDur.mwtSpans().get(0).form());

    ConlluSentence possDur = boun.projectSentence(
        morphology.analyzeAndDisambiguate("Bugün doğum günüdür."));
    Assert.assertEquals(1, possDur.mwtSpans().size());
    Assert.assertEquals("günüdür", possDur.mwtSpans().get(0).form());

    ConlluSentence nonDur = boun.projectSentence(
        morphology.analyzeAndDisambiguate("Ali evdedir."));
    Assert.assertEquals(1, nonDur.mwtSpans().size());
    Assert.assertEquals("evdedir", nonDur.mwtSpans().get(0).form());
  }

  @Test
  public void lexicalizedKiGuardBlocksBareTemporalAdjectivesWhileKeepingRegularKiSplits() {
    ConlluFormatter boun = ConlluFormatter.bounDefault();

    for (String adj : new String[]{"Önceki", "Sonraki", "Evvelki"}) {
      ConlluSentence sent = boun.projectSentence(
          morphology.analyzeAndDisambiguate(adj + " gün geldik."));
      Assert.assertTrue(
          "Expected lexicalized -ki adjective not to split: " + adj,
          sent.mwtSpans().isEmpty());
      Assert.assertEquals(adj, sent.tokenById(1).form());
      Assert.assertEquals("ADJ", sent.tokenById(1).upos());
    }

    // Regular locative -ki and inflected pronominal -kiler still split
    ConlluSentence locKi = boun.projectSentence(
        morphology.analyzeAndDisambiguate("Evdeki kitaplar."));
    Assert.assertEquals(1, locKi.mwtSpans().size());
    Assert.assertEquals("Evdeki", locKi.mwtSpans().get(0).form());

    ConlluSentence pronKi = boun.projectSentence(
        morphology.analyzeAndDisambiguate("Öncekiler gitti."));
    Assert.assertEquals(1, pronKi.mwtSpans().size());
    Assert.assertEquals("Öncekiler", pronKi.mwtSpans().get(0).form());
  }

  @Test
  public void spanPreservingProjectionKeepsOriginalCurlyQuotesApostrophesAndDashes() {
    ConlluFormatter boun = ConlluFormatter.bounDefault();
    String text = "“İstanbul’daydı” – Ankara’da değil.";
    SentenceAnalysis sa = morphology.analyzeAndDisambiguate(text);
    ConlluSentence sent = boun.projectSentence("span-1", sa);

    Assert.assertEquals("“", sent.tokenById(1).form());
    Assert.assertTrue(sent.tokenById(1).misc().contains("SpaceAfter=No"));

    Assert.assertEquals(1, sent.mwtSpans().size());
    Assert.assertEquals("İstanbul’daydı", sent.mwtSpans().get(0).form());
    Assert.assertTrue(sent.mwtSpans().get(0).misc().contains("SpaceAfter=No"));
    Assert.assertEquals("İstanbul’da", sent.tokenById(2).form());
    Assert.assertEquals("ydı", sent.tokenById(3).form());

    Assert.assertEquals("”", sent.tokenById(4).form());
    Assert.assertEquals("–", sent.tokenById(5).form());
    Assert.assertEquals("Ankara’da", sent.tokenById(6).form());
  }

  @Test
  public void customUdTokenizerOverloadWorksWithoutRebuildingMorphology() {
    ConlluFormatter boun = ConlluFormatter.bounDefault();
    String text = "Türk-İş \"geldi.\" dedi.";
    SentenceAnalysis sa = morphology.analyzeAndDisambiguate(text, TurkishTokenizer.UD_BOUN);
    ConlluSentence sent = boun.projectSentence("ud-1", sa);
    List<String> forms = sent.tokens().stream().map(ConlluToken::form).toList();
    Assert.assertEquals(List.of("Türk", "-", "İş", "\"", "geldi", ".\"", "dedi", "."), forms);
    Assert.assertEquals("PUNCT", sent.tokenById(6).upos());
  }
}
