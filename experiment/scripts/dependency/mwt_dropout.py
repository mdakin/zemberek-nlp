"""
Dynamic MWT-unsplit training dropout for ZDEP Turkish dependency parser training.

Randomly collapses a fraction (default 15%) of eligible 2-token bound copula
(`AUX/Zero`, `AUX/Conv`) and relativizer (`PART/Attr`, `-ki`) Multi-Word Tokens
back into single unsplit tokens while strictly preserving single-root CoNLL-U
tree validity (contiguous 1..N IDs, remapped HEADs, no dangling dependents).

Intended to be invoked per epoch in `train_student.py` (or as a standalone
CoNLL-U preprocessing utility) so the student handles both split and unsplit
Turkish treebank conventions (`-iyordu`, `VERB-sa`, `-ken`, `-daki`).
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass, field
from pathlib import Path
import random
from typing import Dict, List, Optional, Sequence, Tuple

try:
    from model_zdep import ConlluSentenceRec, ConlluTokenRec, read_conllu, write_conllu
except ImportError:
    @dataclass
    class ConlluTokenRec:  # type: ignore[no-redef]
        id: int
        form: str
        lemma: str
        upos: str
        xpos: str
        feats: str
        head: int
        deprel: str
        deps: str = "_"
        misc: str = "_"

    @dataclass
    class ConlluSentenceRec:  # type: ignore[no-redef]
        sent_id: Optional[str]
        text: Optional[str]
        tokens: List[ConlluTokenRec]
        mwt_lines: Dict[int, str] = field(default_factory=dict)

    def read_conllu(path: str | Path) -> List[ConlluSentenceRec]:  # type: ignore[no-redef]
        sentences: List[ConlluSentenceRec] = []
        sent_id, text, tokens, mwt_lines = None, None, [], {}
        with open(path, "r", encoding="utf-8") as f:
            for raw in f:
                line = raw.strip()
                if not line:
                    if tokens:
                        sentences.append(ConlluSentenceRec(sent_id, text, tokens, mwt_lines))
                        sent_id, text, tokens, mwt_lines = None, None, [], {}
                    continue
                if line.startswith("#"):
                    if line.startswith("# sent_id ="):
                        sent_id = line[len("# sent_id =") :].strip()
                    elif line.startswith("# text ="):
                        text = line[len("# text =") :].strip()
                    continue
                cols = line.split("\t")
                if len(cols) != 10 or "." in cols[0]:
                    continue
                if "-" in cols[0]:
                    mwt_lines[int(cols[0].split("-")[0])] = line
                    continue
                tokens.append(
                    ConlluTokenRec(
                        id=int(cols[0]), form=cols[1], lemma=cols[2], upos=cols[3],
                        xpos=cols[4], feats=cols[5], head=-1 if cols[6] == "_" else int(cols[6]),
                        deprel=cols[7], deps=cols[8], misc=cols[9],
                    )
                )
        if tokens:
            sentences.append(ConlluSentenceRec(sent_id, text, tokens, mwt_lines))
        return sentences

    def write_conllu(path: str | Path, sentences: Sequence[ConlluSentenceRec]) -> None:  # type: ignore[no-redef]
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            for idx, sent in enumerate(sentences):
                if idx > 0:
                    f.write("\n")
                if sent.sent_id:
                    f.write(f"# sent_id = {sent.sent_id}\n")
                if sent.text:
                    f.write(f"# text = {sent.text}\n")
                for tok in sent.tokens:
                    if tok.id in sent.mwt_lines:
                        f.write(sent.mwt_lines[tok.id] + "\n")
                    h_str = "_" if tok.head < 0 else str(tok.head)
                    f.write(
                        f"{tok.id}\t{tok.form}\t{tok.lemma}\t{tok.upos}\t{tok.xpos}\t"
                        f"{tok.feats}\t{h_str}\t{tok.deprel}\t{tok.deps}\t{tok.misc}\n"
                    )


def _parse_mwt_span(mwt_line: str) -> Optional[Tuple[int, int, str, str]]:
    cols = mwt_line.split("\t")
    if len(cols) != 10 or "-" not in cols[0]:
        return None
    parts = cols[0].split("-", 1)
    try:
        start_id = int(parts[0])
        end_id = int(parts[1])
    except ValueError:
        return None
    return start_id, end_id, cols[1], cols[9]


def _is_dropout_eligible_enclitic(tok: ConlluTokenRec) -> bool:
    if tok.upos == "AUX":
        return tok.xpos in ("Zero", "Conv")
    return tok.upos == "PART" and tok.xpos == "Attr"


def _merge_feats(host_feats: str, enclitic: ConlluTokenRec) -> str:
    """Merges compatible enclitic features onto the unsplit host token."""
    if enclitic.upos == "PART":
        return host_feats
    feats: Dict[str, str] = {}
    if host_feats and host_feats != "_":
        for kv in host_feats.split("|"):
            if "=" in kv:
                k, v = kv.split("=", 1)
                feats[k] = v
    if enclitic.feats and enclitic.feats != "_":
        for kv in enclitic.feats.split("|"):
            if "=" not in kv:
                continue
            k, v = kv.split("=", 1)
            # Preserve host VerbForm/Voice/Polarity; carry over enclitic Tense/Evident/Mood/Person/Number
            if k in ("Tense", "Evident", "Mood", "Number", "Person"):
                if k == "Mood" and "Mood" in feats and v not in feats["Mood"]:
                    merged = "".join(sorted({feats["Mood"], v}))
                    feats["Mood"] = merged
                else:
                    feats[k] = v
            elif k == "VerbForm" and "VerbForm" not in feats:
                feats[k] = v
    if not feats:
        return "_"
    keys = sorted(
        feats.keys(),
        key=lambda s: (s.replace("[", "").replace("]", "").lower(), s.lower()),
    )
    return "|".join(f"{k}={feats[k]}" for k in keys)


def collapse_sentence_mwts(
    sent: ConlluSentenceRec,
    dropout_prob: float = 0.15,
    rng: Optional[random.Random] = None,
) -> ConlluSentenceRec:
    """Returns a copy of `sent` with eligible 2-token MWTs randomly collapsed."""
    if dropout_prob <= 0.0 or not sent.mwt_lines:
        return sent
    if rng is None:
        rng = random.Random()

    toks = sent.tokens
    n = len(toks)
    tok_by_id = {t.id: t for t in toks}
    child_count: Dict[int, int] = {}
    for t in toks:
        if t.head > 0:
            child_count[t.head] = child_count.get(t.head, 0) + 1

    # Identify eligible 2-token MWTs where t2 attaches to t1 with no external dependents.
    collapse_by_start: Dict[int, Tuple[int, int, str, str]] = {}
    for start_id, mwt_line in sent.mwt_lines.items():
        parsed = _parse_mwt_span(mwt_line)
        if parsed is None:
            continue
        s_id, e_id, mwt_form, mwt_misc = parsed
        if e_id != s_id + 1:
            continue
        t1 = tok_by_id.get(s_id)
        t2 = tok_by_id.get(e_id)
        if t1 is None or t2 is None:
            continue
        if (
            t2.head == t1.id
            and child_count.get(t2.id, 0) == 0
            and _is_dropout_eligible_enclitic(t2)
            and rng.random() < dropout_prob
        ):
            collapse_by_start[s_id] = parsed

    if not collapse_by_start:
        return sent

    # Build old_id -> new_id map (0 -> 0; collapsed enclitic maps to host's new_id).
    old_to_new: Dict[int, int] = {0: 0}
    next_id = 1
    for t in toks:
        if (t.id - 1) in collapse_by_start:
            old_to_new[t.id] = old_to_new[t.id - 1]
        else:
            old_to_new[t.id] = next_id
            next_id += 1

    new_tokens: List[ConlluTokenRec] = []
    idx = 0
    while idx < n:
        t = toks[idx]
        if t.id in collapse_by_start:
            _, _, mwt_form, mwt_misc = collapse_by_start[t.id]
            t2 = toks[idx + 1]
            new_id = old_to_new[t.id]
            new_head = old_to_new.get(t.head, t.head) if t.head >= 0 else t.head
            new_tokens.append(
                ConlluTokenRec(
                    id=new_id,
                    form=mwt_form,
                    lemma=t.lemma,
                    upos=t.upos,
                    xpos=t.xpos,
                    feats=_merge_feats(t.feats, t2),
                    head=new_head,
                    deprel=t.deprel,
                    deps="_",
                    misc=mwt_misc,
                )
            )
            idx += 2
        else:
            new_id = old_to_new[t.id]
            new_head = old_to_new.get(t.head, t.head) if t.head >= 0 else t.head
            new_tokens.append(
                ConlluTokenRec(
                    id=new_id,
                    form=t.form,
                    lemma=t.lemma,
                    upos=t.upos,
                    xpos=t.xpos,
                    feats=t.feats,
                    head=new_head,
                    deprel=t.deprel,
                    deps=t.deps,
                    misc=t.misc,
                )
            )
            idx += 1

    new_mwt_lines: Dict[int, str] = {}
    for start_id, mwt_line in sent.mwt_lines.items():
        if start_id in collapse_by_start:
            continue
        parsed = _parse_mwt_span(mwt_line)
        if parsed is None:
            continue
        s_id, e_id, mwt_form, mwt_misc = parsed
        ns = old_to_new[s_id]
        ne = old_to_new[e_id]
        new_mwt_lines[ns] = f"{ns}-{ne}\t{mwt_form}\t_\t_\t_\t_\t_\t_\t_\t{mwt_misc}"

    return ConlluSentenceRec(
        sent_id=sent.sent_id,
        text=sent.text,
        tokens=new_tokens,
        mwt_lines=new_mwt_lines,
    )


def apply_mwt_unsplit_dropout(
    sentences: Sequence[ConlluSentenceRec],
    dropout_prob: float = 0.15,
    rng: Optional[random.Random] = None,
) -> List[ConlluSentenceRec]:
    """Applies MWT-unsplit dropout across a sequence of sentences."""
    if dropout_prob <= 0.0:
        return list(sentences)
    if rng is None:
        rng = random.Random()
    return [collapse_sentence_mwts(s, dropout_prob, rng) for s in sentences]


def main() -> None:
    ap = argparse.ArgumentParser(description="Apply MWT-unsplit training dropout to a CoNLL-U file")
    ap.add_argument("--input", required=True, help="Input CoNLL-U path")
    ap.add_argument("--output", required=True, help="Output CoNLL-U path")
    ap.add_argument("--prob", type=float, default=0.15, help="Probability of collapsing eligible MWTs")
    ap.add_argument("--seed", type=int, default=42)
    args = ap.parse_args()

    sents = read_conllu(args.input)
    out = apply_mwt_unsplit_dropout(sents, dropout_prob=args.prob, rng=random.Random(args.seed))
    write_conllu(args.output, out)
    orig_toks = sum(len(s.tokens) for s in sents)
    new_toks = sum(len(s.tokens) for s in out)
    print(f"Collapsed {orig_toks - new_toks} MWTs across {len(sents)} sentences -> {args.output}")


if __name__ == "__main__":
    main()
