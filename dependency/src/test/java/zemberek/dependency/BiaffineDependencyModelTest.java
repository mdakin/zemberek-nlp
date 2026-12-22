package zemberek.dependency;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.GZIPOutputStream;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static zemberek.dependency.BiaffineDependencyModel.*;

import zemberek.core.math.QuantizedMatrix;
import zemberek.dependency.BiaffineDependencyModel.GruDirectionWeights;
import zemberek.dependency.BiaffineDependencyModel.ParseDiagnostics;
import zemberek.dependency.BiaffineDependencyModel.RawPredictions;
import zemberek.dependency.BiaffineDependencyModel.TokenDiagnostic;
import zemberek.dependency.DependencyTree.EvaluationMetrics;
import zemberek.morphology.TurkishMorphology;
import zemberek.morphology.analysis.format.ConlluFormatter;
import zemberek.morphology.analysis.format.ConlluSentence;

public class BiaffineDependencyModelTest {

  private static TurkishMorphology morphology;

  @Rule
  public TemporaryFolder tempFolder = new TemporaryFolder();

  @BeforeClass
  public static void setUpClass() {
    morphology = TurkishMorphology.createWithDefaults();
  }

  private static float[] randomFloats(Random rnd, int len, float scale) {
    float[] arr = new float[len];
    for (int i = 0; i < len; i++) {
      arr[i] = (float) (rnd.nextGaussian() * scale);
    }
    return arr;
  }

  private static QuantizedMatrix randomMatrix(Random rnd, int rows, int cols, boolean int8) {
    float[] data = randomFloats(rnd, rows * cols, 0.2f);
    return int8
        ? QuantizedMatrix.quantizePerRowInt8(rows, cols, data)
        : QuantizedMatrix.ofFloat(rows, cols, data);
  }

  private static BiaffineDependencyModel buildTinyModel(long seed, boolean int8) {
    Random rnd = new Random(seed);
    int lemmaDim = 8;
    int charEmbDim = 4;
    int[] kernels = new int[] {2, 3};
    int charFilters = 6;
    int uposDim = 4;
    int xposDim = 4;
    int featDim = 6;
    int rawIn = lemmaDim + kernels.length * charFilters + uposDim + xposDim + featDim;
    int projDim = 12;
    int gruLayers = 2;
    int gruHidden = 10;
    int encOut = 2 * gruHidden;
    int arcDim = 8;
    int relDim = 6;

    String[] lemmas = {"<PAD>", "<ROOT>", "<UNK>", "ev", "çocuk", "i", "ki", "yarın", "kar", "yağ"};
    String[] chars = {"<PAD>", "<BOS>", "<EOS>", "<UNK>", "a", "e", "i", "ı", "k", "r", "v", "d", "y"};
    String[] upos = {"<PAD>", "<ROOT>", "<UNK>", "NOUN", "VERB", "AUX", "PART", "PUNCT", "PROPN", "ADV"};
    String[] xpos = {"<PAD>", "<ROOT>", "<UNK>", "_", "Zero", "Attr", "Punc"};
    String[] feats = {"<PAD>", "<UNK>", "Case=Nom", "Case=Loc", "Number=Sing", "Number=Plur", "Person=3", "Tense=Past"};
    String[] labels = {"root", "nsubj", "obj", "obl", "cop", "punct", "amod"};

    QuantizedMatrix lemmaEmb = randomMatrix(rnd, lemmas.length, lemmaDim, int8);
    QuantizedMatrix charEmb = randomMatrix(rnd, chars.length, charEmbDim, int8);
    QuantizedMatrix[] charConvW = new QuantizedMatrix[kernels.length];
    float[][] charConvB = new float[kernels.length][];
    for (int i = 0; i < kernels.length; i++) {
      charConvW[i] = randomMatrix(rnd, charFilters, kernels[i] * charEmbDim, int8);
      charConvB[i] = randomFloats(rnd, charFilters, 0.05f);
    }
    QuantizedMatrix uposEmb = randomMatrix(rnd, upos.length, uposDim, int8);
    QuantizedMatrix xposEmb = randomMatrix(rnd, xpos.length, xposDim, int8);
    QuantizedMatrix featEmb = randomMatrix(rnd, feats.length, featDim, int8);

    QuantizedMatrix projW = randomMatrix(rnd, projDim, rawIn, int8);
    float[] projB = randomFloats(rnd, projDim, 0.05f);
    float[] lnGamma = new float[projDim];
    java.util.Arrays.fill(lnGamma, 1.0f);
    float[] lnBeta = new float[projDim];

    GruDirectionWeights[] fwd = new GruDirectionWeights[gruLayers];
    GruDirectionWeights[] bwd = new GruDirectionWeights[gruLayers];
    for (int l = 0; l < gruLayers; l++) {
      int inD = (l == 0) ? projDim : encOut;
      fwd[l] = new GruDirectionWeights(
          randomMatrix(rnd, 3 * gruHidden, inD, int8),
          randomFloats(rnd, 3 * gruHidden, 0.05f),
          randomMatrix(rnd, 3 * gruHidden, gruHidden, int8),
          randomFloats(rnd, 3 * gruHidden, 0.05f));
      bwd[l] = new GruDirectionWeights(
          randomMatrix(rnd, 3 * gruHidden, inD, int8),
          randomFloats(rnd, 3 * gruHidden, 0.05f),
          randomMatrix(rnd, 3 * gruHidden, gruHidden, int8),
          randomFloats(rnd, 3 * gruHidden, 0.05f));
    }

    QuantizedMatrix arcDepW = randomMatrix(rnd, arcDim, encOut, int8);
    float[] arcDepB = randomFloats(rnd, arcDim, 0.05f);
    QuantizedMatrix arcHeadW = randomMatrix(rnd, arcDim, encOut, int8);
    float[] arcHeadB = randomFloats(rnd, arcDim, 0.05f);
    QuantizedMatrix arcBiaffine = randomMatrix(rnd, arcDim + 1, arcDim + 1, int8);

    QuantizedMatrix relDepW = randomMatrix(rnd, relDim, encOut, int8);
    float[] relDepB = randomFloats(rnd, relDim, 0.05f);
    QuantizedMatrix relHeadW = randomMatrix(rnd, relDim, encOut, int8);
    float[] relHeadB = randomFloats(rnd, relDim, 0.05f);
    QuantizedMatrix[] relBiaffine = new QuantizedMatrix[labels.length];
    for (int c = 0; c < labels.length; c++) {
      relBiaffine[c] = randomMatrix(rnd, relDim + 1, relDim + 1, int8);
    }

    return new BiaffineDependencyModel(
        lemmaDim, charEmbDim, kernels, charFilters,
        uposDim, xposDim, featDim, projDim, gruLayers, gruHidden, arcDim, relDim,
        lemmas, chars, upos, xpos, feats, labels,
        lemmaEmb, charEmb, charConvW, charConvB, uposEmb, xposEmb, featEmb,
        projW, projB, lnGamma, lnBeta,
        fwd, bwd,
        arcDepW, arcDepB, arcHeadW, arcHeadB, arcBiaffine,
        relDepW, relDepB, relHeadW, relHeadB, relBiaffine, true);
  }

