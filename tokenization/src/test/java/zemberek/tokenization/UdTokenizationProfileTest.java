package zemberek.tokenization;

import java.util.List;
import org.junit.Assert;
import org.junit.Test;

public class UdTokenizationProfileTest {

  @Test
  public void udBounSplitsHyphenatedWordsAndPreservesOffsetsAndTypes() {
    String text = "Türk-İş ve Pol-Der'in 4-5 kişilik ekibi geldi.";
    List<Token> tokens = TurkishTokenizer.UD_BOUN.tokenize(text);
    List<String> forms = tokens.stream().map(Token::getText).toList();

    Assert.assertEquals(
        List.of("Türk", "-", "İş", "ve", "Pol", "-", "Der'in", "4", "-", "5", "kişilik", "ekibi", "geldi", "."),
        forms);

    for (Token tok : tokens) {
      Assert.assertEquals(tok.getText(), text.substring(tok.getStart(), tok.getEnd() + 1));
    }
    Assert.assertEquals(Token.Type.Punctuation, tokens.get(1).getType());
    Assert.assertEquals(Token.Type.WordWithSymbol, tokens.get(6).getType());
    Assert.assertEquals(Token.Type.Number, tokens.get(7).getType());
    Assert.assertEquals(Token.Type.Number, tokens.get(9).getType());

    // Default tokenizer behavior remains unchanged
    Assert.assertTrue(TurkishTokenizer.DEFAULT.tokenizeToStrings(text).contains("Türk-İş"));
  }

  @Test
  public void udBounDoesNotSplitUrlsEmailsOrDates() {
    String text = "https://example.com/a-b test-user@mail.com 10.04.2026";
    List<String> forms = TurkishTokenizer.UD_BOUN.tokenizeToStrings(text);
    Assert.assertEquals(
        List.of("https://example.com/a-b", "test-user@mail.com", "10.04.2026"),
        forms);
  }

  @Test
  public void udBounMergesAdjacentQuoteAndParenPeriodClustersOnly() {
    String text = "\"Geldi.\" dedi (Tamam.) ve \"Bekle...\" diye ekledi. \"Yeni\"";
    List<Token> tokens = TurkishTokenizer.UD_BOUN.tokenize(text);
    List<String> forms = tokens.stream().map(Token::getText).toList();

    Assert.assertEquals(
        List.of("\"", "Geldi", ".\"", "dedi", "(", "Tamam", ".)", "ve", "\"", "Bekle", "...\"", "diye", "ekledi", ".", "\"", "Yeni", "\""),
        forms);

    for (Token tok : tokens) {
      Assert.assertEquals(tok.getText(), text.substring(tok.getStart(), tok.getEnd() + 1));
    }
  }
}
