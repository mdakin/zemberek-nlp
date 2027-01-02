package zemberek.apps.demo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import zemberek.apps.demo.ZemberekDemoServer.MorphExportDto;
import zemberek.apps.demo.ZemberekDemoServer.MorphFormatMeta;
import zemberek.apps.demo.ZemberekDemoServer.MorphFormatValueDto;
import zemberek.apps.demo.ZemberekDemoServer.MorphRequest;
import zemberek.apps.demo.ZemberekDemoServer.MorphResponse;
import zemberek.apps.demo.ZemberekDemoServer.MorphWordDto;
import zemberek.morphology.TurkishMorphology;

public class ZemberekDemoMorphologyFormatTest {

  private static ZemberekDemoServer server;

  @BeforeClass
  public static void setUpClass() {
    TurkishMorphology morphology = TurkishMorphology.createWithDefaults();
    server = new ZemberekDemoServer(morphology, null, null);
  }

  @Test
  public void testDefaultFallbackWhenFormatsNullOrEmpty() {
    MorphResponse res =
        server.runMorphology(new MorphRequest("Kitaplarımızdan birini okudu.", null));
    Assert.assertEquals(List.of("zemberek"), res.selectedFormats());
    Assert.assertEquals(1, res.sentenceCount());
    Assert.assertEquals(4, res.tokenCount());
    Assert.assertEquals(1, res.exports().size());

    MorphWordDto w0 = res.words().get(0);
    Assert.assertEquals("Kitaplarımızdan", w0.surface());
    Assert.assertEquals("kitap", w0.lemma());
    Assert.assertEquals(1, w0.formats().size());
    Assert.assertEquals("zemberek", w0.formats().get(0).id());
    Assert.assertEquals(w0.bestFormatted(), w0.formats().get(0).best());
  }

  @Test
  public void testMultipleFormatsSimultaneouslyAndMwtExport() {
    List<String> requested =
        List.of(
            "zemberek",
            "oflazer_metu",
            "starlang_upper",
            "conllu_boun",
            "apertium",
            "unimorph",
            "canonical_surface",
            "leipzig");

    MorphResponse res =
        server.runMorphology(
            new MorphRequest("Dün İstanbul'daydı ama kitaplarımızdan aldı.", requested));

    Assert.assertEquals(requested, res.selectedFormats());
    Assert.assertEquals(requested.size(), res.exports().size());
    Assert.assertTrue(res.words().size() >= 5);

    MorphWordDto kitapWord =
        res.words().stream()
            .filter(w -> w.surface().equals("kitaplarımızdan"))
            .findFirst()
            .orElseThrow();

    Map<String, MorphFormatValueDto> byId =
        kitapWord.formats().stream()
            .collect(Collectors.toMap(MorphFormatValueDto::id, f -> f));

    Assert.assertEquals(
        "[kitap:Noun] kitap:Noun+lar:A3pl+ımız:P1pl+dan:Abl", byId.get("zemberek").best());
    Assert.assertEquals(
        "kitap+Noun+A3pl+P1pl+Abl", byId.get("oflazer_metu").best());
    Assert.assertEquals(
        "kitap+NOUN+A3PL+P1PL+ABL", byId.get("starlang_upper").best());
    Assert.assertTrue(
        byId.get("conllu_boun").best().startsWith("kitap\tNOUN\t_\tCase=Abl|"));
    Assert.assertEquals(
        "kitap<n><pl><px1pl><abl>", byId.get("apertium").best());
    Assert.assertEquals(
        "kitap\tkitaplarımızdan\tN;ABL;PL;PSS1P", byId.get("unimorph").best());
    Assert.assertEquals(
        "kitap lar ımız dan", byId.get("canonical_surface").best());
    Assert.assertEquals(
        "kitap-lar-ımız-dan\tkitap-PL-POSS.1PL-ABL", byId.get("leipzig").best());

    Map<String, MorphExportDto> exportById =
        res.exports().stream().collect(Collectors.toMap(MorphExportDto::id, e -> e));

    // CoNLL-U sentence export must include autonomous MWT split for İstanbul'daydı (2-3)
    String conlluOut = exportById.get("conllu_boun").content();
    Assert.assertTrue(conlluOut.contains("# sent_id = 1"));
    Assert.assertTrue(conlluOut.contains("2-3\tİstanbul'daydı\t_"));
    Assert.assertTrue(conlluOut.contains("\tİstanbul'da\t"));

    // Apertium export must emit ^surface/analysis$ stream
    String apertiumOut = exportById.get("apertium").content();
    Assert.assertTrue(apertiumOut.contains("^kitaplarımızdan/kitap<n><pl><px1pl><abl>$"));
  }

