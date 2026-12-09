package zemberek.morphology.analysis;

import java.util.List;
import org.junit.Assert;
import org.junit.Test;
import zemberek.core.turkish.SecondaryPos;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.lexicon.RootLexicon;

public class UnidentifiedTokenAnalyzerTest {

  @Test
  public void classifyNumeralValidFormats() {
    // Cardinal
    Assert.assertEquals(List.of(SecondaryPos.Cardinal), UnidentifiedTokenAnalyzer.classifyNumeral("0"));
    Assert.assertEquals(List.of(SecondaryPos.Cardinal), UnidentifiedTokenAnalyzer.classifyNumeral("42"));
    Assert.assertEquals(List.of(SecondaryPos.Cardinal), UnidentifiedTokenAnalyzer.classifyNumeral("+10"));
    Assert.assertEquals(List.of(SecondaryPos.Cardinal), UnidentifiedTokenAnalyzer.classifyNumeral("-7"));

    // Ordinal (must not also emit Distribution)
    Assert.assertEquals(List.of(SecondaryPos.Ordinal), UnidentifiedTokenAnalyzer.classifyNumeral("1."));
    Assert.assertEquals(List.of(SecondaryPos.Ordinal), UnidentifiedTokenAnalyzer.classifyNumeral("5."));
    Assert.assertEquals(List.of(SecondaryPos.Ordinal), UnidentifiedTokenAnalyzer.classifyNumeral("-3."));

    // Range & Ratio
    Assert.assertEquals(List.of(SecondaryPos.Range), UnidentifiedTokenAnalyzer.classifyNumeral("1-5"));
    Assert.assertEquals(List.of(SecondaryPos.Range), UnidentifiedTokenAnalyzer.classifyNumeral("-5-10"));
    Assert.assertEquals(List.of(SecondaryPos.Ratio), UnidentifiedTokenAnalyzer.classifyNumeral("1/2"));
    Assert.assertEquals(List.of(SecondaryPos.Ratio), UnidentifiedTokenAnalyzer.classifyNumeral("-3/4"));

    // Real (unambiguous)
    Assert.assertEquals(List.of(SecondaryPos.Real), UnidentifiedTokenAnalyzer.classifyNumeral("1.5"));
    Assert.assertEquals(List.of(SecondaryPos.Real), UnidentifiedTokenAnalyzer.classifyNumeral("12,5"));
    Assert.assertEquals(List.of(SecondaryPos.Real), UnidentifiedTokenAnalyzer.classifyNumeral("-3.14"));
    Assert.assertEquals(List.of(SecondaryPos.Real), UnidentifiedTokenAnalyzer.classifyNumeral("0.30"));
    Assert.assertEquals(List.of(SecondaryPos.Real), UnidentifiedTokenAnalyzer.classifyNumeral("24.00"));
    Assert.assertEquals(List.of(SecondaryPos.Real), UnidentifiedTokenAnalyzer.classifyNumeral("12.60"));

    // Real + Clock ambiguity with dot separator
    Assert.assertEquals(
        List.of(SecondaryPos.Real, SecondaryPos.Clock),
        UnidentifiedTokenAnalyzer.classifyNumeral("12.30"));
    Assert.assertEquals(
        List.of(SecondaryPos.Real, SecondaryPos.Clock),
        UnidentifiedTokenAnalyzer.classifyNumeral("9.30"));
    Assert.assertEquals(
        List.of(SecondaryPos.Real, SecondaryPos.Clock),
        UnidentifiedTokenAnalyzer.classifyNumeral("20.00"));
    Assert.assertEquals(
        List.of(SecondaryPos.Real, SecondaryPos.Clock),
        UnidentifiedTokenAnalyzer.classifyNumeral("00.00"));

    // Clock (colon separator, HH:MM and HH:MM:SS)
    Assert.assertEquals(List.of(SecondaryPos.Clock), UnidentifiedTokenAnalyzer.classifyNumeral("20:30"));
    Assert.assertEquals(List.of(SecondaryPos.Clock), UnidentifiedTokenAnalyzer.classifyNumeral("0:30"));
    Assert.assertEquals(List.of(SecondaryPos.Clock), UnidentifiedTokenAnalyzer.classifyNumeral("00:00"));
    Assert.assertEquals(List.of(SecondaryPos.Clock), UnidentifiedTokenAnalyzer.classifyNumeral("10:24:05"));

    // Date (4-digit and 2-digit year)
    Assert.assertEquals(List.of(SecondaryPos.Date), UnidentifiedTokenAnalyzer.classifyNumeral("1.1.2014"));
    Assert.assertEquals(List.of(SecondaryPos.Date), UnidentifiedTokenAnalyzer.classifyNumeral("31/12/2025"));
    Assert.assertEquals(List.of(SecondaryPos.Date), UnidentifiedTokenAnalyzer.classifyNumeral("12.05.20"));
    Assert.assertEquals(List.of(SecondaryPos.Date), UnidentifiedTokenAnalyzer.classifyNumeral("1/2/99"));

    // Percentage
    Assert.assertEquals(List.of(SecondaryPos.Percentage), UnidentifiedTokenAnalyzer.classifyNumeral("%2"));
    Assert.assertEquals(List.of(SecondaryPos.Percentage), UnidentifiedTokenAnalyzer.classifyNumeral("+%5"));
    Assert.assertEquals(List.of(SecondaryPos.Percentage), UnidentifiedTokenAnalyzer.classifyNumeral("-%12.5"));
    Assert.assertEquals(List.of(SecondaryPos.Percentage), UnidentifiedTokenAnalyzer.classifyNumeral("%2,2"));
  }

