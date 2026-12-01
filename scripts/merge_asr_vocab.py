#!/usr/bin/env python3
"""Merge the ASR tokenizer's added_tokens.json into vocab.json.

The Gonthuka wav2vec2 CTC model has config.vocab_size = 84 output classes, but
its tokenizer splits tokens across two files:

  * vocab.json        -> ids 0-67  (Telugu letters, |, <pad>, <s>, </s>, <unk>)
  * added_tokens.json -> ids 68-82 (digits 0-9, '.' ',', Telugu marks ౄ ఁ ౖ)

TeluguAsrEngine builds its idToToken map from a single vocab.json asset and uses
`idToToken[id]?.let { ... }`, so any id >= 68 is silently dropped. That means
the app can never emit a digit or punctuation mark. Merging produces one
complete token->id map covering every decodable output class, with no Kotlin
change required.
"""
from __future__ import annotations

import json
import sys
from pathlib import Path


def main() -> None:
    if len(sys.argv) != 4:
        sys.exit("usage: merge_asr_vocab.py <vocab.json> <added_tokens.json> <output.json>")

    vocab_path, added_path, out_path = map(Path, sys.argv[1:4])
    vocab = json.loads(vocab_path.read_text(encoding="utf-8"))
    added = json.loads(added_path.read_text(encoding="utf-8")) if added_path.exists() else {}

    # Both files are token->id maps. Refuse to merge if they disagree on an id.
    conflicts = {tok: idx for tok, idx in added.items() if tok in vocab and vocab[tok] != idx}
    if conflicts:
        sys.exit(f"conflicting token ids between vocab.json and added_tokens.json: {conflicts}")

    merged = dict(vocab)
    merged.update(added)

    ids = list(merged.values())
    if len(ids) != len(set(ids)):
        sys.exit("merged vocabulary contains duplicate ids")

    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(merged, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(
        f"merged vocab: {len(vocab)} + {len(added)} -> {len(merged)} tokens, "
        f"id range {min(ids)}-{max(ids)}"
    )


if __name__ == "__main__":
    main()
