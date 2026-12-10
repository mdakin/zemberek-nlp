package zemberek.morphology.analysis.mwe;

import zemberek.core.enums.StringEnum;
import zemberek.core.enums.StringEnumMap;

/**
 * Semantic classification for multi-word expressions (MWEs).
 */
public enum MweType implements StringEnum {
  REDUP("Redup"),
  COMPOUND("Compound"),
  FIXED("Fixed"),
  PROPER("Proper"),
  PRODUCTIVE_M_REDUP("MRedup");

  private static final StringEnumMap<MweType> MAP = StringEnumMap.get(MweType.class);

  private final String form;

  MweType(String form) {
    this.form = form;
  }

  @Override
  public String getStringForm() {
    return form;
  }

  public static MweType fromString(String s) {
    return MAP.getEnum(s);
  }
}