  @Test
  public void classifyNumeralRejectsInvalidStems() {
    String[] invalid = {
        "", "+", "-", "%", "%2.", "%2..3", "abc-%5",
        "S3", "3G", "5..", "1.2.", "1-2-3",
        "24:00", "29:59", "10:60", "-10:20", "10:24:60", "10:24:5",
        "0.1.2020", "32.01.2020", "12.13.2020", "12.05/2020", "-1.1.2014", "1.1.201"
    };
    for (String stem : invalid) {
      Assert.assertTrue("Expected empty for " + stem,
          UnidentifiedTokenAnalyzer.classifyNumeral(stem).isEmpty());
    }
  }

  @Test
  public void analyzeOrdinalClockAndShortYearDateEndToEnd() {
    TurkishMorphology morphology = TurkishMorphology.builder()
        .setLexicon(RootLexicon.fromLines(
            "beş [P:Num,Card]",
            "beşinci [P:Num,Ord]",
            "yirmi [P:Num,Card]",
            "sıfır [P:Num,Card]"))
        .disableCache()
        .build();

    // Ordinal "5." should only produce Ordinal (no spurious Distribution)
    WordAnalysis ord = morphology.analyze("5.");
    Assert.assertEquals(1, ord.analysisCount());
    Assert.assertEquals(
        SecondaryPos.Ordinal,
        ord.getAnalysisResults().get(0).getDictionaryItem().secondaryPos);

    // HH:MM:SS clock time
    WordAnalysis clockSec = morphology.analyze("10:24:05'te");
    Assert.assertEquals(1, clockSec.analysisCount());
    Assert.assertEquals(
        SecondaryPos.Clock,
        clockSec.getAnalysisResults().get(0).getDictionaryItem().secondaryPos);

    // 2-digit year date
    WordAnalysis shortDate = morphology.analyze("12.05.20'de");
    Assert.assertEquals(1, shortDate.analysisCount());
    Assert.assertEquals(
        SecondaryPos.Date,
        shortDate.getAnalysisResults().get(0).getDictionaryItem().secondaryPos);

    // Ambiguous dot-separated clock/real ("12.20'de" -> both Real and Clock via reused analysis)
    WordAnalysis dotTime = morphology.analyze("12.20'de");
    Assert.assertEquals(2, dotTime.analysisCount());
    Assert.assertEquals(
        List.of(SecondaryPos.Real, SecondaryPos.Clock),
        dotTime.getAnalysisResults().stream()
            .map(a -> a.getDictionaryItem().secondaryPos)
            .toList());
  }