  @Test
  public void testAllRegisteredFormatsHandleUnknownAndPunctuationSafely() {
    List<String> allIds =
        ZemberekDemoServer.morphFormatMetadata().stream().map(MorphFormatMeta::id).toList();
    Assert.assertEquals(
        List.of(
            "zemberek",
            "zemberek_lexical",
            "json",
            "jsonl",
            "oflazer_metu",
            "oflazer_94",
            "sak_2008",
            "starlang_upper",
            "conllu_boun",
            "conllu_imst",
            "parseme_cupt",
            "apertium",
            "unimorph",
            "canonical_surface",
            "leipzig"),
        allIds);

    MorphResponse res =
        server.runMorphology(
            new MorphRequest("Prof. Dr. Fethi Bey 2026'da qwzxvbnm inceledi!", allIds));
    Assert.assertEquals(15, res.selectedFormats().size());
    Assert.assertEquals(15, res.exports().size());

    MorphWordDto unkWord =
        res.words().stream()
            .filter(w -> w.surface().equals("qwzxvbnm"))
            .findFirst()
            .orElseThrow();
    Assert.assertTrue(unkWord.unknown());
    Assert.assertEquals(15, unkWord.formats().size());
    for (MorphFormatValueDto fv : unkWord.formats()) {
      Assert.assertNotNull(fv.best());
      Assert.assertFalse(fv.best().isEmpty());
    }
  }

  @Test
  public void testHttpJsonRoundTripWithMultipleFormats() throws Exception {
    HttpServer http = server.start("127.0.0.1", 0);
    try {
      int port = http.getAddress().getPort();
      HttpClient client = HttpClient.newHttpClient();

      HttpResponse<String> infoResp =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/info"))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      Assert.assertEquals(200, infoResp.statusCode());
      Assert.assertTrue(infoResp.body().contains("\"morphFormats\""));
      Assert.assertTrue(infoResp.body().contains("\"oflazer_metu\""));

      String reqBody =
          "{\"text\":\"Kitaplarımızdan aldı.\",\"formats\":[\"zemberek\",\"oflazer_metu\",\"conllu_boun\",\"apertium\"]}";
      HttpResponse<String> morphResp =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/morphology"))
                  .header("Content-Type", "application/json")
                  .POST(HttpRequest.BodyPublishers.ofString(reqBody))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      Assert.assertEquals("Unexpected status: " + morphResp.body(), 200, morphResp.statusCode());
      Assert.assertTrue(morphResp.body().contains("kitap+Noun+A3pl+P1pl+Abl"));
      Assert.assertTrue(morphResp.body().contains("kitap<n><pl><px1pl><abl>"));
      Assert.assertTrue(morphResp.body().contains("# sent_id = 1"));
    } finally {
      http.stop(0);
    }
  }

