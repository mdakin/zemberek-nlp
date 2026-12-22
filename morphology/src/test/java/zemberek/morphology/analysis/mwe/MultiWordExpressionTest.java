package zemberek.morphology.analysis.mwe;

import java.util.List;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.core.turkish.PrimaryPos;
import zemberek.core.turkish.SecondaryPos;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.SingleAnalysis;
import zemberek.morphology.analysis.WordAnalysis;
import zemberek.morphology.morphotactics.TurkishMorphotactics;

public class MultiWordExpressionTest {

  private static TurkishMorphology defaultMorphology;
  private static TurkishMorphology mweMorphology;

  @BeforeClass
  public static void setUp() {
    defaultMorphology = TurkishMorphology.createWithDefaults();
    mweMorphology = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions()
        .build();
  }

  private static SingleAnalysis assertFirstParse(
      TurkishMorphology morphology, String input, String expectedLemma) {
    var analysis = morphology.analyze(input);
    Assert.assertTrue("Expected valid analysis for: " + input, analysis.isCorrect());
    var first = analysis.getAnalysisResults().getFirst();
    Assert.assertEquals(expectedLemma, first.getDictionaryItem().lemma);
    return first;
  }

  private static List<String> tokenSurfaces(List<WordAnalysis> analyses) {
    return analyses.stream().map(WordAnalysis::getInput).toList();
  }

  @Test
  public void defaultBehaviorIsUnchangedWhenFlagIsOff() {
    Assert.assertNull(defaultMorphology.getMweAnalyzer());
    Assert.assertNotNull(mweMorphology.getMweAnalyzer());

    Assert.assertEquals(
        List.of("Abur", "cuburlar", "yedik", "."),
        tokenSurfaces(defaultMorphology.analyzeSentence("Abur cuburlar yedik.")));

    Assert.assertEquals(
        List.of("Abur cuburlar", "yedik", "."),
        tokenSurfaces(mweMorphology.analyzeSentence("Abur cuburlar yedik.")));
  }

  @Test
  public void defaultMweDictionaryLoadsCleanly() {
    var lex = MultiWordExpressionLexicon.getDefault();
    Assert.assertTrue("Expected starter entries in tr/mwe.dict", lex.size() >= 70);
    Assert.assertTrue(lex.getMaxTokenCount() >= 4);
  }

  @Test
  public void fixedReduplicationsBareAndInflected() {
    var bare = assertFirstParse(mweMorphology, "abur cubur", "abur cubur");
    Assert.assertEquals(PrimaryPos.Noun, bare.getPos());

    var sent = mweMorphology.analyzeSentence("Abur cuburlardan uzak dur.");
    Assert.assertEquals(List.of("Abur cuburlardan", "uzak", "dur", "."), tokenSurfaces(sent));
    var sa = sent.getFirst().getAnalysisResults().getFirst();
    Assert.assertEquals("abur cubur", sa.getDictionaryItem().lemma);
    Assert.assertEquals("abur cubur", sa.getStem());
    Assert.assertEquals("lardan", sa.getEnding());
    Assert.assertTrue(sa.containsMorpheme(TurkishMorphotactics.a3pl));
    Assert.assertTrue(sa.containsMorpheme(TurkishMorphotactics.abl));

    // Monosyllabic head 'çöp' defaults to NoVoicing; 'abuk sabuk' has explicit NoVoicing
    assertFirstParse(mweMorphology, "çer çöpü", "çer çöp");
    Assert.assertFalse(mweMorphology.analyze("çer çöbü").isCorrect());
    assertFirstParse(mweMorphology, "abuk sabukluk", "abuk sabuk");
    Assert.assertFalse(mweMorphology.analyze("abuk sabuğu").isCorrect());

    // Uninflecting Adverb reduplication
    var advSent = mweMorphology.analyzeSentence("Apar topar çıktı.");
    Assert.assertEquals(List.of("Apar topar", "çıktı", "."), tokenSurfaces(advSent));
    Assert.assertEquals(
        PrimaryPos.Adverb, advSent.getFirst().getAnalysisResults().getFirst().getPos());
  }

  @Test
  public void spacedVerbDerivedCompoundsAndCommaSeparation() {
    var sent = mweMorphology.analyzeSentence("Gel gitler yaşıyor.");
    Assert.assertEquals(List.of("Gel gitler", "yaşıyor", "."), tokenSurfaces(sent));
    var sa = sent.getFirst().getAnalysisResults().getFirst();
    Assert.assertEquals("gel git", sa.getDictionaryItem().lemma);
    Assert.assertEquals("ler", sa.getEnding());
    Assert.assertEquals(PrimaryPos.Noun, sa.getPos());

    // Monosyllabic head 'git' stays unvoiced as Noun
    assertFirstParse(mweMorphology, "gel giti", "gel git");
    Assert.assertFalse(mweMorphology.analyze("gel gidi").isCorrect());

    // Punctuation boundary keeps verbs separate
    Assert.assertEquals(
        List.of("Buraya", "gel", ",", "git", "!"),
        tokenSurfaces(mweMorphology.analyzeSentence("Buraya gel, git!")));
  }

