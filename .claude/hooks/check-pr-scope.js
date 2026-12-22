#!/usr/bin/env node
// Runs after `gh pr create` or a `gh pr edit` retitle. Reads the PR's title and files from GitHub and
// asks Claude to retitle when the scope does not match: a PR that changes `plugins/`, `plugin-tests/`
// or `.claude-plugin/` needs a scope (`plugin` unless another is named), and no other PR may use `plugin`.
const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');

const { parseTitle } = require(path.join(__dirname, '..', '..', '.github', 'scripts', 'pr-text'));
const { COMMAND_START } = require('./check-pr-title');

const PLUGIN_PATHS = ['plugins/', 'plugin-tests/', '.claude-plugin/'];
const PLUGIN_PATHS_TEXT = '`plugins/`, `plugin-tests/` or `.claude-plugin/`';
const PR_URL = /https:\/\/github\.com\/([\w.-]+\/[\w.-]+)\/pull\/(\d+)/g;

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
    return [`The PR changes files under ${PLUGIN_PATHS_TEXT}. Title plugin work \`type(plugin): Subject\`; if the plugin edit only follows a library change, name that change's scope instead, e.g. \`fix(sdk): Subject\`.`];
  }
  if (!pluginTouched && scope === 'plugin') {
    return [`The title says \`(plugin)\`, but the PR changes nothing under ${PLUGIN_PATHS_TEXT}. Drop the scope.`];
  }
  return [];
}

// Returns each PR URL the command printed when it opened or retitled a PR.
function prUrlsOf(command, output) {
  const joined = command.replace(/\\\r?\n/g, ' ');
  const create = new RegExp(COMMAND_START + String.raw`gh\s+pr\s+create\b`).test(joined);
  const retitle = new RegExp(COMMAND_START + String.raw`gh\s+pr\s+edit\b.*\s(?:--title|-t)\b`).test(joined);
  if (!create && !retitle) return [];
  return [...new Set([...output.matchAll(PR_URL)].map((m) => m[0]))];
}

function gh(...args) {
  return execFileSync('gh', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'], timeout: 15000 });
}

// Returns null when GitHub cannot answer or lists fewer files than the PR changes (it stops at 3000).
function prState(url) {
  const [, repo, number] = new RegExp(PR_URL.source).exec(url);
  try {
    const [title, changed] = JSON.parse(gh('api', `repos/${repo}/pulls/${number}`, '--jq', '[.title, .changed_files] | @json'));
    const listed = gh('api', '--paginate', `repos/${repo}/pulls/${number}/files`, '--jq', '.[] | [.filename, .previous_filename] | @json')
      .split('\n').filter(Boolean).map((line) => JSON.parse(line));
    if (listed.length < changed) return null;
    return { title, files: listed.flat().filter(Boolean) };
  } catch {
    return null;
  }
}

if (require.main === module) {
  const input = JSON.parse(fs.readFileSync(0, 'utf8'));
  const reasons = [];
  for (const url of prUrlsOf(input.tool_input?.command ?? '', JSON.stringify(input.tool_response ?? ''))) {
    const pr = prState(url);
    const problems = pr ? scopeProblems(pr.title, touchesPlugin(pr.files)) : [];
    if (problems.length) {
      reasons.push(`PR ${url} is titled "${pr.title}".\n- ${problems.join('\n- ')}\nRetitle it with \`gh pr edit ${url} --title "…"\`.`);
    }
  }
  if (reasons.length) {
    process.stdout.write(JSON.stringify({ decision: 'block', reason: `${reasons.join('\n\n')}\nThe release notes mark plugin PRs by this scope.` }));
  }
  process.exit(0);
}

module.exports = { touchesPlugin, scopeProblems, prUrlsOf };