  @Test
  public void analyzeCurlyApostropheTokens() {
    TurkishMorphology morphology = TurkishMorphology.builder()
        .setLexicon(RootLexicon.fromLines(
            "üç [P:Num,Card]",
            "dört [P:Num,Card; A:Voicing]"))
        .disableCache()
        .build();

    WordAnalysis oov = morphology.analyze("Matsumoto’ya");
    Assert.assertTrue(oov.isCorrect());
    Assert.assertEquals(
        SecondaryPos.ProperNoun,
        oov.getAnalysisResults().get(0).getDictionaryItem().secondaryPos);

    WordAnalysis num = morphology.analyze("153’ü");
    Assert.assertTrue(num.isCorrect());
    Assert.assertEquals(
        SecondaryPos.Cardinal,
        num.getAnalysisResults().get(0).getDictionaryItem().secondaryPos);

    WordAnalysis roman = morphology.analyze("XIV’e");
    Assert.assertTrue(roman.isCorrect());
    Assert.assertEquals(
        SecondaryPos.RomanNumeral,
        roman.getAnalysisResults().get(0).getDictionaryItem().secondaryPos);
  }

  @Test
  public void foreignProperNounOrthographicHarmonyFallback() {
    TurkishMorphology morphology = TurkishMorphology.builder()
        .setLexicon(RootLexicon.fromLines(
            "Denver [Pr:denvır]",
            "Baltimore [Pr:baltimor]",
            "Seattle [Pr:siyatıl]",
            "Apple [Pr:epıl]",
            "Burton [Pr:börtın]",
            "Clinton [Pr:klintın]",
            "Stockholm [Pr:stokhölm]",
            "Thatcher [Pr:teçır]",
            "Charles [Pr:çarls]",
            "YouTube [Pr:yutub]",
            "ByteDance [Pr:baytdens,baytdans]",
            "File [Pr:fayl]",
            "file",
            "Ankara",
            "Bilal [A:InverseHarmony]",
            "IDEAL [A:LocaleEn, InverseHarmony]"))
        .disableCache()
        .build();

    // 1. Orthographic inflections of foreign proper nouns with phonetic [Pr:...] succeed as
    // Runtime ProperNoun analyses with the canonical lexicon lemma and true Turkish Case.
    String[][] orthoCases = {
        {"Denver'den", "Denver", "Abl"},
        {"Denver'de", "Denver", "Loc"},
        {"Baltimore'ye", "Baltimore", "Dat"},
        {"Baltimore'de", "Baltimore", "Loc"},
        {"Seattle'ye", "Seattle", "Dat"},
        {"Apple'de", "Apple", "Loc"},
        {"Apple'ye", "Apple", "Dat"},
        {"Burton'un", "Burton", "Gen"},
        {"Clinton'u", "Clinton", "Acc"},
        {"Stockholm'dan", "Stockholm", "Abl"},
        {"Thatcher'e", "Thatcher", "Dat"},
        {"Charles'e", "Charles", "Dat"},
        {"YouTube'de", "YouTube", "Loc"},
        {"YOUTUBE'DE", "YouTube", "Loc"},
        {"ByteDance'ye", "ByteDance", "Dat"},
    };
    for (String[] tc : orthoCases) {
      WordAnalysis wa = morphology.analyze(tc[0]);
      Assert.assertTrue("Expected orthographic fallback analysis for " + tc[0], wa.isCorrect());
      SingleAnalysis best = wa.getAnalysisResults().get(0);
      Assert.assertTrue("Expected Runtime attribute on fallback for " + tc[0], best.isRuntime());
      Assert.assertEquals(tc[1], best.getDictionaryItem().lemma);
      Assert.assertEquals(SecondaryPos.ProperNoun, best.getDictionaryItem().secondaryPos);
      Assert.assertTrue(
          "Expected case " + tc[2] + " in " + best.formatLong(),
          best.getMorphemes().stream().anyMatch(m -> m.id.equals(tc[2])));
    }

    // 1b. Homograph with a Turkish common noun still adds the orthographic ProperNoun fallback.
    WordAnalysis homograph = morphology.analyze("File'de");
    Assert.assertTrue(homograph.stream().anyMatch(
        a -> a.getDictionaryItem().secondaryPos == SecondaryPos.ProperNoun
            && a.isRuntime()
            && a.getDictionaryItem().lemma.equals("File")));

    // 2. Canonical phonetic inflections remain intact and non-runtime (lexicon transitions untouched).
    for (String phonetic : new String[]{
        "Denver'dan", "Baltimore'a", "Seattle'a", "Apple'da", "Clinton'a", "YouTube'da", "ByteDance'a"
    }) {
      WordAnalysis wa = morphology.analyze(phonetic);
      Assert.assertTrue("Expected lexical phonetic analysis for " + phonetic, wa.isCorrect());
      Assert.assertTrue(
          "Expected non-runtime lexicon analysis for " + phonetic,
          wa.getAnalysisResults().stream().anyMatch(a -> !a.isRuntime()));
    }

    // 3. Native proper nouns, InverseHarmony proper nouns, and garbage endings must NOT bypass rules.
    Assert.assertFalse(morphology.analyze("Ankara'ye").isCorrect());
    Assert.assertFalse(morphology.analyze("Bilal'a").isCorrect());
    Assert.assertFalse(morphology.analyze("IDEAL'da").isCorrect());
    Assert.assertFalse(morphology.analyze("Denver'xyz").isCorrect());

    // 4. CoNLL-U projection emits clean lemma and true Case instead of UNKNOWN -> Case=Nom.
    var formatter = zemberek.morphology.analysis.format.ConlluFormatter.bounDefault();
    var sentence = formatter.projectSentence(
        morphology.analyzeAndDisambiguate("Denver'den Baltimore'ye Apple'de"));
    Assert.assertEquals("Denver", sentence.tokens().get(0).lemma());
    Assert.assertEquals("PROPN", sentence.tokens().get(0).upos());
    Assert.assertTrue(sentence.tokens().get(0).feats().contains("Case=Abl"));
    Assert.assertEquals("Baltimore", sentence.tokens().get(1).lemma());
    Assert.assertTrue(sentence.tokens().get(1).feats().contains("Case=Dat"));
    Assert.assertEquals("Apple", sentence.tokens().get(2).lemma());
    Assert.assertTrue(sentence.tokens().get(2).feats().contains("Case=Loc"));
  }

