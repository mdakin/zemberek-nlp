# Zemberek JSON & JSON Lines (`JSONL`) Output Schema

`JsonMorphologyFormatter` (`zemberek.morphology.analysis.format.JsonMorphologyFormatter`) serializes Zemberek morphological and multi-word expression (MWE) analyses—`SingleAnalysis`, `WordAnalysis`, and disambiguated `SentenceAnalysis`—into strict **RFC 8259 JSON** and **JSON Lines (`JSONL`)** with **zero external library dependencies**.

---

## 1. Formatter Presets & Builder Options

| Preset / Factory | `prettyPrint` | `includeGroups` | `includeMorphemeDetails` | `includeAlternatives` | Primary Use Case |
| :--- | :---: | :---: | :---: | :---: | :--- |
| `JsonMorphologyFormatter.JSONL` / `jsonl()` | `false` | `true` | `false` | `false` | **Default streaming profile:** 1 compact JSON object per sentence line (`formatJsonLines`) for Python, DuckDB, Spark, and LLM pipelines. |
| `JsonMorphologyFormatter.PRETTY` / `pretty()` | `true` | `true` | `false` | `false` | Human-readable 2-space indented JSON for REST APIs, CLI inspection, and the Zemberek Web Demo. |
| `JsonMorphologyFormatter.COMPACT` / `compact()` | `false` | `false` | `false` | `false` | Minimal payload omitting `groups` when flat lemma/POS/formatted-parse fields suffice. |
| `JsonMorphologyFormatter.DETAILED` / `detailed()` | `true` | `true` | `true` | `true` | Full diagnostic dump including per-morpheme surface allomorphs (`morphemeDetails`) and competing disambiguation candidates (`alternatives`). |

Custom configurations can be built via `JsonMorphologyFormatter.builder()`:

```java
TurkishMorphology morphology = TurkishMorphology.builder()
    .useDefaultLexicon()
    .enableMultiWordExpressions() // MweMode.SPAN default + Layer-2 LVC/VID
    .build();

SentenceAnalysis sa = morphology.analyzeAndDisambiguate("Saçına fön çektirdi.");

// 1. Human-readable pretty JSON object
String prettyJson = JsonMorphologyFormatter.PRETTY.formatSentence(sa);

// 2. Corpus streaming: one single-line JSON object per sentence separated by '\n'
String jsonl = JsonMorphologyFormatter.JSONL.formatJsonLines(List.of(sa));

// 3. Custom builder (e.g., compact JSONL with morpheme allomorph details and lexical analysis string)
JsonMorphologyFormatter custom = JsonMorphologyFormatter.builder()
    .prettyPrint(false)
    .includeGroups(true)
    .includeMorphemeDetails(true)
    .includeAlternatives(false)
    .analysisFormatter(AnalysisFormatters.DEFAULT_LEXICAL)
    .build();
```

---

## 2. Core Conventions