  @Test
  public void testMweSpanAndMergeModesAndParsemeCuptExport() {
    String sentence = "Hafta sonlarında saçına fön çektirdi ama bize yardım bile etmedi.";
    MorphResponse spanRes =
        server.runMorphology(
            new MorphRequest(
                sentence,
                List.of("zemberek", "json", "jsonl", "conllu_boun", "parseme_cupt"),
                "span",
                true,
                true,
                false,
                false));

    Assert.assertEquals("span", spanRes.mweMode());
    Assert.assertEquals(3, spanRes.mweSpanCount());
    List<String> lemmas = spanRes.mweSpans().stream().map(s -> s.lemma()).toList();
    Assert.assertEquals(List.of("hafta sonu", "fön çekmek", "yardım etmek"), lemmas);
    Assert.assertEquals(List.of("Caus"), spanRes.mweSpans().get(1).voiceDerivations());
    Assert.assertFalse(spanRes.mweSpans().get(2).contiguous());

    Map<String, MorphExportDto> exports =
        spanRes.exports().stream().collect(Collectors.toMap(MorphExportDto::id, e -> e));

    // Native Zemberek sentence export now includes # mwe headers and stand-off MWE column tags.
    String zemberekOut = exports.get("zemberek").content();
    Assert.assertTrue(
        zemberekOut.contains("# mwe 2 = LVC \"fön çekmek\" voice=Caus tokens=[3,4] head=4"));
    Assert.assertTrue(zemberekOut.contains("\n3\tfön\t[fön:Noun] fön:Noun+A3sg\t2:LVC\n"));

    // JSON & JSONL exports parse cleanly as RFC 8259 JSON with structured groups and mwes.
    JsonObject jsonSent = JsonParser.parseString(exports.get("json").content()).getAsJsonObject();
    Assert.assertEquals(sentence, jsonSent.get("text").getAsString());
    JsonArray jsonMwes = jsonSent.getAsJsonArray("mwes");
    Assert.assertEquals(3, jsonMwes.size());
    Assert.assertEquals("fön çekmek", jsonMwes.get(1).getAsJsonObject().get("lemma").getAsString());
    Assert.assertFalse(exports.get("jsonl").content().contains("\n"));
    Assert.assertEquals(
        3,
        JsonParser.parseString(exports.get("jsonl").content())
            .getAsJsonObject()
            .getAsJsonArray("mwes")
            .size());

    // Upper per-word JSON format entries must be pretty-printed multi-line JSON with groups,
    // whereas per-word JSONL format entries remain compact single-line JSON.
    MorphWordDto cektirdiWord =
        spanRes.words().stream()
            .filter(w -> w.surface().equals("çektirdi"))
            .findFirst()
            .orElseThrow();
    Map<String, MorphFormatValueDto> wordFormats =
        cektirdiWord.formats().stream()
            .collect(Collectors.toMap(MorphFormatValueDto::id, f -> f));
    String wordPrettyJson = wordFormats.get("json").best();
    Assert.assertTrue(wordPrettyJson.contains("\n  \"lemma\": \"çekmek\""));
    Assert.assertTrue(
        JsonParser.parseString(wordPrettyJson).getAsJsonObject().has("groups"));
    String wordCompactJsonl = wordFormats.get("jsonl").best();
    Assert.assertFalse(wordCompactJsonl.contains("\n"));
    Assert.assertEquals(
        "çekmek",
        JsonParser.parseString(wordCompactJsonl).getAsJsonObject().get("lemma").getAsString());

    Assert.assertTrue(
        exports.get("parseme_cupt").content().contains("# global.columns = ID FORM LEMMA"));
    Assert.assertTrue(exports.get("parseme_cupt").content().contains("\t2:LVC"));
    Assert.assertTrue(exports.get("conllu_boun").content().contains("Mwe=2:LVC|MweLemma=fön_çekmek|MweVoice=Caus"));

    // MERGE mode collapses "Hafta sonlarında" into one token while keeping LVC spans unmerged.
    MorphResponse mergeRes =
        server.runMorphology(
            new MorphRequest(sentence, List.of("zemberek", "oflazer_metu"), "merge", true, true, false, false));
    Assert.assertEquals("merge", mergeRes.mweMode());
    Assert.assertEquals("Hafta sonlarında", mergeRes.words().get(0).surface());
    Assert.assertEquals("Compound", mergeRes.words().get(0).mweType());
    Assert.assertTrue(
        mergeRes.words().get(0).formats().get(1).best().startsWith("hafta_sonu+Noun"));
  }
}
