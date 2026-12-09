---
description: Open a GitHub issue from a local rule proposal file, then delete the file
argument-hint: <rule id | path to a proposal file>
---

The proposal to promote: **$ARGUMENTS**

If that is empty, list the `corral.*.md` drafts in the project root, ask which one, and stop until
the user answers.

## 1 · Load and check the file

Resolve a bare id to `<id>.md` in the project root. Then:

- **Id still free.** Run `gh issue list --label "rule proposal" --state all --search "<id>"`. An
  issue with this id, open or closed, means stop and report it — ids are never reused.
- **Shape.** The file starts with `# <id>` and its sections run in the order `/propose-rule` step 5
  defines. The `## Example violation` block contains both `// must flag` and `// must ignore`.
- **Self-contained.** The body must not link to or name a local or gitignored file, another local
  draft, or any other rule id: its readers cannot see them. Fix by writing the substance out or
  cutting it.

Report any failure and stop. Do not edit the file without the user's yes.

## 2 · Open the issue

Invoking this command is the approval to open the issue: when every check passes, open it without
asking.


The title carries the id, so the body drops the `# <id>` heading and the local `**Reviewed**` row.
`gh` bypasses the issue form, so the label is passed explicitly. Write the body to the scratchpad,
not the repo:

```bash
sed '1{/^# /d;}' <file> | sed '1{/^$/d;}' | sed '/^| \*\*Reviewed\*\* |/d' > <scratchpad>/<id>.body.md
gh issue create \
  --title "Rule proposal: <id>" \
  --label "rule proposal" \
  --body-file <scratchpad>/<id>.body.md
```

## 3 · Delete the local file

The issue is the live record from then on, so delete the proposal file. Report the issue URL.
