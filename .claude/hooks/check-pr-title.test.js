const test = require('node:test');
const { after } = require('node:test');
const { execFileSync, spawnSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const os = require('node:os');
const { titleProblems, titleOf, baseOf, headRefOf, workDir, touchesPlugin, scopeProblems, changedFiles } = require('./check-pr-title');

test('accepts a specific imperative title', () => assert.deepEqual(
  titleProblems('fix!: Print a source location on every violation line'), []));
test('rejects a non-conventional title', () => assert.equal(titleProblems('Feat/central arch rules').length, 1));
test('rejects a vague subject', () => assert.match(titleProblems('fix: Fix bug').join(), /Too vague/));
test('rejects a past-tense verb', () => assert.match(titleProblems('feat: Added the Spring group').join(), /imperative/));
test('accepts an imperative verb ending in -ed', () => assert.deepEqual(titleProblems('test: Seed the JUnit 4 freeze store'), []));
test('rejects a process subject', () => assert.match(titleProblems('chore: Address review comments on the README').join(), /outcome/));
test('rejects a subject over 72 characters', () => assert.match(titleProblems(`feat: Add ${'x'.repeat(70)}`).join(), /characters/));
test('rejects the squash suffix', () => assert.match(titleProblems('docs: Document freezing (#12)').join(), /\(#N\)/));

test('reads a double-quoted title', () => assert.equal(
  titleOf('gh pr create --title "feat: Add X" --body "y"'), 'feat: Add X'));
test('reads a single-quoted -t title', () => assert.equal(titleOf("gh pr create -t 'fix: Y'"), 'fix: Y'));
test('reads a title after a cd', () => assert.equal(titleOf('cd repo && gh pr create --title "a: b"'), 'a: b'));
test('reads a title after an env assignment', () => assert.equal(titleOf('GH_HOST=x gh pr create --title "a: b"'), 'a: b'));
test('cannot read a title built from a variable', () => assert.equal(titleOf('gh pr create --title "$T"'), null));
test('cannot read a --fill title', () => assert.equal(titleOf('gh pr create --fill'), null));
test('ignores a retitle', () => assert.equal(titleOf('gh pr edit 5 --title "fix: Fix bug"'), undefined));
test('ignores gh pr create inside a grep', () => assert.equal(titleOf('grep -rn "gh pr create --title" .'), undefined));
test('ignores gh pr create inside a commit message', () => assert.equal(
  titleOf('git commit -m "docs: Explain gh pr create --title usage"'), undefined));

test('base defaults to main', () => assert.equal(baseOf('gh pr create --title "a: B"'), 'main'));
test('reads --base', () => assert.equal(baseOf('gh pr create --base release/x --title "a: B"'), 'release/x'));
test('reads --base=', () => assert.equal(baseOf('gh pr create --base=dev -t "a: B"'), 'dev'));
test('reads -B', () => assert.equal(baseOf("gh pr create -B 'dev' -t 'a: B'"), 'dev'));
test('cannot read a base from a variable', () => assert.equal(baseOf('gh pr create --base "$B" -t "a: B"'), null));

test('plugin prefixes count', () => assert.ok(
  touchesPlugin(['README.md', 'plugin-tests/evals/x.json']) && touchesPlugin(['plugins/corral/a.md']) && touchesPlugin(['.claude-plugin/marketplace.json'])));
test('a path only containing the word does not count', () => assert.ok(
  !touchesPlugin(['docs/plugins/x.md', 'pluginsfoo/x', 'corral-sdk/src/Plugin.java'])));

test('plugin files without a scope are blocked', () => assert.match(scopeProblems('feat: Add X', true).join(), /\(plugin\)/));
test('plugin files with (plugin) pass', () => assert.deepEqual(scopeProblems('feat(plugin): Add X', true), []));
test('breaking plugin title passes', () => assert.deepEqual(scopeProblems('feat(plugin)!: Drop X', true), []));
test('plugin files with another scope pass', () => assert.deepEqual(scopeProblems('fix(sdk): Keep X', true), []));
test('(plugin) without plugin files is blocked', () => assert.match(scopeProblems('feat(plugin): Add X', false).join(), /nothing under/));
test('no plugin files, no scope passes', () => assert.deepEqual(scopeProblems('feat: Add X', false), []));
test('a capitalised plugin scope is blocked either way', () => {
  assert.match(scopeProblems('feat(Plugin): Add X', true).join(), /lowercase/);
  assert.match(scopeProblems('feat(PLUGIN): Add X', false).join(), /lowercase/);
});
test('an unparsable title adds no scope problem', () => assert.deepEqual(scopeProblems('Add X', true), []));

test('changedFiles outside a git repo is null', () => assert.equal(changedFiles(os.tmpdir(), 'main', 'HEAD'), null));

test('a plural plugin scope is blocked', () => assert.match(scopeProblems('feat(plugins): Add X', true).join(), /exactly as `\(plugin\)`/));

test('head defaults to HEAD', () => assert.equal(headRefOf('gh pr create -t "a: B"'), 'HEAD'));
test('reads --head as its pushed branch', () => assert.equal(headRefOf('gh pr create --head feat/x -t "a: B"'), 'origin/feat/x'));
test('reads -H', () => assert.equal(headRefOf("gh pr create -H 'feat/x' -t 'a: B'"), 'origin/feat/x'));
test('cannot read a fork head', () => assert.equal(headRefOf('gh pr create --head me:feat/x -t "a: B"'), null));
test('cannot read a head from a variable', () => assert.equal(headRefOf('gh pr create --head "$H" -t "a: B"'), null));

test('work dir is the cwd without a cd', () => assert.equal(workDir('gh pr create -t "a: B"', '/r'), '/r'));
test('work dir follows an absolute cd', () => assert.equal(workDir('cd /w && gh pr create -t "a: B"', '/r'), '/w'));
test('work dir follows relative cds in order', () => assert.equal(workDir('cd a && pushd "b c" && gh pr create -t "a: B"', '/r'), '/r/a/b c'));
test('cannot read a cd to a variable, home or back', () => {
  assert.equal(workDir('cd "$D" && gh pr create -t "a: B"', '/r'), null);
  assert.equal(workDir('cd ~/w && gh pr create -t "a: B"', '/r'), null);
  assert.equal(workDir('cd - && gh pr create -t "a: B"', '/r'), null);
  assert.equal(workDir('cd && gh pr create -t "a: B"', '/r'), null);
});

const fixture = fs.mkdtempSync(path.join(os.tmpdir(), 'check-pr-title-'));
after(() => fs.rmSync(fixture, { recursive: true, force: true }));
const pluginBranch = path.join(fixture, 'plugin-branch');
const mainCheckout = path.join(fixture, 'main');
const git = (cwd, ...args) => execFileSync('git', ['-c', 'user.name=t', '-c', 'user.email=t@t', '-c', 'commit.gpgsign=false', ...args], { cwd, stdio: 'ignore' });
fs.mkdirSync(path.join(pluginBranch, 'plugins'), { recursive: true });
git(pluginBranch, 'init', '-q', '-b', 'main');
git(pluginBranch, 'commit', '-q', '--no-verify', '--allow-empty', '-m', 'init');
git(pluginBranch, 'update-ref', 'refs/remotes/origin/main', 'HEAD');
git(pluginBranch, 'checkout', '-q', '-b', 'feat/x');
fs.writeFileSync(path.join(pluginBranch, 'plugins', 'skill.md'), 'x');
git(pluginBranch, 'add', '.');
git(pluginBranch, 'commit', '-q', '--no-verify', '-m', 'plugin');
git(pluginBranch, 'update-ref', 'refs/remotes/origin/feat/x', 'HEAD');
git(pluginBranch, 'worktree', 'add', '-q', mainCheckout, 'main');

function runHook(cwd, command) {
  const r = spawnSync(process.execPath, [path.join(__dirname, 'check-pr-title.js')], { input: JSON.stringify({ cwd, tool_input: { command } }), encoding: 'utf8' });
  return r.stdout;
}

test('changedFiles lists the branch changes', () => assert.deepEqual(changedFiles(pluginBranch, 'main', 'HEAD'), ['plugins/skill.md']));
test('hook asks for the plugin scope on a plugin branch', () => assert.match(
  runHook(pluginBranch, 'gh pr create --title "feat: Add a reduce-debt skill"'), /type\(plugin\): Subject/));
test('hook rejects the plugin scope on a branch without plugin files', () => assert.match(
  runHook(mainCheckout, 'gh pr create --title "feat(plugin): Add a reduce-debt skill"'), /nothing under/));
test('hook checks the branch a cd moves to', () => assert.equal(
  runHook(mainCheckout, `cd ${pluginBranch} && gh pr create --title "feat(plugin): Add a reduce-debt skill"`), ''));
test('hook checks the --head branch', () => assert.equal(
  runHook(mainCheckout, 'gh pr create --head feat/x --title "feat(plugin): Add a reduce-debt skill"'), ''));
test('hook skips the scope check when the head cannot be read', () => assert.equal(
  runHook(mainCheckout, 'gh pr create --head "$H" --title "feat(plugin): Add a reduce-debt skill"'), ''));
