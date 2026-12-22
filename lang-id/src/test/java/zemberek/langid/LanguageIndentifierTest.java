package zemberek.langid;

import java.io.IOException;
import java.util.List;
import org.junit.Assert;
import org.junit.Test;
import zemberek.core.hash.MultiLevelMphf;
import zemberek.langid.model.CharNgramLanguageModel;
import zemberek.langid.model.CompressedCharNgramModel;

public class LanguageIndentifierTest {

  @Test
  public void allModelTest() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModels();
    Assert.assertEquals("tr", lid.identify("merhaba dünya ve tüm gezegenler"));
    Assert.assertEquals("en", lid.identify("hello world and all the planets what is this?"));
    Assert.assertEquals("es", lid.identify("Hola mundo y todos los planetas"));
    Assert.assertEquals("fr", lid.identify("Bonjour tout le monde et toutes les planètes"));
    Assert
        .assertEquals("az", lid.identify("Salam dünya və bütün planetlərin bu həqiqətən pis olur"));
  }

  @Test
  public void allModelSamplingTest() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModels();
    Assert.assertEquals("tr", lid.identify("merhaba dünya ve tüm gezegenler", 20));
    Assert.assertEquals("en", lid.identify("hello world and all the planets what is this?", 20));
    Assert.assertEquals("es", lid.identify("Hola mundo y todos los planetas", 20));
    Assert.assertEquals("fr", lid.identify("Bonjour tout le monde et toutes les planètes", 20));
    Assert.assertEquals("az",
        lid.identify("Salam dünya və bütün planetlərin bu həqiqətən pis olur", 20));
  }

  @Test
  public void allModelFastSamplingTest() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModels();
    Assert.assertEquals("tr", lid.identifyFast("merhaba dünya ve tüm gezegenler", 20));
    Assert
        .assertEquals("en", lid.identifyFast("hello world and all the planets what is this?", 20));
    Assert.assertEquals("es", lid.identifyFast("Hola mundo y todos los planetas", 20));
    Assert.assertEquals("fr", lid.identifyFast("Bonjour tout le monde et toutes les planètes", 20));
    Assert.assertEquals("az",
        lid.identifyFast("Salam dünya və bütün planetlərin bu həqiqətən pis olur", 20));
  }

  @Test
  public void modelGroupTest() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModelGroup("tr_group");
    Assert.assertEquals("tr", lid.identify("merhaba dünya ve tüm gezegenler"));
    Assert.assertEquals("unk", lid.identify("Hola mundo y todos los planetas"));
  }

  @Test
  public void testContainsLanguage() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModels();
    String tr_es = "merhaba dünya ve tüm gezegenler Hola mundo y todos los planetas";
    Assert.assertTrue(lid.containsLanguage(tr_es, "tr", 20));
    Assert.assertTrue(lid.containsLanguage(tr_es, "es", 20));

    Assert.assertFalse(lid.containsLanguage(tr_es, "ar", 20));

    String es_en = "Hola mundo y todos los planetas " +
        "The state is that great fiction by which everyone tries to live at the expense of everyone else";
    Assert.assertTrue(lid.containsLanguage(es_en, "es", 20));
    Assert.assertTrue(lid.containsLanguage(es_en, "en", 20));
    Assert.assertFalse(lid.containsLanguage(es_en, "tr", 20));
    Assert.assertFalse(lid.containsLanguage(es_en, "ar", 20));
  }

  @Test
  public void getLanguagesTest() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModelGroup("tr_group");
    Assert.assertTrue(lid.getLanguages().contains("tr"));
    Assert.assertTrue(lid.getLanguages().contains("en"));
    Assert.assertFalse(lid.getLanguages().contains("unk"));
    Assert.assertFalse(lid.getLanguages().contains("ar"));
  }

  @Test
  public void rangeGramProbabilityAndBoundsTest() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModels();
    String sample = "merhaba dünya hello 😀 \u2603\u2604\u2605 a\u2603\u2604 th\u2603";
    int emptyHash = MultiLevelMphf.hash("", -1);
    for (CharNgramLanguageModel model : lid.getModels()) {
      int order = model.getOrder();
      for (int len = 0; len <= order; len++) {
        for (int start = 0; start + len <= sample.length(); start++) {
          int h = MultiLevelMphf.hash(sample, start, len, -1);
          double expected = model.gramProbability(sample.substring(start, start + len));
          Assert.assertEquals(Double.doubleToRawLongBits(expected),
              Double.doubleToRawLongBits(model.gramProbability(sample, start, len, h)));
        }
      }
      Assert.assertEquals(-16.0, model.gramProbability("\u2603\u2604\u2605"), 0.0);
      Assert.assertEquals(CompressedCharNgramModel.UNK_CHAR_PENALTY,
          model.gramProbability("abc", 3, 0, emptyHash), 0.0);
      Assert.assertThrows(IllegalArgumentException.class, () -> model.gramProbability("abcd"));
      for (int badLen : new int[]{-1, order + 1}) {
        Assert.assertThrows(IllegalArgumentException.class,
            () -> model.gramProbability("abcdef", 1, badLen, 0));
      }
      Assert.assertThrows(NullPointerException.class,
          () -> model.gramProbability(null, 0, 0, emptyHash));
      for (int[] bad : new int[][]{{-1, 0}, {4, 0}, {99, 0}, {2, 2}}) {
        Assert.assertThrows(IndexOutOfBoundsException.class,
            () -> model.gramProbability("abc", bad[0], bad[1], emptyHash));
      }
    }
  }

  @Test
  public void bundledModelsScoreParityTest() throws IOException {
    LanguageIdentifier lid = LanguageIdentifier.fromInternalModels();
    Assert.assertEquals(LanguageIdentifier.UNKNOWN, lid.identify("ab"));
    Assert.assertTrue(lid.getScores("ab", 20).isEmpty());
    Assert.assertFalse(lid.getScores("abc", 20).isEmpty());
    String tr = "merhaba dünya ve tüm gezegenler";
    List<LanguageIdentifier.IdResult> fullScores = lid.getScores(tr, -1);
    Assert.assertEquals("tr", fullScores.get(0).id);
    Assert.assertEquals(lid.identify(tr), fullScores.get(0).id);
    Assert.assertEquals(lid.identifyFast(tr, 20), lid.getScoresFast(tr, 20).get(0).id);
    String clean = LanguageIdentifier.preprocess(tr);
    int order = lid.order, gramLimit = clean.length() - order + 1;
    for (LanguageIdentifier.IdResult res : fullScores) {
      CharNgramLanguageModel model = lid.getModels().stream()
          .filter(m -> m.getId().equals(res.id)).findFirst().orElseThrow();
      double expected = 0;
      for (int i = 0, p = 0, start = 0; i < gramLimit; i++) {
        expected += model.gramProbability(clean.substring(p, p + order));
        if ((p += 3) >= gramLimit) {
          p = ++start;
        }
      }
      Assert.assertEquals("Score mismatch for " + res.id,
          Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(res.score));
    }
  }
}
