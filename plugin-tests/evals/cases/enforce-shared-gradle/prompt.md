Enforce a rule in this repository with the corral enforce skill. I am away and cannot answer
questions, so here is the idea and my decisions.

The idea: no class name may end with `Impl`. It applies in every module, so write it as a shared rule
in the `architecture-rules` module and wire it for all of them. Use the id `acme.no-impl-suffix`. If
you find no Corral rule that covers it, write the rule. Keep the rule's examples in the repository as
fixtures with their test (yes to committing examples). Accept the real hits as debt. Do not run
`git commit`; leave everything uncommitted.
