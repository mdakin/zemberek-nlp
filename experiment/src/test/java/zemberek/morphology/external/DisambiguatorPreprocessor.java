package zemberek.morphology.external;

import com.google.common.base.Splitter;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import zemberek.core.io.Strings;

public class DisambiguatorPreprocessor {

  static Set<String> punctuations = Sets.newHashSet("", "...", "!", "?", ":", ";", ",", "\"", "'");

  public void processOflazerAnalyzerOutputSak(File oflazerResult, File out) throws IOException {
    try (BufferedWriter sakFile = Files.newBufferedWriter(out.toPath(), StandardCharsets.UTF_8);
        BufferedReader reader =
            Files.newBufferedReader(oflazerResult.toPath(), StandardCharsets.UTF_8)) {
      boolean sentenceStarted = false;
      List<String> parses = Lists.newArrayList();
      String rawLine;
      while ((rawLine = reader.readLine()) != null) {
        String line = rawLine.trim();
        String word = Strings.subStringUntilFirst(line, "\t").trim();
        if (line.length() == 0 && !sentenceStarted) {
          continue;
        }
        if (line.length() == 0 && parses.size() > 0) {
          sakFile.write(processParses(parses));
          sakFile.newLine();
          parses = Lists.newArrayList();
        }
        if (line.length() > 0) {
          if (parses.size() == 0) {
            if (!sentenceStarted) {
              sakFile.write("<S>");
              sakFile.newLine();
            }
            sentenceStarted = true;
          }
          if (punctuations.contains(word)) {
            // because analyser i use does not parse punctuations. i do it myself.
            parses.add(word + "\t" + word + "\t+Punc");
          } else if (!line.endsWith("?")) {
            parses.add(line);
          } else if (!word.equals("#")) {
            String inferred = inferUnknownWordParse(word);
            System.out.println("Bad word: [" + line + "] inferred to [" + inferred + "]");
            parses.add(inferred);
          }
        }
        if (word.equals("#")) {
          sentenceStarted = false;
          sakFile.write("#\t#\t+Punc");
          sakFile.newLine();
          sakFile.write("</S>");
          sakFile.newLine();
          parses = new ArrayList<>();
        }
      }
    }
  }

  public void processOflazerAnalyzerOutputYuret(File oflazerResult, File out) throws IOException {
    try (BufferedWriter yuretFileWriter =
            Files.newBufferedWriter(out.toPath(), Charset.forName("ISO-8859-9"));
        BufferedReader reader =
            Files.newBufferedReader(oflazerResult.toPath(), StandardCharsets.UTF_8)) {
      yuretFileWriter.write("<DOC>\t<DOC>");
      yuretFileWriter.newLine();
      yuretFileWriter.newLine();
      boolean sentenceStarted = false;
      List<String> parses = new ArrayList<>();
      String rawLine;
      while ((rawLine = reader.readLine()) != null) {
        String line = rawLine.trim().replaceAll("AorPart", "PresPart");

        String word = Strings.subStringUntilFirst(line, "\t").trim();
        if (line.length() == 0 && !sentenceStarted) {
          continue;
        }
        if (line.length() == 0 && parses.size() > 0) {
          for (String parse : parses) {
            yuretFileWriter.write(parse);
            yuretFileWriter.newLine();
          }
          yuretFileWriter.newLine();
          yuretFileWriter.newLine();
          parses = Lists.newArrayList();
        }
        if (line.length() > 0) {
          if (parses.size() == 0) {
            if (!sentenceStarted) {
              yuretFileWriter.write("<S>\t<S>");
              yuretFileWriter.newLine();
              yuretFileWriter.newLine();
            }
            sentenceStarted = true;
          }
          if (punctuations.contains(word)) {
            // because analyser i use does not parse punctuations. i do it myself.
            parses.add(word + "\t" + word + "\t+Punc");
          } else if (!line.endsWith("?")) {
            parses.add(line);
          } else if (!word.equals("#")) {
            String inferred = inferUnknownWordParse(word);
            System.out.println("Bad word: [" + line + "] inferred to [" + inferred + "]");
            parses.add(inferred);
          }
        }
        if (word.equals("#")) {
          sentenceStarted = false;
          yuretFileWriter.write("</S>\t</S>\n");
          yuretFileWriter.newLine();
          parses = new ArrayList<>();
        }
      }
      yuretFileWriter.write("</DOC>\t</DOC>");
      yuretFileWriter.newLine();
    }
  }


  private String inferUnknownWordParse(String word) {
    if (Character.isUpperCase(word.charAt(0))) {
      return word + "\t" + word + "\t+Noun+Prop+A3sg+Pnon+Nom";
    } else {
      return word + "\t" + word + "\t+Noun+A3sg+Pnon+Nom";
    }
  }

  private String processParses(List<String> parses) {
    if (parses.size() == 0) {
      throw new IllegalArgumentException("Zero parse result is not acceptable.");
    }
    String word = Strings.subStringUntilFirst(parses.get(0), "\t");
    StringBuilder sb = new StringBuilder(word).append(" ");
    for (String parse : parses) {
      int i = 0;
      for (String token : Splitter.on("\t").split(parse)) {
        if (i == 0) {
          i++;
          continue;
        }
        sb.append(token);
      }
      sb.append(" ");
    }
    return sb.toString().trim();
  }
}