- **Naming & Encoding:** All property names use `camelCase`. Strings conform strictly to RFC 8259 (`"`, `\`, and control characters `U+0000..U+001F` escaped; non-ASCII Turkish UTF-8 characters emitted directly without `\uXXXX` bloat).
- **0-Based Indexing & Half-Open Offsets:**
  - `tokens[i].index`, `mwes[m].tokens`, and `mwes[m].head` are **0-based** indices into the sentence's `tokens` array.
  - `tokens[i].start` and `tokens[i].end` are **0-based half-open `[start, end)` UTF-16 code-unit (`String.charAt`) offsets** into `text` (`-1` if unaligned). Offset matching tolerates Zemberek's quote/hyphen normalizations (`’` → `'`, `“”`/`''` → `"`, `–`/`—` → `-`) as well as whitespace-spanning merged tokens under `MweMode.MERGE`.
- **1-Based Stand-Off MWE IDs:** `mwes[m].id` and `tokens[i].mweIds` use **1-based** sentence-local integers (`1, 2, ...`) so MWE identifiers align 1-to-1 across `JsonMorphologyFormatter`, `ZemberekSentenceFormatter`, `ConlluFormatter` (`MISC` `Mwe=1:LVC`), and 11-column PARSEME `.cupt`.
- **Additive Schema Evolution:** Optional flags (`includeGroups`, `includeMorphemeDetails`, `includeAlternatives`) **only add** sibling keys (`groups`, `morphemeDetails`, `alternatives`); existing keys never change type or shape across presets.

---

## 3. Object Schemas & Field Reference

`JsonMorphologyFormatter` supports three entry levels:
1. **Sentence level:** `formatSentence(SentenceAnalysis)`, `formatSentence(String sentId, SentenceAnalysis)`, `formatJsonLines(List<SentenceAnalysis>)`, and `formatJsonArray(List<SentenceAnalysis>)`.
2. **Word candidate level:** `format(WordAnalysis)` (all morphological parses of an isolated token before disambiguation).
3. **Single parse level:** `format(SingleAnalysis)` (implements `AnalysisFormatter`).

### 3.1 Sentence Object

| Field | Type | Presence | Description |
| :--- | :--- | :--- | :--- |
| `sentId` | `string` | Optional | Sentence identifier. Present when non-empty `sentId` is passed to `formatSentence(sentId, sa)`, or auto-assigned (`"1"`, `"2"`, ...) in `formatJsonLines` / `formatJsonArray` when formatting 2+ sentences. |
| `text` | `string` | Always | Original input sentence (`SentenceAnalysis.getSentence()`, or `""` if null). |
| `tokens` | `Token[]` | Always | Disambiguated sentence tokens in surface order (`0 .. tokens.length - 1`). |
| `mwes` | `Mwe[]` | Always | Stand-off multi-word expression spans (`SentenceAnalysis.getMweSpans()`); `[]` when none match or MWE analysis is disabled. |

### 3.2 Token Object & Shared `SingleAnalysis` Fields

A `Token` object combines sentence-position metadata (`index`, `surface`, `normalized`, `start`, `end`, `mweIds`) with the core `SingleAnalysis` fields of the disambiguated best parse. Standalone `format(SingleAnalysis)` and elements of `alternatives[]` / `WordAnalysis.analyses[]` emit the exact same `SingleAnalysis` subset (marked **Core** below):

| Field | Type | Scope | Description |
| :--- | :--- | :--- | :--- |
| `index` | `integer` | Token | 0-based token index in `tokens[]`. |
| `surface` | `string` | Token | Raw token text as tokenized from the sentence (`WordAnalysis.getInput()`). |
| `normalized` | `string` | Token | Apostrophe/quote-normalized token input (`WordAnalysis.getNormalizedInput()`). |
| `start` | `integer` | Token | Inclusive 0-based character start offset in `text` (`-1` if unaligned). |
| `end` | `integer` | Token | Exclusive 0-based character end offset in `text` (`-1` if unaligned). |
| `lemma` | `string` | **Core** | Dictionary citation headword (`DictionaryItem.lemma`), e.g. `"çekmek"` (verbs carry `-mak`/`-mek`), `"Ankara"`, `"hafta sonu"`, or `"UNK"` when `unknown=true`. |
| `root` | `string` | **Core** | Bare lexical root (`DictionaryItem.root`), e.g. `"çek"`, `"kitap"`, `"ankara"`. |
| `stem` | `string` | **Core** | Surface stem allomorph realized in the word (`SingleAnalysis.getStem()`), e.g. `"kitab"` in `"kitabı"`, `"gid"` in `"gidiyor"`. |
| `ending` | `string` | **Core** | Concatenated surface suffix string following `stem` (`""` when uninflected or `unknown=true`). |
| `lemmas` | `string[]` | **Core** | Root plus cumulative derived stems across Inflectional Groups (`SingleAnalysis.getLemmas()`), e.g. `["çek", "çektir"]` for `"çektirdi"`, `["kitap", "kitaplık"]` for `"kitaplıkta"`; `[]` when `unknown=true`. |
| `pos` | `string` | **Core** | Effective `PrimaryPos` short tag of the **final** Inflectional Group after derivations (`"Noun"`, `"Verb"`, `"Adj"`, `"Adv"`, `"Pron"`, `"Det"`, `"Num"`, `"Postp"`, `"Conj"`, `"Ques"`, `"Interj"`, `"Dup"`, `"Punc"`, or `"Unk"`). |
| `dictPos` | `string` | **Core** | Dictionary `PrimaryPos` short tag of the **root** item before derivations (e.g. `dictPos="Verb"` and `pos="Noun"` on participle `"okuduğum"`). |
| `secondaryPos` | `string \| null` | **Core** | Dictionary `SecondaryPos` short tag (`"Prop"`, `"Time"`, `"Abbrv"`, `"RegAbbrv"`, `"Pers"`, `"Demons"`, `"Quant"`, `"Ques"`, `"Reflex"`, `"Card"`, `"Ord"`, `"Dist"`, `"PCDat"`, `"PCAbl"`, etc.), or `null` when `None` / `UnknownSec`. |
| `mweType` | `string \| null` | **Core** | Non-null (`"Compound"`, `"Proper"`, `"Fixed"`, `"Redup"`, `"MRedup"`) **only** when a contiguous Layer-1 MWE is merged into a single token under `MweMode.MERGE`; `null` on single-word tokens and in `MweMode.SPAN`. |
| `unknown` | `boolean` | **Core** | `true` iff the token could not be analyzed (`SingleAnalysis.isUnknown()`). |
| `runtime` | `boolean` | **Core** | `true` iff the `DictionaryItem` was generated dynamically at runtime (`UnidentifiedTokenAnalyzer` for numbers/OOV proper nouns with apostrophes, or productive `m`-reduplication). |
| `informal` | `boolean` | **Core** | `true` iff any morpheme in the analysis is informal (`*_Informal`, e.g. `Prog1_Informal`, `Fut_Informal`). |
| `mweIds` | `integer[]` | Token | 1-based IDs of all `mwes[]` entries covering this token (`[]` if none). |
| `analysis` | `string` | **Core** | Formatted string representation from `analysisFormatter` (default `AnalysisFormatters.DEFAULT`, e.g. `"[çekmek:Verb] çek:Verb\|tir:Caus→Verb+di:Past+A3sg"`). |
| `groups` | `Group[]` | Opt (`true` default) | Ordered Inflectional Groups (`IG`s) from root (`g = 0`) to final derivation (`g = groupCount - 1`). Present when `includeGroups=true`. |
| `alternatives` | `SingleAnalysis[]` | Opt (`false` default) | Competing morphological parses of this token excluding the chosen `best` parse. Present only when `includeAlternatives=true`. |

### 3.3 Inflectional Group (`groups[g]`) & Extended `morphemeDetails`

In Turkish computational morphology, a word consists of one or more **Inflectional Groups (`IG`s)** separated by derivational boundaries (`|` in Zemberek, `^DB+` in Oflazer). `JsonMorphologyFormatter` models each IG cleanly without repeating structural POS/derivation tags inside the inflectional suffix list:

| Field | Type | Presence | Description |
| :--- | :--- | :--- | :--- |
| `pos` | `string` | Always | Part of speech of this IG (`"Noun"`, `"Verb"`, `"Adj"`, ..., or `"Unk"`). |
| `derivation` | `string \| null` | Always | `null` on the root group (`g = 0`); on derived groups (`g > 0`), the derivational morpheme ID that created this IG (e.g. `"Caus"`, `"Pass"`, `"With"`, `"Ness"`, `"PastPart"`, `"Zero"`). |
| `lemma` | `string` | Always | Cumulative stem/lemma at this IG boundary with consonant-voicing reversal restored (`"kitap"` → `"kitaplık"`, `"çek"` → `"çektir"`, `"UNK"` if unknown). |
| `surface` | `string` | Always | Exact surface substring spanned by this IG (e.g. `"çek"` on `g = 0` and `"tirdi"` on `g = 1` for `"çektirdi"`; `""` on zero-surface `Zero` copula IGs). |
| `morphemes` | `string[]` | Always | Pure **inflectional** morpheme IDs belonging to this IG (e.g. `["A3sg", "P3sg", "Dat"]`, `["Past", "A3sg"]`, or `[]` when a stem immediately undergoes derivation). Root POS markers, leading derivational morphemes, and zero-surface target POS placeholders are factored into `pos` and `derivation`. |
| `morphemeDetails` | `MorphemeDetail[]` | Opt (`includeMorphemeDetails=true`) | Additive fine-grained morpheme breakdown preserving surface allomorphs and informal morpheme mappings (see below). |

Each **`MorphemeDetail`** element in `morphemeDetails[]` contains:

| Field | Type | Presence | Description |
| :--- | :--- | :--- | :--- |
| `id` | `string` | Always | Zemberek `Morpheme.id` (includes root POS on `g = 0`, derivational morpheme ID at `k = 0` on `g > 0`, and every inflectional morpheme; synthetic zero-surface target POS placeholders on `g > 0` are omitted). |
| `surface` | `string` | Always | Surface allomorph realized for this morpheme (e.g. `"tir"`, `"di"`, `"ına"`), or `""` for null-surface morphemes (`A3sg`, `Pres`, `Zero`). |
| `derivational` | `boolean` | When `true` | `true` on derivational morphemes (`Caus`, `Pass`, `With`, `PastPart`, `Zero`, etc.); omitted when `false`. |
| `informal` | `boolean` | When `true` | `true` on colloquial/informal morphemes (`Fut_Informal`, `Prog1_Informal`, etc.); omitted when `false`. |
| `canonicalId` | `string` | When `informal=true` | Formal canonical morpheme ID mapped by `Morpheme.mappedMorpheme` (e.g. `"Fut"` for `"Fut_Informal"`). |

### 3.4 Stand-Off Multi-Word Expression Object (`mwes[m]`)

Both **Layer-1** lexical/syntactic MWEs (`Compound`, `Proper`, `Fixed`, `Redup`, `MRedup`) and **Layer-2** clausal verbal MWEs (`LVC`, `VID`) populate `mwes[]` via `SentenceAnalysis.getMweSpans()`:

| Field | Type | Description |
| :--- | :--- | :--- |
| `id` | `integer` | 1-based MWE identifier within the sentence (`1, 2, ...`), ordered by `(firstTokenIndex, -tokenCount)`. |
| `type` | `string` | `MweType` label: `"Compound"`, `"Proper"`, `"Fixed"`, `"Redup"`, `"MRedup"`, `"LVC"`, or `"VID"`. |
| `lemma` | `string` | Canonical dictionary MWE citation lemma (e.g. `"hafta sonu"`, `"fön çekmek"`, `"ok yaydan çıkmak"`). Productive voice derivations do **not** alter `lemma`. |
| `surface` | `string` | Space-joined surface forms of the participating `tokens` in sentence order (e.g. `"fön çektirdi"`, `"yardım etmedi"`). |
| `tokens` | `integer[]` | Ascending 0-based indices into `tokens[]` (e.g. `[1, 2]` when contiguous; `[1, 3]` on discontinuous `"Bize yardım bile etmedi."`). Under `MweMode.MERGE`, a merged Layer-1 MWE points to its single collapsed token `[i]`. |
| `head` | `integer` | 0-based index into `tokens[]` of the inflectional/syntactic head token (typically the rightmost noun or verb component). |
| `contiguous` | `boolean` | `true` iff `tokens` form an unbroken consecutive span (`tokens[k] == tokens[k-1] + 1`). |
| `voice` | `string[]` | Productive verbal voice derivations stacked on the head verb *after* the canonical verbal MWE root, in derivation order (e.g. `["Caus"]` on `"Saçına fön çektirdi."`, `["Pass"]` on `"göz önünde bulundurulmalıdır"`, or `[]`). |

### 3.5 Isolated Word Candidate Object (`format(WordAnalysis)`)

Calling `formatter.format(wordAnalysis)` serializes all candidate morphological parses of a single word prior to sentence disambiguation:

| Field | Type | Description |
| :--- | :--- | :--- |
| `surface` | `string` | Original word input (`WordAnalysis.getInput()`). |
| `normalized` | `string` | Normalized word input (`WordAnalysis.getNormalizedInput()`). |
| `correct` | `boolean` | `WordAnalysis.isCorrect()` (`true` when at least one non-unknown parse exists). |
| `analyses` | `SingleAnalysis[]` | Array of core `SingleAnalysis` objects (`[]` if none). |

---

## 4. Concrete Examples

### 4.1 Sentence Analysis (`PRETTY`, Default `MweMode.SPAN` + Causative `LVC`)

Input: `"Saçına fön çektirdi."`

```json
{
  "text": "Saçına fön çektirdi.",
  "tokens": [
    {
      "index": 0,
      "surface": "Saçına",
      "normalized": "Saçına",
      "start": 0,
      "end": 6,
      "lemma": "saç",
      "root": "saç",
      "stem": "saç",
      "ending": "ına",
      "lemmas": ["saç"],
      "pos": "Noun",
      "dictPos": "Noun",
      "secondaryPos": null,
      "mweType": null,
      "unknown": false,
      "runtime": false,
      "informal": false,
      "mweIds": [],
      "analysis": "[saç:Noun] saç:Noun+A3sg+ı:P3sg+na:Dat",
      "groups": [
        {
          "pos": "Noun",
          "derivation": null,
          "lemma": "saç",
          "surface": "saçına",
          "morphemes": ["A3sg", "P3sg", "Dat"]
        }
      ]
    },
    {
      "index": 1,
      "surface": "fön",
      "normalized": "fön",
      "start": 7,
      "end": 10,
      "lemma": "fön",
      "root": "fön",
      "stem": "fön",
      "ending": "",
      "lemmas": ["fön"],
      "pos": "Noun",
      "dictPos": "Noun",
      "secondaryPos": null,
      "mweType": null,
      "unknown": false,
      "runtime": false,
      "informal": false,
      "mweIds": [1],
      "analysis": "[fön:Noun] fön:Noun+A3sg",
      "groups": [
        {
          "pos": "Noun",
          "derivation": null,
          "lemma": "fön",
          "surface": "fön",
          "morphemes": ["A3sg"]
        }
      ]
    },
    {
      "index": 2,
      "surface": "çektirdi",
      "normalized": "çektirdi",
      "start": 11,
      "end": 19,
      "lemma": "çekmek",
      "root": "çek",
      "stem": "çek",
      "ending": "tirdi",
      "lemmas": ["çek", "çektir"],
      "pos": "Verb",
      "dictPos": "Verb",
      "secondaryPos": null,
      "mweType": null,
      "unknown": false,
      "runtime": false,
      "informal": false,
      "mweIds": [1],
      "analysis": "[çekmek:Verb] çek:Verb|tir:Caus→Verb+di:Past+A3sg",
      "groups": [
        {
          "pos": "Verb",
          "derivation": null,
          "lemma": "çek",
          "surface": "çek",
          "morphemes": []
        },
        {
          "pos": "Verb",
          "derivation": "Caus",
          "lemma": "çektir",
          "surface": "tirdi",
          "morphemes": ["Past", "A3sg"]
        }
      ]
    },
    {
      "index": 3,
      "surface": ".",
      "normalized": ".",
      "start": 19,
      "end": 20,
      "lemma": ".",
      "root": ".",
      "stem": ".",
      "ending": "",
      "lemmas": ["."],
      "pos": "Punc",
      "dictPos": "Punc",
      "secondaryPos": null,
      "mweType": null,
      "unknown": false,
      "runtime": false,
      "informal": false,
      "mweIds": [],
      "analysis": "[.:Punc] .:Punc",
      "groups": [
        {
          "pos": "Punc",
          "derivation": null,
          "lemma": ".",
          "surface": ".",
          "morphemes": []
        }
      ]
    }
  ],
  "mwes": [
    {
      "id": 1,
      "type": "LVC",
      "lemma": "fön çekmek",
      "surface": "fön çektirdi",
      "tokens": [1, 2],
      "head": 2,
      "contiguous": true,
      "voice": ["Caus"]
    }
  ]
}
```

### 4.2 Extended `morphemeDetails` (`DETAILED` Mode on Informal / Derived Input)

When `includeMorphemeDetails(true)` is enabled, each group retains `morphemes` for fast tag filtering and adds `morphemeDetails` for surface allomorphs and informal normalization:

```json
{
  "lemma": "okumak",
  "root": "oku",
  "stem": "oku",
  "ending": "ycam",
  "lemmas": ["oku"],
  "pos": "Verb",
  "dictPos": "Verb",
  "secondaryPos": null,
  "mweType": null,
  "unknown": false,
  "runtime": false,
  "informal": true,
  "analysis": "[okumak:Verb] oku:Verb+yca:Fut_Informal+m:A1sg",
  "groups": [
    {
      "pos": "Verb",
      "derivation": null,
      "lemma": "oku",
      "surface": "okuycam",
      "morphemes": ["Fut_Informal", "A1sg"],
      "morphemeDetails": [
        { "id": "Verb", "surface": "oku" },
        { "id": "Fut_Informal", "surface": "yca", "informal": true, "canonicalId": "Fut" },
        { "id": "A1sg", "surface": "m" }
      ]
    }
  ]
}
```

---

## 5. Formal JSON Schema (Draft 2020-12)

Downstream services in Python (`jsonschema` / `pydantic`), TypeScript, Go, or Rust can validate sentence payloads directly against the following Draft 2020-12 schema:

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://github.com/ahmetaa/zemberek-nlp/schemas/morphology-sentence.schema.json",
  "title": "ZemberekSentenceAnalysis",
  "type": "object",
  "additionalProperties": false,
  "required": ["text", "tokens", "mwes"],
  "properties": {
    "sentId": { "type": "string" },
    "text": { "type": "string" },
    "tokens": {
      "type": "array",
      "items": { "$ref": "#/$defs/Token" }
    },
    "mwes": {
      "type": "array",
      "items": { "$ref": "#/$defs/MweSpan" }
    }
  },
  "$defs": {
    "MorphemeDetail": {
      "type": "object",
      "additionalProperties": false,
      "required": ["id", "surface"],
      "properties": {
        "id": { "type": "string" },
        "surface": { "type": "string" },
        "derivational": { "type": "boolean" },
        "informal": { "type": "boolean" },
        "canonicalId": { "type": "string" }
      }
    },
    "InflectionalGroup": {
      "type": "object",
      "additionalProperties": false,
      "required": ["pos", "derivation", "lemma", "surface", "morphemes"],
      "properties": {
        "pos": { "type": "string" },
        "derivation": { "type": ["string", "null"] },
        "lemma": { "type": "string" },
        "surface": { "type": "string" },
        "morphemes": {
          "type": "array",
          "items": { "type": "string" }
        },
        "morphemeDetails": {
          "type": "array",
          "items": { "$ref": "#/$defs/MorphemeDetail" }
        }
      }
    },
    "SingleAnalysis": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "lemma", "root", "stem", "ending", "lemmas",
        "pos", "dictPos", "secondaryPos", "mweType",
        "unknown", "runtime", "informal", "analysis"
      ],
      "properties": {
        "lemma": { "type": "string" },
        "root": { "type": "string" },
        "stem": { "type": "string" },
        "ending": { "type": "string" },
        "lemmas": { "type": "array", "items": { "type": "string" } },
        "pos": { "type": "string" },
        "dictPos": { "type": "string" },
        "secondaryPos": { "type": ["string", "null"] },
        "mweType": {
          "type": ["string", "null"],
          "enum": ["Compound", "Proper", "Fixed", "Redup", "MRedup", "LVC", "VID", null]
        },
        "unknown": { "type": "boolean" },
        "runtime": { "type": "boolean" },
        "informal": { "type": "boolean" },
        "analysis": { "type": "string" },
        "groups": {
          "type": "array",
          "items": { "$ref": "#/$defs/InflectionalGroup" }
        }
      }
    },
    "Token": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "index", "surface", "normalized", "start", "end",
        "lemma", "root", "stem", "ending", "lemmas",
        "pos", "dictPos", "secondaryPos", "mweType",
        "unknown", "runtime", "informal", "mweIds", "analysis"
      ],
      "properties": {
        "index": { "type": "integer", "minimum": 0 },
        "surface": { "type": "string" },
        "normalized": { "type": "string" },
        "start": { "type": "integer", "minimum": -1 },
        "end": { "type": "integer", "minimum": -1 },
        "lemma": { "type": "string" },
        "root": { "type": "string" },
        "stem": { "type": "string" },
        "ending": { "type": "string" },
        "lemmas": { "type": "array", "items": { "type": "string" } },
        "pos": { "type": "string" },
        "dictPos": { "type": "string" },
        "secondaryPos": { "type": ["string", "null"] },
        "mweType": {
          "type": ["string", "null"],
          "enum": ["Compound", "Proper", "Fixed", "Redup", "MRedup", "LVC", "VID", null]
        },
        "unknown": { "type": "boolean" },
        "runtime": { "type": "boolean" },
        "informal": { "type": "boolean" },
        "mweIds": { "type": "array", "items": { "type": "integer", "minimum": 1 } },
        "analysis": { "type": "string" },
        "groups": {
          "type": "array",
          "items": { "$ref": "#/$defs/InflectionalGroup" }
        },
        "alternatives": {
          "type": "array",
          "items": { "$ref": "#/$defs/SingleAnalysis" }
        }
      }
    },
    "MweSpan": {
      "type": "object",
      "additionalProperties": false,
      "required": ["id", "type", "lemma", "surface", "tokens", "head", "contiguous", "voice"],
      "properties": {
        "id": { "type": "integer", "minimum": 1 },
        "type": {
          "type": "string",
          "enum": ["Compound", "Proper", "Fixed", "Redup", "MRedup", "LVC", "VID"]
        },
        "lemma": { "type": "string" },
        "surface": { "type": "string" },
        "tokens": {
          "type": "array",
          "minItems": 1,
          "items": { "type": "integer", "minimum": 0 }
        },
        "head": { "type": "integer", "minimum": 0 },
        "contiguous": { "type": "boolean" },
        "voice": {
          "type": "array",
          "items": { "type": "string" }
        }
      }
    }
  }
}
```
