package zemberek.langid.model;

/**
 * Character NGram model interface
 */
public interface CharNgramLanguageModel {

  /**
   * @param gram calculates log probability of a gram from this model.
   * @return natural log probability value.
   */
  double gramProbability(String gram);

  /**
   * Calculates log probability of slice {@code [start, start + length)} of {@code content} using a
   * precomputed {@code initialHash} from {@code MultiLevelMphf.hash(content, start, length, -1)}.
   */
  default double gramProbability(String content, int start, int length, int initialHash) {
    return gramProbability(content.substring(start, start + length));
  }

  /**
   * Order of the model (usually 2,3,.)
   *
   * @return order
   */
  int getOrder();

  /**
   * model identifier String
   *
   * @return id.
   */
  String getId();
}