  @Test
  public void spacedCompoundP3sgCompounds() {
    var sent = mweMorphology.analyzeSentence("Hafta sonlarında gezeriz.");
    Assert.assertEquals(List.of("Hafta sonlarında", "gezeriz", "."), tokenSurfaces(sent));
    var hs = sent.getFirst();
    Assert.assertEquals("hafta sonu", hs.getAnalysisResults().getFirst().getDictionaryItem().lemma);
    Assert.assertTrue(hs.stream().anyMatch(a ->
        a.containsMorpheme(TurkishMorphotactics.a3pl)
            && a.containsMorpheme(TurkishMorphotactics.p3sg)
            && a.containsMorpheme(TurkishMorphotactics.loc)));

    var hsd = mweMorphology.analyze("hafta sonunda");
    Assert.assertTrue(hsd.isCorrect());
    Assert.assertTrue(hsd.stream().anyMatch(a ->
        !a.containsMorpheme(TurkishMorphotactics.p2sg)
            && a.containsMorpheme(TurkishMorphotactics.loc)));
    Assert.assertTrue(hsd.stream().anyMatch(a ->
        a.containsMorpheme(TurkishMorphotactics.p3sg)
            && a.containsMorpheme(TurkishMorphotactics.loc)));
    Assert.assertFalse(mweMorphology.analyze("hafta sonuda").isCorrect());

    assertFirstParse(mweMorphology, "iş birliğine", "iş birliği");
    assertFirstParse(mweMorphology, "iş birlikleri", "iş birliği");
    Assert.assertFalse(mweMorphology.analyze("iş birliğimsi").getAnalysisResults().stream()
        .anyMatch(a -> a.getEnding().equals("imsi")));

    var sk = mweMorphology.analyze("söz konusu");
    Assert.assertTrue(sk.isCorrect());
    Assert.assertTrue(sk.stream().anyMatch(a -> a.getPos() == PrimaryPos.Adjective));
    Assert.assertTrue(sk.stream().anyMatch(a -> a.getPos() == PrimaryPos.Noun));
  }

  @Test
  public void longestMatchFixedFunctionWords() {
    var s3 = mweMorphology.analyzeSentence("Bunun yanı sıra yeni kararlar alındı.");
    Assert.assertEquals("Bunun yanı sıra", s3.getFirst().getInput());
    Assert.assertEquals(
        "bunun yanı sıra", s3.getFirst().getAnalysisResults().getFirst().getDictionaryItem().lemma);
    Assert.assertEquals(
        PrimaryPos.Adverb, s3.getFirst().getAnalysisResults().getFirst().getPos());

    var s2 = mweMorphology.analyzeSentence("Kitabın yanı sıra defter aldım.");
    Assert.assertEquals("Kitabın", s2.get(0).getInput());
    Assert.assertEquals("yanı sıra", s2.get(1).getInput());
    Assert.assertEquals(
        PrimaryPos.PostPositive, s2.get(1).getAnalysisResults().getFirst().getPos());
  }

  @Test
  public void multiWordProperNounsSpacedHyphenatedAndAllCaps() {
    for (var expr : List.of("Runge Kutta'nın", "Runge-Kutta'nın", "Runge–Kutta’nın")) {
      var parse = assertFirstParse(mweMorphology, expr, "Runge Kutta");
      Assert.assertEquals(SecondaryPos.ProperNoun, parse.getDictionaryItem().secondaryPos);
      Assert.assertTrue(parse.containsMorpheme(TurkishMorphotactics.gen));
    }

    assertFirstParse(mweMorphology, "Navier Stokes'un", "Navier Stokes");
    assertFirstParse(mweMorphology, "GAUSS SEIDEL'in", "Gauss Seidel");
    assertFirstParse(mweMorphology, "SRI LANKA'da", "Sri Lanka");
    assertFirstParse(mweMorphology, "Monte Carlo'ya", "Monte Carlo");
    assertFirstParse(mweMorphology, "New York'ta", "New York");

    var tdk = mweMorphology.analyzeSentence("Türk Dil Kurumu'na başvurduk.");
    Assert.assertEquals(List.of("Türk Dil Kurumu'na", "başvurduk", "."), tokenSurfaces(tdk));
    var tdkWa = tdk.getFirst();
    Assert.assertTrue(tdkWa.stream().anyMatch(a ->
        a.getDictionaryItem().lemma.equals("Türk Dil Kurumu")
            && a.getDictionaryItem().secondaryPos == SecondaryPos.ProperNoun
            && !a.containsMorpheme(TurkishMorphotactics.p2sg)
            && a.containsMorpheme(TurkishMorphotactics.dat)));
    Assert.assertTrue(tdkWa.stream().anyMatch(a ->
        a.getDictionaryItem().lemma.equals("Türk Dil Kurumu")
            && a.containsMorpheme(TurkishMorphotactics.p3sg)
            && a.containsMorpheme(TurkishMorphotactics.dat)));
    Assert.assertFalse(mweMorphology.analyze("Türk Dil Kurumu'ya").isCorrect());

    var tbmm = mweMorphology.analyzeSentence("Türkiye Büyük Millet Meclisi'nde toplandı.");
    Assert.assertEquals("Türkiye Büyük Millet Meclisi'nde", tbmm.getFirst().getInput());
    Assert.assertEquals(
        "Türkiye Büyük Millet Meclisi",
        tbmm.getFirst().getAnalysisResults().getFirst().getDictionaryItem().lemma);

    var bm = assertFirstParse(mweMorphology, "Birleşmiş Milletler'in", "Birleşmiş Milletler");
    Assert.assertTrue(bm.containsMorpheme(TurkishMorphotactics.a3pl));
  }

