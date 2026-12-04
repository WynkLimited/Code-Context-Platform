# Hybrid retrieval decision (CCP-23)

| Item | Status |
| --- | --- |
| Lexical Zoekt | Enabled (core) |
| Local pgvector semantic_search | Enabled (core) |
| Hybrid fusion / reranker | **Deferred** |
| Config gate | `CODE_CONTEXT_HYBRID_RETRIEVAL_ENABLED` default `false` |
| Trigger | CCP-13 benchmark must show approved gain within latency/token budgets |
| Owner action | Record enable or continued deferral after benchmark review |

No fusion implementation ships while the gate is false.
