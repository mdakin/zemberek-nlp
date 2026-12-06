package zemberek.dependency;

import com.google.common.base.Splitter;
import com.google.common.collect.Lists;
import com.google.common.primitives.Ints;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import zemberek.core.collections.Histogram;

public class ConllTreebankReader {

  public static void main(String[] args) throws IOException {
    ConllTreebankReader reader = new ConllTreebankReader();
    //List<DependencySentence> trainingAll = reader.readSentences(new File("data/treebank/tr/treebank-projective.conll"));
    List<DependencySentence> testAll = reader
        .readSentences(new File("data/treebank/tr/turkish-metu-sabanci-test.conll"));
    List<String> sentences = new ArrayList<>();
    for (DependencySentence depSentence : testAll) {
      String sentence = depSentence.getAsSentence();
      if (sentence.split("[ ]").length > 2) {
        sentences.add(sentence);
      }
    }
    Files.write(
        Path.of("data/treebank/tr/turkish-metu-sabanci-test.txt"),
        sentences,
        StandardCharsets.UTF_8);
    //reader.generateCrossValidationSets(trainingAll, testAll, new File("data/dp-experiments/10fold"), "default", 10);
  }

  public List<DependencySentence> readSentences(File connlFile) throws IOException {
    List<DependencySentence> sentences = new ArrayList<>();
    List<String> lines = Files.readAllLines(connlFile.toPath(), StandardCharsets.UTF_8);

    List<DependencyItem> items = new ArrayList<>();
    for (String line : lines) {
      if (line.trim().length() == 0) {
        if (items.size() > 0) {
          sentences.add(new DependencySentence(items));
        }
        items = new ArrayList<>();
      } else {
        items.add(DependencyItem.buildFromConnlLine(line));
      }
    }
    if (items.size() > 0) {
      sentences.add(new DependencySentence(items));
    }
    return sentences;
  }

  public void generateCrossValidationSets(
      List<DependencySentence> trainingSentences,
      List<DependencySentence> testSentences,
      File directory,
      String name,
      int split) throws IOException {

    directory.mkdirs();
    int chunkSizeTest = testSentences.size() / split;

    for (int i = 0; i < split; i++) {
      int start = chunkSizeTest * i;
      int end = start + chunkSizeTest;
      if (i == split - 1) {
        end = testSentences.size();
      }
      List<DependencySentence> testSet = testSentences.subList(start, end);
      saveSentences(testSet, new File(directory, name + "-test-" + i + ".conll"));

      LinkedHashSet<DependencySentence> trainingSet = new LinkedHashSet<>(trainingSentences);
      for (DependencySentence dependencySentence : testSet) {
        trainingSet.remove(dependencySentence);
      }
      saveSentences(new ArrayList<>(trainingSet), new File(directory, name + "-train-" + i + ".conll"));
    }
  }

  public void saveSentences(List<DependencySentence> sentences, File file) throws IOException {
    try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
      for (DependencySentence sentence : sentences) {
        writer.write(sentence.getAsConnlString());
        writer.newLine();
        writer.newLine();
      }
    }
  }

  public void dumpStats(List<DependencySentence> sentences, File statFile) throws IOException {
    Histogram<CoarsePosTag> coarsePos = new Histogram<>();
    Histogram<PosTag> pos = new Histogram<>();
    Histogram<DependencyRelation> depRelations = new Histogram<>();
    Histogram<String> morphItems = new Histogram<>();

    for (DependencySentence sentence : sentences) {
      for (DependencyItem item : sentence.items) {
        coarsePos.add(item.coarsePosTag);
        pos.add(item.posTag);
        depRelations.add(item.depRelation);
        morphItems.add(Lists
            .newArrayList(Splitter.on("|").trimResults().omitEmptyStrings().split(item.feats)));
      }
    }
    try (BufferedWriter writer =
        Files.newBufferedWriter(statFile.toPath(), StandardCharsets.UTF_8)) {
      writeLine(writer, "Sentence count:" + sentences.size());
      writeLine(writer, "\nCoarse POS values:\n");
      for (CoarsePosTag coarsePo : coarsePos.getSortedList()) {
        writeLine(writer, coarsePo.getAsConnlValue() + " : " + coarsePos.getCount(coarsePo));
      }
      writeLine(writer, "\nPOS values:\n");
      for (PosTag posTag : pos.getSortedList()) {
        writeLine(writer, posTag.getAsConnlValue() + " : " + pos.getCount(posTag));
      }
      writeLine(writer, "\nDEP Rel values:\n");
      for (DependencyRelation depRel : depRelations.getSortedList()) {
        writeLine(writer, depRel.getAsConnlString() + " : " + depRelations.getCount(depRel));
      }
      for (String morphItem : morphItems.getSortedList()) {
        writeLine(writer, morphItem + " : " + morphItems.getCount(morphItem));
      }
    }
  }

  public void separateShortAndLongSentences(List<DependencySentence> sentences, int shortAmount)
      throws IOException {
    List<DependencySentence> sentencesToBeSorted = new ArrayList<>(sentences);
    sentencesToBeSorted.sort((o1, o2) -> Ints.compare(o1.items.size(), o2.items.size()));
    List<DependencySentence> shorts = new ArrayList<>();
    List<DependencySentence> longs = new ArrayList<>();
    for (DependencySentence dependencySentence : sentencesToBeSorted) {
      if (dependencySentence.lemmaCount() > 2 && shorts.size() < shortAmount) {
        shorts.add(dependencySentence);
      } else {
        longs.add(dependencySentence);
      }
    }
    saveSentences(shorts, new File("shorts.conll"));
    saveSentences(longs, new File("longs.conll"));
  }

  private static void writeLine(BufferedWriter writer, String line) throws IOException {
    writer.write(line);
    writer.newLine();
  }
}
