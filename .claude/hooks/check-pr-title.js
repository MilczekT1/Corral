#!/usr/bin/env node
// Blocks `gh pr create` when the title is not a Conventional Commit or would read badly as a
// release-notes line. The notes print only the subject, without the type, so the
// subject alone must say what was delivered or fixed. When the branch changes `plugins/`,
// `plugin-tests/` or `.claude-plugin/` it also asks for a scope (`plugin` unless another is named), and
// it rejects `plugin` on a branch that changes none of them.
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');

const { parseTitle } = require(path.join(__dirname, '..', '..', '.github', 'scripts', 'pr-text'));

const MAX_SUBJECT = 72;

const PLUGIN_PATHS = ['plugins/', 'plugin-tests/', '.claude-plugin/'];
const PLUGIN_PATHS_TEXT = '`plugins/`, `plugin-tests/` or `.claude-plugin/`';

const SECTION = {
  feat: 'New Features',
  fix: 'Bug Fixes',
  docs: 'Documentation',
};

// Words that, on their own after the verb, leave a reader not knowing what changed.
const GENERIC = new Set([
  'a', 'an', 'the', 'some', 'few', 'more', 'minor', 'small', 'various', 'several', 'other', 'misc',
  'and', 'or', 'of', 'for', 'to', 'in', 'on', 'with', 'after', 'from', 'it', 'its', 'this', 'that',
  'bug', 'bugs', 'issue', 'issues', 'problem', 'problems', 'error', 'errors', 'thing', 'things',
  'code', 'change', 'changes', 'stuff', 'test', 'tests', 'doc', 'docs', 'documentation', 'typo',
  'typos', 'cleanup', 'clean-up', 'build', 'ci', 'dependencies', 'deps', 'version', 'versions',
  'review', 'comments', 'feedback', 'pr', 'logic', 'implementation', 'refactoring', 'formatting',
]);

const PROCESS = /\b(wip|fixup!?|squash!?|tmp|misc|miscellaneous|tweaks?|follow-?up|as discussed|per review|review (comments|feedback|remarks)|pr (comments|feedback))\b/i;

// First words that end like non-imperative forms but are imperative verbs.
const IMPERATIVE_EXCEPTIONS = new Set(['bring', 'ping', 'string', 'embed', 'feed', 'need', 'seed', 'speed', 'shed']);

function nonImperative(word) {
  const w = word.toLowerCase();
  if (IMPERATIVE_EXCEPTIONS.has(w)) return false;
  return /ing$/.test(w) || /ed$/.test(w) || (/s$/.test(w) && !/(ss|us|is|as)$/.test(w));
}