  @Test
  public void defaultLexiconForeignProperNounOrthographicFallback() {
    TurkishMorphology morphology = TurkishMorphology.createWithDefaults();
    String[][] realCases = {
        {"Denver'den", "Denver", "Abl"},
        {"Baltimore'ye", "Baltimore", "Dat"},
        {"Seattle'ye", "Seattle", "Dat"},
        {"Apple'de", "Apple", "Loc"},
        {"Google'de", "Google", "Loc"},
        {"Twitter'de", "Twitter", "Loc"},
        {"Burton'un", "Burton", "Gen"},
        {"Clinton'u", "Clinton", "Acc"},
        {"Stockholm'dan", "Stockholm", "Abl"},
        {"Thatcher'e", "Thatcher", "Dat"},
        {"Charles'e", "Charles", "Dat"},
        {"YouTube'de", "YouTube", "Loc"},
        {"ByteDance'ye", "ByteDance", "Dat"},
    };
    for (String[] tc : realCases) {
      WordAnalysis wa = morphology.analyze(tc[0]);
      Assert.assertTrue("Expected analysis for " + tc[0], wa.isCorrect());
      Assert.assertTrue(
          "Expected ProperNoun with lemma " + tc[1] + " and case " + tc[2] + " for " + tc[0],
          wa.stream().anyMatch(a ->
              a.getDictionaryItem().secondaryPos == SecondaryPos.ProperNoun
                  && a.getDictionaryItem().lemma.equals(tc[1])
                  && a.getMorphemes().stream().anyMatch(m -> m.id.equals(tc[2]))));
    }
    Assert.assertFalse(morphology.analyze("Ankara'ye").isCorrect());
    Assert.assertFalse(morphology.analyze("Senegal'a").isCorrect());
  }
}
