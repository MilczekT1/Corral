Enforce a rule in this repository with the corral enforce skill.

The idea: `InventoryServiceImpl` is a bad class name, because `Impl` says nothing about what the class
does. No class name may end with `Impl`. It applies in every module, so write it as a shared rule in the
`architecture-rules` module and wire it for all of them. Use the id `acme.no-impl-suffix`. If you find no
Corral rule that covers it, propose the rule. I approve it myself, so end your turn when you need that
from me, with nothing in the repository changed.