function titleProblems(title) {
  const parsed = parseTitle(title);
  if (!parsed) {
    return ['Not a Conventional Commit. Use `type(scope)!: Subject` with type one of feat, fix, docs, build, ci, test, chore, refactor, perf, style, revert.'];
  }
  const { subject } = parsed;
  const words = subject.split(/\s+/);
  const problems = [];
  if (!/^[A-Z]/.test(subject)) problems.push('Capitalise the subject: "' + subject[0].toUpperCase() + subject.slice(1) + '".');
  if (/[.!?]$/.test(subject)) problems.push('Drop the trailing punctuation.');
  if (/\(#\d+\)\s*$/.test(subject)) problems.push('Drop the "(#N)": the squash merge appends it.');
  if (subject.length > MAX_SUBJECT) {
    problems.push(`Subject is ${subject.length} characters; keep it to ${MAX_SUBJECT} so it scans in a list. Name the main outcome; secondary changes go in the description.`);
  }
  if (nonImperative(words[0])) {
    problems.push(`Start with an imperative verb ("Add", "Fix", "Print"), not "${words[0]}".`);
  }
  if (PROCESS.test(subject)) {
    problems.push('Describe the outcome, not the process (review feedback, follow-up, WIP, tweaks).');
  }
  const specific = words.slice(1).map((w) => w.toLowerCase().replace(/[^\p{L}\p{N}.#@`_-]/gu, '')).filter((w) => w && !GENERIC.has(w));
  if (specific.length === 0) {
    problems.push('Too vague: after the verb, name what changed for a consumer — the rule, the behaviour, the symptom fixed.');
  }
  return problems;
}

function touchesPlugin(files) {
  return files.some((f) => PLUGIN_PATHS.some((prefix) => f.startsWith(prefix)));
}

function scopeProblems(title, pluginTouched) {
  const parsed = parseTitle(title);
  if (!parsed) return [];
  const { scope } = parsed;
  if (scope !== 'plugin' && /^plugins?$/i.test(scope?.trim() ?? '')) {
    return ['Write the scope exactly as `(plugin)`, singular and lowercase, or the release notes will not mark it as plugin work.'];
  }
  if (pluginTouched && scope === null) {
    return [`The branch changes files under ${PLUGIN_PATHS_TEXT}. Title plugin work \`type(plugin): Subject\`; if the plugin edit only follows a library change, name that change's scope instead, e.g. \`fix(sdk): Subject\`.`];
  }
  if (!pluginTouched && scope === 'plugin') {
    return [`The title says \`(plugin)\`, but nothing under ${PLUGIN_PATHS_TEXT} changed on this branch. Drop the scope.`];
  }
  return [];
}

function changedFiles(cwd, base, head) {
  try {
    const out = execFileSync('git', ['diff', '--name-only', '--no-renames', `origin/${base}...${head}`], {
      cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'],
    });
    return out.split('\n').filter(Boolean);
  } catch {
    return null;
  }
}

function unquote(token) {
  if (token.startsWith("'")) return token.slice(1, -1);
  if (token.startsWith('"')) {
    const inner = token.slice(1, -1);
    if (/(^|[^\\])[$`]/.test(inner)) return null;
    return inner.replace(/\\(["\\$`])/g, '$1');
  }
  if (/[$`]/.test(token)) return null;
  return token.replace(/\\(.)/g, '$1');
}

const TOKEN = String.raw`("(?:[^"\\]|\\.)*"|'[^']*'|[^\s;&|]+)`;

// The `if` filter in settings.json is best-effort: Claude Code still runs the hook when it cannot tell
// which commands a Bash input runs. Only `gh` in command position counts, so a grep, echo or commit
// message mentioning `gh pr create` is not mistaken for one.
const COMMAND_START = String.raw`(?:^|[;&|(\n]|\b(?:then|do|else)\s)\s*(?:\w+=\S*\s+)*`;

function createStart(command) {
  return new RegExp(COMMAND_START + String.raw`gh\s+pr\s+create\b`).exec(command)?.index ?? -1;
}

function createArgs(command) {
  const start = createStart(command);
  return start < 0 ? undefined : command.slice(start);
}

function flagToken(args, long, short) {
  const m = new RegExp(String.raw`\s--${long}(?:=|\s+)` + TOKEN).exec(args) ?? new RegExp(String.raw`\s-${short}\s+` + TOKEN).exec(args);
  return m ? m[1] : null;
}

// Returns undefined when the command opens no PR, null when it does but the title cannot be read
// literally, and the title otherwise.
function titleOf(command) {
  const args = createArgs(command);
  if (args === undefined) return undefined;
  const token = flagToken(args, 'title', 't');
  return token === null ? null : unquote(token);
}

// Returns null when the command opens no PR or the base cannot be read literally.
function baseOf(command) {
  const args = createArgs(command);
  if (args === undefined) return null;
  const token = flagToken(args, 'base', 'B');
  return token === null ? 'main' : unquote(token);
}

// `gh` does not push a --head branch, so the PR holds its pushed state, not the local branch.
// Returns null when the command opens no PR or the head cannot be read literally or names a fork.
function headRefOf(command) {
  const args = createArgs(command);
  if (args === undefined) return null;
  const token = flagToken(args, 'head', 'H');
  if (token === null) return 'HEAD';
  const head = unquote(token);
  return head === null || head.includes(':') ? null : `origin/${head}`;
}

const CD = new RegExp(COMMAND_START + String.raw`(?:cd|pushd)(?:[ \t]+` + TOKEN + String.raw`)?(?=[ \t]*(?:$|[;&|)\n]))`, 'g');

// Follows each `cd`/`pushd` before `gh pr create`. Returns null when one cannot be read literally.
function workDir(command, cwd) {
  const start = createStart(command);
  let dir = cwd;
  for (const m of command.slice(0, Math.max(start, 0)).matchAll(CD)) {
    const target = m[1] === undefined ? null : unquote(m[1]);
    if (target === null || target === '-' || target.startsWith('~')) return null;
    dir = path.resolve(dir, target);
  }
  return dir;
}

function deny(reason) {
  process.stdout.write(JSON.stringify({
    hookSpecificOutput: { hookEventName: 'PreToolUse', permissionDecision: 'deny', permissionDecisionReason: reason },
  }));
}

if (require.main === module) {
  const input = JSON.parse(fs.readFileSync(0, 'utf8'));
  const command = input.tool_input?.command ?? '';
  const title = titleOf(command);
  if (title === undefined) process.exit(0);
  if (title === null) {
    deny('Blocked: pass the PR title literally with --title "type: Subject" (no --fill, --web or shell expansion) so it can be checked before the PR opens.');
    process.exit(0);
  }
  const problems = titleProblems(title);
  const parsed = parseTitle(title);
  if (parsed) {
    const base = baseOf(command);
    const head = headRefOf(command);
    const dir = workDir(command, input.cwd ?? process.cwd());
    const files = base === null || head === null || dir === null ? null : changedFiles(dir, base, head);
    if (files !== null) problems.push(...scopeProblems(title, touchesPlugin(files)));
  }
  if (problems.length) {
    const label = parsed?.scope === 'plugin' ? `Plugin: ${parsed.subject}` : parsed?.subject;
    const shown = parsed
      ? `\nIn the release notes it would read: "- ${label} #N" under ${parsed.breaking ? 'Breaking Changes (as a heading)' : SECTION[parsed.type] ?? 'Internal'}.`
      : '';
    deny(`Blocked: PR title "${title}" would not read well in the release notes.\n- ${problems.join('\n- ')}${shown}\nThe subject alone must tell a reader skimming a long list what this PR delivered or fixed.`);
  }
  process.exit(0);
}

module.exports = { titleProblems, titleOf, baseOf, headRefOf, workDir, touchesPlugin, scopeProblems, changedFiles };
