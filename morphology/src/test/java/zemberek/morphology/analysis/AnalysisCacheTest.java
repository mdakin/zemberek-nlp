package zemberek.morphology.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Assert;
import org.junit.Test;
import zemberek.morphology.TurkishMorphology;
import zemberek.tokenization.Token;

public class AnalysisCacheTest {

  private static String expectedHitRate(double rate) {
    return String.format("Hit rate: %.3f", rate);
  }

  @Test
  public void hitRateAndHitMissSemanticsForStringsAndTokens() {
    AnalysisCache cache = AnalysisCache.builder().dynamicCacheSize(16, 128).build();
    AtomicInteger providerCalls = new AtomicInteger();

    WordAnalysis elma = new WordAnalysis("elma", "elma", List.of());
    WordAnalysis armut = new WordAnalysis("armut", "armut", List.of());

    // 1 miss -> 0/1 = 0.000
    Assert.assertSame(elma, cache.getAnalysis("elma", s -> {
      providerCalls.incrementAndGet();
      return elma;
    }));
    Assert.assertEquals(1, providerCalls.get());
    Assert.assertTrue(cache.toString(), cache.toString().endsWith(expectedHitRate(0.0)));

    // 1 miss + 1 hit -> 1/2 = 0.500 (would be 0.333 if misses were double-counted)
    Assert.assertSame(elma, cache.getAnalysis("elma", s -> {
      providerCalls.incrementAndGet();
      return WordAnalysis.EMPTY_INPUT_RESULT;
    }));
    Assert.assertEquals(1, providerCalls.get());
    Assert.assertTrue(cache.toString(), cache.toString().endsWith(expectedHitRate(0.5)));

    // Token miss: 2 misses + 1 hit -> 1/3 = 0.333
    Token t1 = new Token("armut", Token.Type.Word, 0, 4);
    Token t2SameTypeDifferentOffsets = new Token("armut", Token.Type.Word, 10, 14);
    Assert.assertSame(armut, cache.getAnalysis(t1, t -> {
      providerCalls.incrementAndGet();
      return armut;
    }));
    Assert.assertEquals(2, providerCalls.get());
    Assert.assertTrue(cache.toString(), cache.toString().endsWith(expectedHitRate(1.0 / 3.0)));

    // Token hit with different start/end offsets: 2 misses + 2 hits -> 2/4 = 0.500
    Assert.assertSame(armut, cache.getAnalysis(t2SameTypeDifferentOffsets, t -> {
      providerCalls.incrementAndGet();
      return WordAnalysis.EMPTY_INPUT_RESULT;
    }));
    Assert.assertEquals(2, providerCalls.get());
    Assert.assertTrue(cache.toString(), cache.toString().endsWith(expectedHitRate(0.5)));

    // 2 more hits: 2 misses + 4 hits -> 4/6 = 0.667
    Assert.assertSame(elma, cache.getAnalysis("elma", s -> WordAnalysis.EMPTY_INPUT_RESULT));
    Assert.assertSame(armut, cache.getAnalysis(t1, t -> WordAnalysis.EMPTY_INPUT_RESULT));
    Assert.assertTrue(cache.toString(), cache.toString().endsWith(expectedHitRate(4.0 / 6.0)));

    // Invalidation forces recomputation
    cache.invalidateDynamicCache();
    Assert.assertSame(elma, cache.getAnalysis("elma", s -> {
      providerCalls.incrementAndGet();
      return elma;
    }));
    Assert.assertEquals(3, providerCalls.get());
  }

  @Test
  public void tokenAndStringKeysAreIsolatedByType() {
    AnalysisCache cache = AnalysisCache.builder().dynamicCacheSize(16, 128).build();
    Token wordToken = new Token("I", Token.Type.Word, 0, 0);
    Token romanToken = new Token("I", Token.Type.RomanNumeral, 0, 0);
    WordAnalysis stringResult = new WordAnalysis("I", "str", List.of());
    WordAnalysis wordResult = new WordAnalysis("I", "i", List.of());
    WordAnalysis romanResult = new WordAnalysis("I", "I", List.of());
    AtomicInteger calls = new AtomicInteger();

    Assert.assertSame(stringResult, cache.getAnalysis("I", k -> {
      calls.incrementAndGet();
      return stringResult;
    }));
    Assert.assertSame(wordResult, cache.getAnalysis(wordToken, t -> {
      calls.incrementAndGet();
      return wordResult;
    }));
    Assert.assertSame(romanResult, cache.getAnalysis(romanToken, t -> {
      calls.incrementAndGet();
      return romanResult;
    }));
    Assert.assertEquals(3, calls.get());

    // Subsequent hits return each distinct cached result
    Assert.assertSame(stringResult, cache.getAnalysis("I", k -> {
      calls.incrementAndGet();
      return wordResult;
    }));
    Assert.assertSame(wordResult, cache.getAnalysis(wordToken, t -> {
      calls.incrementAndGet();
      return romanResult;
    }));
    Assert.assertSame(romanResult, cache.getAnalysis(romanToken, t -> {
      calls.incrementAndGet();
      return stringResult;
    }));
    Assert.assertEquals(3, calls.get());
    Assert.assertTrue(cache.toString(), cache.toString().endsWith(expectedHitRate(0.5)));
  }

