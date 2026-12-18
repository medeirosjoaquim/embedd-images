from __future__ import annotations

import numpy as np

from .store import Index


def search(index: Index, query: np.ndarray, top_k: int = 20, min_score: float = 0.0,
           exclude_key: str | None = None) -> list[tuple[str, float]]:
    """Cosine similarity search. `query` is an L2-normalised [dim] vector."""
    if len(index.keys) == 0:
        return []
    scores = index.vectors @ query.astype(np.float32)
    if exclude_key is not None:
        try:
            scores[index.keys.index(exclude_key)] = -np.inf
        except ValueError:
            pass
    k = min(top_k, len(scores))
    top = np.argpartition(-scores, k - 1)[:k]
    top = top[np.argsort(-scores[top])]
    return [(index.keys[i], float(scores[i])) for i in top if scores[i] >= min_score]