  @Test
  public void productiveMReduplicationAndNegativeGuards() {
    var sent = mweMorphology.analyzeSentence("Kitap mitaplar aldık.");
    Assert.assertEquals(List.of("Kitap mitaplar", "aldık", "."), tokenSurfaces(sent));
    var sa = sent.getFirst().getAnalysisResults().getFirst();
    Assert.assertEquals("kitap mitap", sa.getDictionaryItem().lemma);
    Assert.assertEquals("lar", sa.getEnding());
    Assert.assertTrue(sa.containsMorpheme(TurkishMorphotactics.a3pl));

    // Voicing (kitap -> mitabı), vowel-initial (ekmek -> mekmekten), and vowel-drop (şehir -> mehri)
    assertFirstParse(mweMorphology, "kitap mitabı", "kitap mitap");
    var em = assertFirstParse(mweMorphology, "ekmek mekmekten", "ekmek mekmek");
    Assert.assertTrue(em.containsMorpheme(TurkishMorphotactics.abl));
    assertFirstParse(mweMorphology, "şehir mehri", "şehir mehir");

    // Negative guards: short words ("bu mu") and real dictionary words ("araba maraba") stay split
    Assert.assertEquals(4, mweMorphology.analyzeSentence("Bu mu doğru?").size());
    Assert.assertEquals(4, mweMorphology.analyzeSentence("Araba maraba geldi.").size());

    // Opt-out flag disables productive m-reduplication while keeping dictionary MWEs
    var dictOnly = TurkishMorphology.builder()
        .useDefaultLexicon()
        .enableMultiWordExpressions()
        .disableProductiveMReduplication()
        .build();
    Assert.assertEquals(4, dictOnly.analyzeSentence("Kitap mitaplar aldık.").size());
    Assert.assertEquals(3, dictOnly.analyzeSentence("Abur cuburlar yedik.").size());
  }

  @Test
  public void ignoreDiacriticsWorksAcrossMwePrefixesAndHeads() {
    var asciiMorph = TurkishMorphology.builder()
        .useDefaultLexicon()
        .ignoreDiacriticsInAnalysis()
        .enableMultiWordExpressions()
        .build();

    assertFirstParse(asciiMorph, "cer copu", "çer çöp");
    assertFirstParse(asciiMorph, "is birligine", "iş birliği");
    assertFirstParse(asciiMorph, "ote yandan", "öte yandan");
    assertFirstParse(asciiMorph, "Turk Dil Kurumu'na", "Türk Dil Kurumu");
  }

  @Test
  public void customDomainGazetteerAndDisambiguationIntegration() {
    var customLex = MultiWordExpressionLexicon.builder()
        .addDefault()
        .addLines(
            "Levenberg Marquardt [P:Noun, Prop; Pr:markart; Mwe:Proper]",
            "kalp krizi [P:Noun; A:CompoundP3sg; HeadRoot:kriz; Mwe:Compound]")
        .build();

    var customMorph = TurkishMorphology.builder()
        .useDefaultLexicon()
        .setMweLexicon(customLex)
        .build();

    var disamb = customMorph.analyzeAndDisambiguate(
        "Levenberg-Marquardt'la ve Runge Kutta'yla abur cubur problemleri çözdük.");
    Assert.assertEquals(7, disamb.size());
    Assert.assertEquals(
        "Levenberg Marquardt", disamb.bestAnalysis().get(0).getDictionaryItem().lemma);
    Assert.assertEquals(
        "Runge Kutta", disamb.bestAnalysis().get(2).getDictionaryItem().lemma);
    Assert.assertEquals(
        "abur cubur", disamb.bestAnalysis().get(3).getDictionaryItem().lemma);

    assertFirstParse(customMorph, "kalp krizinden", "kalp krizi");
  }
}