  @Test
  public void disabledCacheAlwaysInvokesProvider() {
    AnalysisCache disabled = AnalysisCache.builder().disableDynamicCache().build();
    AtomicInteger calls = new AtomicInteger();
    Token token = new Token("kitap", Token.Type.Word, 0, 4);

    disabled.getAnalysis("kitap", s -> {
      calls.incrementAndGet();
      return WordAnalysis.EMPTY_INPUT_RESULT;
    });
    disabled.getAnalysis("kitap", s -> {
      calls.incrementAndGet();
      return WordAnalysis.EMPTY_INPUT_RESULT;
    });
    disabled.getAnalysis(token, t -> {
      calls.incrementAndGet();
      return WordAnalysis.EMPTY_INPUT_RESULT;
    });
    disabled.getAnalysis(token, t -> {
      calls.incrementAndGet();
      return WordAnalysis.EMPTY_INPUT_RESULT;
    });

    Assert.assertEquals(4, calls.get());
    Assert.assertEquals("Cache is disabled.", disabled.toString());
  }

  @Test
  public void nullProviderResultIsNotCached() {
    AnalysisCache cache = AnalysisCache.builder().dynamicCacheSize(16, 128).build();
    AtomicInteger calls = new AtomicInteger();

    Assert.assertNull(cache.getAnalysis("missing", s -> {
      calls.incrementAndGet();
      return null;
    }));
    Assert.assertNull(cache.getAnalysis("missing", s -> {
      calls.incrementAndGet();
      return null;
    }));
    Token missingToken = new Token("missing", Token.Type.Word, 0, 6);
    Assert.assertNull(cache.getAnalysis(missingToken, t -> {
      calls.incrementAndGet();
      return null;
    }));
    Assert.assertNull(cache.getAnalysis(missingToken, t -> {
      calls.incrementAndGet();
      return null;
    }));
    Assert.assertEquals(4, calls.get());
  }

  @Test
  public void turkishMorphologyCachesStringAndTokenAnalysesWithAccurateStats() {
    TurkishMorphology morphology = TurkishMorphology.builder()
        .setLexicon("kitap", "elma")
        .build();

    WordAnalysis firstStr = morphology.analyze("kitap");
    WordAnalysis secondStr = morphology.analyze("kitap");
    Assert.assertSame(firstStr, secondStr);
    Assert.assertEquals(1, firstStr.analysisCount());
    Assert.assertTrue(
        morphology.getCache().toString(),
        morphology.getCache().toString().endsWith(expectedHitRate(0.5)));

    Token token = new Token("elma", Token.Type.Word, 0, 3);
    WordAnalysis firstTok = morphology.analyze(token);
    WordAnalysis secondTok = morphology.analyze(new Token("elma", Token.Type.Word, 5, 8));
    Assert.assertSame(firstTok, secondTok);
    Assert.assertEquals(1, firstTok.analysisCount());
    Assert.assertTrue(
        morphology.getCache().toString(),
        morphology.getCache().toString().endsWith(expectedHitRate(0.5)));

    morphology.invalidateCache();
    WordAnalysis afterInvalidate = morphology.analyze("kitap");
    Assert.assertNotSame(firstStr, afterInvalidate);
    Assert.assertEquals(1, afterInvalidate.analysisCount());
    Assert.assertSame(afterInvalidate, morphology.analyze("kitap"));
  }

  @Test
  public void concurrentMissesConvergeOnSingleCachedInstance() throws Exception {
    AnalysisCache cache = AnalysisCache.builder().dynamicCacheSize(16, 128).build();
    int threads = 4;
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      CountDownLatch ready = new CountDownLatch(threads);
      CountDownLatch start = new CountDownLatch(1);
      List<Future<WordAnalysis>> futures = new ArrayList<>(threads);
      for (int i = 0; i < threads; i++) {
        futures.add(executor.submit(() -> {
          ready.countDown();
          start.await();
          return cache.getAnalysis("kitap", s -> new WordAnalysis(s, s, List.of()));
        }));
      }
      ready.await();
      start.countDown();
      WordAnalysis canonical = futures.get(0).get();
      Assert.assertNotNull(canonical);
      for (int i = 1; i < threads; i++) {
        Assert.assertSame(canonical, futures.get(i).get());
      }
      Assert.assertSame(canonical, cache.getAnalysis("kitap", s -> WordAnalysis.EMPTY_INPUT_RESULT));
    } finally {
      executor.shutdownNow();
    }
  }
}
