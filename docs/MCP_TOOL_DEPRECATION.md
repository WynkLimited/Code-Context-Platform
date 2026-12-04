# MCP legacy tool deprecation

Effective immediately, the five legacy MCP tool names are compatibility wrappers over the canonical tools. They share authorization, revision resolution and query services with their replacements.

| Legacy tool | Replacement | Removal target |
|---|---|---|
| `search_code` | `search` | 2027-03-31 |
| `read_file` | `read` | 2027-03-31 |
| `find_symbol` | `symbol` | 2027-03-31 |
| `get_neighbors` | `neighbors` | 2027-03-31 |
| `impact_analysis` | `impact` | 2027-03-31 |

Owner approval may adjust the removal date. New clients must use the canonical names.
