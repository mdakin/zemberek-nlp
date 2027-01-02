package zemberek.morphology.analysis.mwe;

import java.util.Objects;

/**
 * Immutable configuration for Multi-Word Expression (MWE) recognition in
 * {@link zemberek.morphology.TurkishMorphology}.
 *
 * <p>Passing an {@code MweConfig} to {@code TurkishMorphology.Builder.enableMultiWordExpressions}
 * activates MWE analysis; leaving it unset keeps MWE dictionaries unloaded and zero-cost.
 */
public final class MweConfig {

  private static final MweConfig DEFAULT = builder().build();

  private final MweMode mode;
  private final MultiWordExpressionLexicon mweLexicon;
  private final VerbalMweLexicon verbalMweLexicon;
  private final boolean enableVerbalMwes;
  private final boolean enableProductiveMReduplication;
  private final boolean includeProperGazetteer;
  private final boolean includePersonGazetteer;

  private MweConfig(Builder builder) {
    this.mode = Objects.requireNonNull(builder.mode, "mode");
    this.mweLexicon = builder.mweLexicon;
    this.verbalMweLexicon = builder.verbalMweLexicon;
    this.enableVerbalMwes = builder.enableVerbalMwes;
    this.enableProductiveMReduplication = builder.enableProductiveMReduplication;
    this.includeProperGazetteer = builder.includeProperGazetteer;
    this.includePersonGazetteer = builder.includePersonGazetteer;
  }

  /** Default configuration: {@link MweMode#SPAN}, default {@code tr/mwe.dict} + {@code tr/lvc.dict}, and {@code m}-reduplication. */
  public static MweConfig defaults() {
    return DEFAULT;
  }

  /** Configuration with the given {@link MweMode} and default dictionaries/rules. */
  public static MweConfig ofMode(MweMode mode) {
    return mode == MweMode.SPAN ? DEFAULT : builder().mode(mode).build();
  }

  public static Builder builder() {
    return new Builder();
  }

  public MweMode mode() {
    return mode;
  }

  /** Custom Layer-1 lexicon, or {@code null} to load {@link MultiWordExpressionLexicon#getDefault()}. */
  public MultiWordExpressionLexicon mweLexicon() {
    return mweLexicon;
  }

  /** Custom Layer-2 verbal lexicon, or {@code null} to load {@link VerbalMweLexicon#getDefault()}. */
  public VerbalMweLexicon verbalMweLexicon() {
    return verbalMweLexicon;
  }

  public boolean enableVerbalMwes() {
    return enableVerbalMwes;
  }

  public boolean enableProductiveMReduplication() {
    return enableProductiveMReduplication;
  }

  /** Whether to append the bundled multi-word proper-entity gazetteer ({@code tr/mwe-proper.dict}). */
  public boolean includeProperGazetteer() {
    return includeProperGazetteer;
  }

  /** Whether to append the bundled multi-word person-name gazetteer ({@code tr/mwe-person.dict}). */
  public boolean includePersonGazetteer() {
    return includePersonGazetteer;
  }

  /** Resolves the effective Layer-1 {@link MultiWordExpressionLexicon} for this configuration. */
  public MultiWordExpressionLexicon resolveLexicon() {
    var base = mweLexicon != null ? mweLexicon : MultiWordExpressionLexicon.getDefault();
    if (!includeProperGazetteer && !includePersonGazetteer) {
      return base;
    }
    var builder = MultiWordExpressionLexicon.builder().addLexicon(base);
    if (includeProperGazetteer) {
      builder.addDefaultProper();
    }
    if (includePersonGazetteer) {
      builder.addDefaultPersonNames();
    }
    return builder.build();
  }

  public static final class Builder {
    private MweMode mode = MweMode.SPAN;
    private MultiWordExpressionLexicon mweLexicon;
    private VerbalMweLexicon verbalMweLexicon;
    private boolean enableVerbalMwes = true;
    private boolean enableProductiveMReduplication = true;
    private boolean includeProperGazetteer = false;
    private boolean includePersonGazetteer = false;

    private Builder() {}

    public Builder mode(MweMode mode) {
      this.mode = Objects.requireNonNull(mode, "mode");
      return this;
    }

    public Builder mweLexicon(MultiWordExpressionLexicon mweLexicon) {
      this.mweLexicon = mweLexicon;
      return this;
    }

    public Builder verbalMweLexicon(VerbalMweLexicon verbalMweLexicon) {
      this.verbalMweLexicon = verbalMweLexicon;
      return this;
    }

    public Builder enableVerbalMwes(boolean enable) {
      this.enableVerbalMwes = enable;
      return this;
    }

    public Builder enableProductiveMReduplication(boolean enable) {
      this.enableProductiveMReduplication = enable;
      return this;
    }

    public Builder includeProperGazetteer(boolean include) {
      this.includeProperGazetteer = include;
      return this;
    }

    public Builder includePersonGazetteer(boolean include) {
      this.includePersonGazetteer = include;
      return this;
    }

    public MweConfig build() {
      return new MweConfig(this);
    }
  }
}