  @Test
  public void binaryGzipRoundTripProducesBitIdenticalPredictions() throws IOException {
    BiaffineDependencyModel orig = buildTinyModel(77L, true);
    Path modelFile = tempFolder.getRoot().toPath().resolve("tiny.bin.gz");
    try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(modelFile)))) {
      orig.write(out);
    }

    BiaffineDependencyModel loaded = BiaffineDependencyModel.load(modelFile);
    Arrays.asList(loaded.charConvW, loaded.inputProjW, loaded.arcDepW, loaded.arcHeadW, loaded.relDepW, loaded.relHeadW)
        .forEach(Assert::assertNull);
    for (int l = 0; l < loaded.gruLayers; l++) {
      Arrays.asList(loaded.gruFwd[l].weightIh, loaded.gruFwd[l].weightHh,
          loaded.gruBwd[l].weightIh, loaded.gruBwd[l].weightHh).forEach(Assert::assertNull);
    }

    TurkishDependencyParser p1 = new TurkishDependencyParser(morphology, orig, ConlluFormatter.bounDefault());
    TurkishDependencyParser p2 = TurkishDependencyParser.fromModelFile(morphology, modelFile);

    String sentence = "Evdeki çocuklar İstanbul'daydı.";
    DependencyTree t1 = p1.parse(sentence);
    DependencyTree t2 = p2.parse(sentence);

    Assert.assertEquals(t1.toConllu(), t2.toConllu());

    // Re-serializing a loaded model (with packed copies dropped) must round-trip bit-identically.
    ByteArrayOutputStream reser = new ByteArrayOutputStream();
    try (DataOutputStream out = new DataOutputStream(reser)) { loaded.write(out); }
    BiaffineDependencyModel reloaded = BiaffineDependencyModel.load(new ByteArrayInputStream(reser.toByteArray()));
    ConlluSentence proj = ConlluFormatter.bounDefault().projectSentence(morphology.analyzeAndDisambiguate(sentence));
    RawPredictions r1 = loaded.predictRaw(proj), r2 = reloaded.predictRaw(proj);
    Assert.assertArrayEquals(r1.heads, r2.heads);
    Assert.assertArrayEquals(r1.deprels, r2.deprels);
    Assert.assertTrue(Arrays.deepEquals(r1.arcScores, r2.arcScores));
    Assert.assertTrue(Arrays.deepEquals(r1.relLogits, r2.relLogits));
    Assert.assertNotNull(t2.getRoot());
    Assert.assertEquals("root", t2.getRoot().deprel());
    Assert.assertEquals(t2.size(), t2.getSubtree(t2.getRoot().id()).size());

    // Ensure non-root tokens never receive the "root" deprel
    for (DependencyNode node : t2.getNodes()) {
      if (node.isRoot()) {
        Assert.assertEquals("root", node.deprel());
      } else {
        Assert.assertNotEquals("root", node.deprel());
      }
    }

    // Round-trip CoNLL-U output through ConlluSentence.parseAll and self-evaluate -> 100% UAS/LAS
    List<ConlluSentence> reparsed = ConlluSentence.parseAll(t2.toConllu());
    Assert.assertEquals(1, reparsed.size());
    EvaluationMetrics selfEval = DependencyTree.evaluate(reparsed, List.of(t2));
    Assert.assertEquals(100.0, selfEval.uas(), 1e-6);
    Assert.assertEquals(100.0, selfEval.las(), 1e-6);
    Assert.assertEquals(100.0, selfEval.exactMatch(), 1e-6);
  }

  @Test
  public void int8QuantizationCloselyTracksFp32Scores() {
    BiaffineDependencyModel fp32 = buildTinyModel(99L, false);
    BiaffineDependencyModel int8 = buildTinyModel(99L, true);

    ConlluSentence projected = ConlluFormatter.bounDefault()
        .projectSentence(morphology.analyzeAndDisambiguate("Yarın kar yağacak."));

    RawPredictions rFp = fp32.predictRaw(projected);
    RawPredictions rQ = int8.predictRaw(projected);

    int n = projected.size();
    double maxDiff = 0.0;
    for (int d = 1; d <= n; d++) {
      for (int h = 0; h <= n; h++) {
        if (d == h) {
          continue;
        }
        maxDiff = Math.max(maxDiff, Math.abs(rFp.arcScores[d][h] - rQ.arcScores[d][h]));
      }
    }
    Assert.assertTrue("INT8 arc scores diverged too much from FP32: " + maxDiff, maxDiff < 0.05);
  }

  @Test
  public void nfcNormalizationMatchesCanonicalTurkishFormsAndLemmas() {
    Assert.assertEquals("İstanbul", BiaffineDependencyModel.normalizeNfc("I\u0307stanbul"));
    Assert.assertEquals("istanbul", BiaffineDependencyModel.normalizeNfc("i\u0307stanbul"));
    Assert.assertEquals("üzerinden", BiaffineDependencyModel.normalizeNfc("u\u0308zerinden"));
    Assert.assertEquals("bilgisayar", BiaffineDependencyModel.normalizeNfc("bi\u0307lgi\u0307sayar"));
    Assert.assertEquals("", BiaffineDependencyModel.normalizeNfc(null));

    Assert.assertEquals("istanbul", BiaffineDependencyModel.normalizeLemma("İstanbul"));
    Assert.assertEquals("istanbul", BiaffineDependencyModel.normalizeLemma("I\u0307stanbul"));
    Assert.assertEquals("istanbul", BiaffineDependencyModel.normalizeLemma("i\u0307stanbul"));
    Assert.assertEquals("ısparta", BiaffineDependencyModel.normalizeLemma("ISPARTA"));
    Assert.assertEquals("çocuk", BiaffineDependencyModel.normalizeLemma("C\u0327OCUK"));
    Assert.assertEquals("öğrenci", BiaffineDependencyModel.normalizeLemma("O\u0308G\u0306RENCI\u0307"));
    Assert.assertEquals("üzerinden", BiaffineDependencyModel.normalizeLemma("u\u0308zerinden"));
    Assert.assertEquals("bilgisayar", BiaffineDependencyModel.normalizeLemma("bi\u0307lgi\u0307sayar"));
    Assert.assertEquals("âlem", BiaffineDependencyModel.normalizeLemma("A\u0302lem"));

    // NFD / combining-dot surface forms and lemmas must yield bit-identical scores & trees as NFC.
    BiaffineDependencyModel model = buildTinyModel(314L, false);
    String nfcConllu =
        "1\tİstanbul\tİstanbul\tPROPN\t_\tCase=Nom|Number=Sing\t3\t_\t_\t_\n"
            + "2\tçocuk\tçocuk\tNOUN\t_\tCase=Nom|Number=Sing\t3\t_\t_\t_\n"
            + "3\tyağ\tyağ\tVERB\t_\tTense=Past\t0\t_\t_\t_\n";
    String nfdConllu =
        "1\tI\u0307stanbul\ti\u0307stanbul\tPROPN\t_\tCase=Nom|Number=Sing\t3\t_\t_\t_\n"
            + "2\tc\u0327ocuk\tC\u0327ocuk\tNOUN\t_\tCase=Nom|Number=Sing\t3\t_\t_\t_\n"
            + "3\tyag\u0306\tyag\u0306\tVERB\t_\tTense=Past\t0\t_\t_\t_\n";

    ConlluSentence nfcSent = ConlluSentence.parseAll(nfcConllu).getFirst();
    ConlluSentence nfdSent = ConlluSentence.parseAll(nfdConllu).getFirst();
    RawPredictions rNfc = model.predictRaw(nfcSent);
    RawPredictions rNfd = model.predictRaw(nfdSent);

    Assert.assertArrayEquals(rNfc.heads, rNfd.heads);
    Assert.assertArrayEquals(rNfc.deprels, rNfd.deprels);
    for (int d = 1; d <= nfcSent.size(); d++) {
      Assert.assertArrayEquals(rNfc.arcScores[d], rNfd.arcScores[d], 0.0);
      Assert.assertArrayEquals(rNfc.relLogits[d - 1], rNfd.relLogits[d - 1], 0.0f);
    }
  }

  @Test
  public void concurrentParsingIsThreadSafeAndDeterministic() throws Exception {
    BiaffineDependencyModel model = buildTinyModel(1234L, true);
    TurkishDependencyParser parser =
        new TurkishDependencyParser(morphology, model, ConlluFormatter.bounDefault());

    String[] sentences = {
        "Yarın kar yağacak.",
        "Evdeki çocuklar İstanbul'daydı.",
        "Fakülteyi bitirenler en uçtan göreve başlıyorlarmış."
    };
    String[] expected = new String[sentences.length];
    for (int i = 0; i < sentences.length; i++) {
      expected[i] = parser.parse(sentences[i]).toConllu();
    }

    ExecutorService pool = Executors.newFixedThreadPool(4);
    try {
      List<Callable<Void>> tasks = new ArrayList<>();
      for (int t = 0; t < 4; t++) {
        tasks.add(() -> {
          for (int iter = 0; iter < 15; iter++) {
            int idx = iter % sentences.length;
            Assert.assertEquals(expected[idx], parser.parse(sentences[idx]).toConllu());
          }
          return null;
        });
      }
      for (Future<Void> f : pool.invokeAll(tasks)) {
        f.get();
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  public void rejectsCorruptModelHeadersAndInvalidSubtreeIds() throws IOException {
    // 1. Corrupt header with negative lemmaDim must fail fast with IOException
    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
    try (DataOutputStream out = new DataOutputStream(baos)) {
      out.writeInt(BiaffineDependencyModel.MAGIC);
      out.writeInt(BiaffineDependencyModel.FORMAT_VERSION);
      out.writeInt(-5); // invalid lemmaDim
    }
    try {
      BiaffineDependencyModel.load(new java.io.ByteArrayInputStream(baos.toByteArray()));
      Assert.fail("Expected IOException for negative header dimension");
    } catch (IOException expected) {
      Assert.assertTrue(expected.getMessage().contains("lemmaDim"));
    }

    // 2. DependencyTree.getSubtree must throw IllegalArgumentException on out-of-range id
    BiaffineDependencyModel model = buildTinyModel(55L, true);
    TurkishDependencyParser parser =
        new TurkishDependencyParser(morphology, model, ConlluFormatter.bounDefault());
    DependencyTree tree = parser.parse("Yarın kar yağacak.");
    try {
      tree.getSubtree(0);
      Assert.fail("Expected IllegalArgumentException for rootId=0");
    } catch (IllegalArgumentException expected) {
      // expected
    }
    try {
      tree.getSubtree(tree.size() + 1);
      Assert.fail("Expected IllegalArgumentException for rootId > size");
    } catch (IllegalArgumentException expected) {
      // expected
    }
  }

  @Test
  public void selectTopKHeadsExcludesSelfLoopAndBreaksTiesDeterministically() {
    // dep = 2 has artificially huge self-loop score that must be ignored;
    // heads 1 and 4 tie at 5.0 so smaller index 1 must precede 4.
    double[] scores = {1.5, 5.0, 999.0, 7.2, 5.0, -2.0, 3.1};
    int[] outHeads = new int[8];

    int found = BiaffineDependencyModel.selectTopKHeads(
        scores, scores.length, 2, 4, outHeads, 4);
    Assert.assertEquals(4, found);
    Assert.assertArrayEquals(new int[] {0, 0, 0, 0, 3, 1, 4, 6}, outHeads);

    // Short sentence: seqLen = 2 (single token, only head = 0 available)
    int[] singleHeads = new int[4];
    Assert.assertEquals(
        1,
        BiaffineDependencyModel.selectTopKHeads(
            new double[] {-3.5, -1e9}, 2, 1, 1, singleHeads, 0));
    Assert.assertEquals(0, singleHeads[0]);

    // k = 0 returns 0
    Assert.assertEquals(
        0,
        BiaffineDependencyModel.selectTopKHeads(
            scores, scores.length, 2, 0, outHeads, 0));
  }

  @Test
  public void jointTopKLabelCompatibilityReranksCloseArcsWithoutMutatingRawArcScores() {
    // Build two identical models except one has zero relBiaffine (pure-arc MST baseline)
    // and the other has strong non-root relBiaffine weights so label compatibility flips close ties.
    BiaffineDependencyModel base = buildTinyModel(2026L, false);

    QuantizedMatrix[] zeroRel = new QuantizedMatrix[base.labelVocab.length];
    QuantizedMatrix[] strongRel = new QuantizedMatrix[base.labelVocab.length];
    int relDim1 = base.relMlpDim + 1;
    Random rnd = new Random(888L);
    for (int c = 0; c < base.labelVocab.length; c++) {
      zeroRel[c] = QuantizedMatrix.ofFloat(relDim1, relDim1, new float[relDim1 * relDim1]);
      float[] data = randomFloats(rnd, relDim1 * relDim1, 2.5f);
      // Give the "root" label (index 0) an extreme constant bias to verify root logits are never
      // leaked into non-root candidate heads (h != 0) during joint scoring.
      if (c == 0) {
        data[relDim1 * relDim1 - 1] = 200.0f;
      }
      strongRel[c] = QuantizedMatrix.ofFloat(relDim1, relDim1, data);
    }

    BiaffineDependencyModel pureArcModel = cloneWithRelBiaffine(base, zeroRel);
    BiaffineDependencyModel jointModel = cloneWithRelBiaffine(base, strongRel);

    ConlluSentence projected = ConlluFormatter.bounDefault().projectSentence(
        morphology.analyzeAndDisambiguate("Fakülteyi bitirenler en uçtan göreve başlıyorlarmış."));
    Assert.assertTrue("Sentence should have > 4 tokens to exercise top-4 pruning", projected.size() > 4);

    RawPredictions purePred = pureArcModel.predictRaw(projected);
    RawPredictions jointPred = jointModel.predictRaw(projected);

    int n = projected.size();
    // 1. Returned raw arcScores must be completely untouched by joint relLogit reranking.
    for (int d = 1; d <= n; d++) {
      Assert.assertArrayEquals(purePred.arcScores[d], jointPred.arcScores[d], 0.0);
    }

    // 2. Joint label compatibility must actually change at least one head relative to pure-arc MST.
    int changedHeads = 0;
    int rootCount = 0;
    for (int i = 0; i < n; i++) {
      if (purePred.heads[i] != jointPred.heads[i]) {
        changedHeads++;
      }
      if (jointPred.heads[i] == 0) {
        rootCount++;
        Assert.assertEquals("root", jointPred.deprels[i]);
      } else {
        Assert.assertNotEquals("root", jointPred.deprels[i]);
      }
    }
    Assert.assertEquals(1, rootCount);
    Assert.assertTrue("Expected joint relLogit compatibility to rerank at least one arc", changedHeads > 0);

    // 3. Cached winning relLogits must match the chosen label argmax for every non-root token.
    for (int i = 0; i < n; i++) {
      if (jointPred.heads[i] == 0) {
        continue;
      }
      float[] logits = jointPred.relLogits[i];
      int bestNonRoot = -1;
      float bestVal = Float.NEGATIVE_INFINITY;
      for (int c = 1; c < logits.length; c++) {
        if (logits[c] > bestVal) {
          bestVal = logits[c];
          bestNonRoot = c;
        }
      }
      Assert.assertEquals(jointModel.labelVocab[bestNonRoot], jointPred.deprels[i]);
    }

    // 4. On an n <= 4 sentence (where head=0 is in top-4 for every token), adding a constant bias
    // solely to the "root" label matrix adds the same constant to every single-root tree iff
    // root logits are excluded from all non-root heads (h != 0).
    QuantizedMatrix[] rootShiftedRel = strongRel.clone();
    float[] shiftedRootData = new float[relDim1 * relDim1];
    for (int r = 0; r < relDim1; r++) {
      strongRel[0].rowToFloat(r, shiftedRootData, r * relDim1);
    }
    shiftedRootData[relDim1 * relDim1 - 1] += 500.0f;
    rootShiftedRel[0] = QuantizedMatrix.ofFloat(relDim1, relDim1, shiftedRootData);
    BiaffineDependencyModel shiftedRootModel = cloneWithRelBiaffine(base, rootShiftedRel);

    ConlluSentence shortSent = ConlluFormatter.bounDefault().projectSentence(
        morphology.analyzeAndDisambiguate("Yarın kar yağacak."));
    Assert.assertTrue(shortSent.size() <= BiaffineDependencyModel.JOINT_DECODE_TOP_K);
    RawPredictions pA = jointModel.predictRaw(shortSent);
    RawPredictions pB = shiftedRootModel.predictRaw(shortSent);
    Assert.assertArrayEquals(pA.heads, pB.heads);
    Assert.assertArrayEquals(pA.deprels, pB.deprels);
  }

  @Test
  public void parseWithDiagnosticsMatchesRawScoresAndHandlesEdgeCases() throws IOException {
    BiaffineDependencyModel model = buildTinyModel(777L, false);

    // 1. Empty sentence
    ConlluSentence empty = new ConlluSentence(null, "", List.of(), List.of());
    ParseDiagnostics emptyDiag = model.parseWithDiagnostics(empty);
    Assert.assertEquals(0, emptyDiag.tree().size());
    Assert.assertTrue(emptyDiag.tokenDiagnostics().isEmpty());
    Assert.assertEquals(1.0f, emptyDiag.meanJointConf(), 1e-6f);
    Assert.assertEquals(0, emptyDiag.uncertainContentCount(1.35f));

    // 2. Single-token sentence (only head=0 available)
    ConlluSentence single = ConlluFormatter.bounDefault().projectSentence(
        morphology.analyzeAndDisambiguate("Geldi"));
    Assert.assertEquals(1, single.size());
    ParseDiagnostics singleDiag = model.parseWithDiagnostics(single);
    Assert.assertEquals(1, singleDiag.tokenDiagnostics().size());
    TokenDiagnostic td0 = singleDiag.tokenDiagnostics().get(0);
    Assert.assertEquals(1, td0.id());
    Assert.assertEquals(0, td0.head());
    Assert.assertEquals("root", td0.deprel());
    Assert.assertEquals(1.0f, td0.arcConf(), 1e-6f);
    Assert.assertEquals(1.0f, td0.relConf(), 1e-6f);
    Assert.assertEquals(1.0f, td0.jointConf(), 1e-6f);
    Assert.assertTrue(Float.isInfinite(td0.arcMargin()) && td0.arcMargin() > 0);
    Assert.assertTrue(Float.isInfinite(td0.relMargin()) && td0.relMargin() > 0);
    Assert.assertEquals(-1, td0.altHead());
    Assert.assertNull(td0.altHeadDeprel());
    Assert.assertNull(td0.altDeprel());

    // 3. Multi-token sentence: exact parity with parse() and independent softmax/margin verification
    ConlluSentence sent = ConlluFormatter.bounDefault().projectSentence(
        morphology.analyzeAndDisambiguate("Kurul raporu dün akşam oybirliğiyle kabul etti."));
    DependencyTree plain = model.parse(sent);
    RawPredictions raw = model.predictRaw(sent);
    ParseDiagnostics diag = model.parseWithDiagnostics(sent);

    Assert.assertEquals(plain.toConllu(), diag.tree().toConllu());
    int n = sent.size();
    Assert.assertEquals(n, diag.tokenDiagnostics().size());

    double jointSum = 0.0;
    for (int dep = 1; dep <= n; dep++) {
      TokenDiagnostic td = diag.tokenDiagnostics().get(dep - 1);
      Assert.assertEquals(dep, td.id());
      Assert.assertEquals(raw.heads[dep - 1], td.head());
      Assert.assertEquals(raw.deprels[dep - 1], td.deprel());

      // Independent arc softmax & runner-up check
      double[] row = raw.arcScores[dep];
      double maxArc = Double.NEGATIVE_INFINITY;
      int expectedAltHead = -1;
      double bestOther = Double.NEGATIVE_INFINITY;
      for (int h = 0; h <= n; h++) {
        if (h == dep) {
          continue;
        }
        if (row[h] > maxArc) {
          maxArc = row[h];
        }
        if (h != td.head() && row[h] > bestOther) {
          bestOther = row[h];
          expectedAltHead = h;
        }
      }
      double arcSumExp = 0.0;
      for (int h = 0; h <= n; h++) {
        if (h != dep) {
          arcSumExp += Math.exp(row[h] - maxArc);
        }
      }
      float expectedArcConf = (float) (Math.exp(row[td.head()] - maxArc) / arcSumExp);
      Assert.assertEquals(expectedArcConf, td.arcConf(), 1e-6f);
      Assert.assertEquals(expectedAltHead, td.altHead());
      Assert.assertNotEquals(dep, td.altHead());
      Assert.assertNotEquals(td.head(), td.altHead());
      Assert.assertEquals((float) (row[td.head()] - bestOther), td.arcMargin(), 1e-5f);
      Assert.assertNotNull(td.altHeadDeprel());
      if (td.altHead() == 0) {
        Assert.assertEquals("root", td.altHeadDeprel());
      } else {
        Assert.assertNotEquals("root", td.altHeadDeprel());
      }

      if (td.head() == 0) {
        Assert.assertEquals(1.0f, td.relConf(), 1e-6f);
        Assert.assertTrue(Float.isInfinite(td.relMargin()) && td.relMargin() > 0);
        Assert.assertNull(td.altDeprel());
      } else {
        Assert.assertTrue(td.relConf() > 0f && td.relConf() <= 1.0f);
        Assert.assertTrue(td.relMargin() >= 0f);
        Assert.assertNotNull(td.altDeprel());
        Assert.assertNotEquals("root", td.altDeprel());
        Assert.assertNotEquals(td.deprel(), td.altDeprel());
      }
      Assert.assertEquals((float) Math.sqrt((double) td.arcConf() * td.relConf()), td.jointConf(), 1e-6f);
      jointSum += td.jointConf();
    }
    Assert.assertEquals((float) (jointSum / n), diag.meanJointConf(), 1e-6f);

    // 4. Bundled default model parity & PUNCT exclusion in uncertainContentCount
    BiaffineDependencyModel bundled = TurkishDependencyParser.createWithDefaults(morphology).getModel();
    ParseDiagnostics bDiag = bundled.parseWithDiagnostics(sent);
    Assert.assertEquals(bundled.parse(sent).toConllu(), bDiag.tree().toConllu());
    Assert.assertTrue(bDiag.meanJointConf() > 0.5f && bDiag.meanJointConf() <= 1.0f);
    // With huge threshold, every non-PUNCT token with finite margin is counted (PUNCT excluded)
    int nonPunctCount = 0;
    for (DependencyNode node : bDiag.tree().getNodes()) {
      if (!"PUNCT".equals(node.upos())) {
        nonPunctCount++;
      }
    }
    Assert.assertEquals(nonPunctCount, bDiag.uncertainContentCount(1e6f));
    Assert.assertEquals(0, bDiag.uncertainContentCount(-1e6f));
  }

  @Test
  public void batchedTransposedForwardMatchesScalarReference() {
    // Covers saxpy4 remainders 0..3 (for n and n+1), scratch growth (n=70 > 64), and short-after-long reuse.
    String[] pool = {
        "kar\tkar\tNOUN\tZero\tCase=Nom", "çocuk\tçocuk\tNOUN\tAttr\tCase=Loc|Number=Plur",
        "k\tbilinmeyen\tPROPN\t_\t_", "İstanbul'daydı\tİstanbul\tPROPN\tZero\tCase=Loc|Number=Sing|Person=3"};
    for (boolean int8 : new boolean[] {false, true}) {
      BiaffineDependencyModel m = buildTinyModel(202604L, int8);
      for (int n : new int[] {1, 2, 3, 4, 5, 7, 8, 70, 5, 1}) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(i + 1).append('\t').append(pool[i % pool.length]).append("\t0\t_\t_\t_\n");
        assertMatchesScalarReference(m, ConlluSentence.parseAll(sb.toString()).getFirst());
      }
    }
  }

  private static void assertMatchesScalarReference(BiaffineDependencyModel m, ConlluSentence sent) {
    RawPredictions actual = m.predictRaw(sent);
    int n = sent.size(), seqLen = n + 1;
    int offUpos = m.lemmaDim + m.charOutDim, offXpos = offUpos + m.uposDim, offFeat = offXpos + m.xposDim;
    float[] enc = new float[seqLen * m.inputProjDim];
    for (int t = 0; t < seqLen; t++) {
      float[] raw = new float[m.rawInputDim], proj = new float[m.inputProjDim];
      var tok = t == 0 ? null : sent.tokens().get(t - 1);
      m.lemmaEmb.rowToFloat(tok == null ? ROOT_ID : Math.max(UNK_ID, Arrays.asList(m.lemmaVocab).indexOf(normalizeLemma(tok.lemma()))), raw, 0);
      m.uposEmb.rowToFloat(tok == null ? ROOT_ID : Math.max(UNK_ID, Arrays.asList(m.uposVocab).indexOf(tok.upos())), raw, offUpos);
      m.xposEmb.rowToFloat(tok == null ? ROOT_ID : Math.max(UNK_ID, Arrays.asList(m.xposVocab).indexOf(tok.xpos())), raw, offXpos);
      if (tok != null) {
        refCharCnn(m, tok.form(), raw, m.lemmaDim);
        int matched = 0;
        for (String fp : tok.featPairs()) {
          int fid = Arrays.asList(m.featVocab).indexOf(fp);
          if (fid >= 0) { m.featEmb.addRowToFloat(fid, raw, offFeat); matched++; }
        }
        for (int c = 0; matched > 1 && c < m.featDim; c++) raw[offFeat + c] /= matched;
      }
      m.inputProjW.matVecAddBias(raw, 0, m.inputProjB, proj, 0);
      float mean = 0f, var = 0f;
      for (float v : proj) mean += v;
      mean /= m.inputProjDim;
      for (float v : proj) var += (v - mean) * (v - mean);
      float invStd = (float) (1.0 / Math.sqrt(var / m.inputProjDim + LAYER_NORM_EPS));
      for (int i = 0; i < m.inputProjDim; i++)
        enc[t * m.inputProjDim + i] = Math.max(0f, (proj[i] - mean) * invStd * m.inputLnGamma[i] + m.inputLnBeta[i]);
    }
    for (int l = 0; l < m.gruLayers; l++) {
      float[] next = new float[seqLen * m.encoderOutDim];
      for (int dir = 0; dir < 2; dir++) {
        GruDirectionWeights w = dir == 0 ? m.gruFwd[l] : m.gruBwd[l];
        int h = m.gruHidden;
        float[] prev = new float[h], gi = new float[3 * h], gh = new float[3 * h];
        for (int s = 0; s < seqLen; s++) {
          int t = dir == 0 ? s : seqLen - 1 - s;
          w.weightIh.matVecAddBias(enc, t * w.weightIh.cols, w.biasIh, gi, 0);
          w.weightHh.matVecAddBias(prev, 0, w.biasHh, gh, 0);
          for (int i = 0; i < h; i++) {
            float r = (float) (1.0 / (1.0 + Math.exp(-(gi[i] + gh[i]))));
            float z = (float) (1.0 / (1.0 + Math.exp(-(gi[h + i] + gh[h + i]))));
            float nv = (float) Math.tanh(gi[2 * h + i] + r * gh[2 * h + i]);
            next[t * m.encoderOutDim + dir * h + i] = prev[i] = (1.0f - z) * nv + z * prev[i];
          }
        }
      }
      enc = next;
    }
    float[][] arcDep = refMlp(m.arcDepW, m.arcDepB, enc, seqLen), arcHead = refMlp(m.arcHeadW, m.arcHeadB, enc, seqLen);
    float[][] relDep = refMlp(m.relDepW, m.relDepB, enc, seqLen), relHead = refMlp(m.relHeadW, m.relHeadB, enc, seqLen);
    for (int dep = 1; dep <= n; dep++) {
      for (int head = 0; head < seqLen; head++)
        if (head != dep) Assert.assertEquals(m.arcBiaffine.bilinear(arcDep[dep], arcHead[head]), actual.arcScores[dep][head], 1e-4);
      for (int c = 0; c < m.labelVocab.length; c++)
        Assert.assertEquals(m.relBiaffine[c].bilinear(relDep[dep], relHead[actual.heads[dep - 1]]), actual.relLogits[dep - 1][c], 1e-4f);
    }
  }

  private static void refCharCnn(BiaffineDependencyModel m, String form, float[] out, int off) {
    int[] cps = normalizeNfc(form).codePoints().limit(MAX_WORD_CHARS).toArray();
    int len = cps.length + 2, padded = Math.max(len, Arrays.stream(m.charKernelSizes).max().orElse(1));
    float[] seq = new float[padded * m.charEmbDim], buf = new float[m.charNumFilters];
    for (int i = 0; i < padded; i++) {
      int cid = i == 0 ? CHAR_BOS_ID : i == len - 1 ? CHAR_EOS_ID : i >= len ? CHAR_PAD_ID
          : Math.max(CHAR_UNK_ID, Arrays.asList(m.charVocab).indexOf(Character.toString(cps[i - 1])));
      m.charEmb.rowToFloat(cid, seq, i * m.charEmbDim);
    }
    for (int ki = 0; ki < m.charKernelSizes.length; ki++) {
      for (int pos = 0, k = m.charKernelSizes[ki]; pos <= Math.max(len, k) - k; pos++) {
        m.charConvW[ki].matVecAddBias(seq, pos * m.charEmbDim, m.charConvB[ki], buf, 0);
        for (int f = 0; f < m.charNumFilters; f++) out[off + ki * m.charNumFilters + f] = Math.max(out[off + ki * m.charNumFilters + f], buf[f]);
      }
    }
  }

  private static float[][] refMlp(QuantizedMatrix w, float[] b, float[] enc, int seqLen) {
    float[][] out = new float[seqLen][w.rows + 1];
    for (int t = 0; t < seqLen; t++) {
      w.matVecAddBias(enc, t * w.cols, b, out[t], 0);
      for (int i = 0; i < w.rows; i++) if (out[t][i] < 0f) out[t][i] *= LEAKY_RELU_SLOPE;
      out[t][w.rows] = 1.0f;
    }
    return out;
  }

  private static BiaffineDependencyModel cloneWithRelBiaffine(
      BiaffineDependencyModel m, QuantizedMatrix[] relBiaffine) {
    return new BiaffineDependencyModel(
        m.lemmaDim, m.charEmbDim, m.charKernelSizes, m.charNumFilters,
        m.uposDim, m.xposDim, m.featDim, m.inputProjDim, m.gruLayers, m.gruHidden, m.arcMlpDim, m.relMlpDim,
        m.lemmaVocab, m.charVocab, m.uposVocab, m.xposVocab, m.featVocab, m.labelVocab,
        m.lemmaEmb, m.charEmb, m.charConvW, m.charConvB, m.uposEmb, m.xposEmb, m.featEmb,
        m.inputProjW, m.inputProjB, m.inputLnGamma, m.inputLnBeta,
        m.gruFwd, m.gruBwd,
        m.arcDepW, m.arcDepB, m.arcHeadW, m.arcHeadB, m.arcBiaffine,
        m.relDepW, m.relDepB, m.relHeadW, m.relHeadB, relBiaffine, true);
  }
}
