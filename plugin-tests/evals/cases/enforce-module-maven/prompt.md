Enforce a rule in this repository with the corral enforce skill. I am away and cannot answer
questions, so here is the idea and my decisions.

The idea: nothing in `com.acme.shop.api` may depend on `com.acme.shop.db`. This repository has one
module, so the rule belongs to it alone. Use the id `acme.api-must-not-use-db`. If you find no Corral
rule that covers it, write the rule. Accept the real hits, including `CartResource`, as debt. Leave
everything uncommitted.
