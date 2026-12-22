const test = require('node:test');
const { after } = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { touchesPlugin, scopeProblems, prUrlOf } = require('./check-pr-scope');

const URL = 'https://github.com/o/r/pull/7';

test('plugin prefixes count', () => assert.ok(
  touchesPlugin(['README.md', 'plugin-tests/evals/x.json']) && touchesPlugin(['plugins/corral/a.md']) && touchesPlugin(['.claude-plugin/marketplace.json'])));
test('a path only containing the word does not count', () => assert.ok(
  !touchesPlugin(['docs/plugins/x.md', 'pluginsfoo/x', 'corral-sdk/src/Plugin.java'])));

test('plugin files without a scope are flagged', () => assert.match(scopeProblems('feat: Add X', true).join(), /\(plugin\)/));
test('plugin files with (plugin) pass', () => assert.deepEqual(scopeProblems('feat(plugin): Add X', true), []));
test('breaking plugin title passes', () => assert.deepEqual(scopeProblems('feat(plugin)!: Drop X', true), []));
test('plugin files with another scope pass', () => assert.deepEqual(scopeProblems('fix(sdk): Keep X', true), []));
test('(plugin) without plugin files is flagged', () => assert.match(scopeProblems('feat(plugin): Add X', false).join(), /nothing under/));
test('no plugin files, no scope passes', () => assert.deepEqual(scopeProblems('feat: Add X', false), []));
test('a capitalised plugin scope is flagged either way', () => {
  assert.match(scopeProblems('feat(Plugin): Add X', true).join(), /lowercase/);
  assert.match(scopeProblems('feat(PLUGIN): Add X', false).join(), /lowercase/);
});
test('a plural plugin scope is flagged', () => assert.match(scopeProblems('feat(plugins): Add X', true).join(), /exactly as `\(plugin\)`/));
test('an unparsable title adds no scope problem', () => assert.deepEqual(scopeProblems('Add X', true), []));

test('reads the URL gh pr create prints', () => assert.equal(
  prUrlOf('cd /w && gh pr create --title "a: B"', `Creating pull request\n${URL}\n`), URL));
test('reads the URL after a retitle', () => assert.equal(prUrlOf('gh pr edit 7 --title "a: B"', `${URL}\n`), URL));
test('ignores an edit that keeps the title', () => assert.equal(prUrlOf('gh pr edit 7 --add-label x', `${URL}\n`), null));
test('ignores a command that only mentions gh pr create', () => assert.equal(
  prUrlOf('grep -rn "gh pr create" . && echo https://github.com/o/r/pull/7', `${URL}\n`), null));
test('ignores a create that printed no PR URL', () => assert.equal(prUrlOf('gh pr create --title "a: B"', 'aborted'), null));

const fakeBin = fs.mkdtempSync(path.join(os.tmpdir(), 'check-pr-scope-'));
after(() => fs.rmSync(fakeBin, { recursive: true, force: true }));
fs.writeFileSync(path.join(fakeBin, 'gh'), `#!/bin/sh
[ -n "$FAKE_GH_FAIL" ] && exit 1
case "$*" in
  *pulls/7/files*) printf '%s\\n' $FAKE_GH_FILES ;;
  *pulls/7*) printf '%s\\n' "$FAKE_GH_TITLE" ;;
  *) exit 1 ;;
esac
`, { mode: 0o755 });

function runHook({ title, files, fail = false, command = 'gh pr create --title "x: Y"' }) {
  const r = spawnSync(process.execPath, [path.join(__dirname, 'check-pr-scope.js')], {
    input: JSON.stringify({ tool_input: { command }, tool_response: { stdout: `${URL}\n`, stderr: '' } }),
    env: { ...process.env, PATH: `${fakeBin}${path.delimiter}${process.env.PATH}`, FAKE_GH_TITLE: title, FAKE_GH_FILES: files.join(' '), FAKE_GH_FAIL: fail ? '1' : '' },
    encoding: 'utf8',
  });
  return r.stdout ? JSON.parse(r.stdout) : null;
}

test('hook asks to retitle an unscoped plugin PR', () => {
  const out = runHook({ title: 'feat: Add a reduce-debt skill', files: ['README.md', 'plugins/corral/skills/reduce-debt/SKILL.md'] });
  assert.equal(out.decision, 'block');
  assert.match(out.reason, /gh pr edit 7 --title/);
  assert.match(out.reason, /type\(plugin\): Subject/);
});
test('hook passes a plugin PR titled (plugin)', () => assert.equal(
  runHook({ title: 'feat(plugin): Add a reduce-debt skill', files: ['plugins/corral/a.md'] }), null));
test('hook asks to drop (plugin) from a library PR', () => assert.match(
  runHook({ title: 'feat(plugin): Warn about X', files: ['corral-sdk/src/X.java'] }).reason, /nothing under/));
test('hook reads non-ASCII plugin file names', () => assert.equal(
  runHook({ title: 'feat: Add X', files: ['plugins/żółć.md'] }).decision, 'block'));
test('hook stays silent when gh fails', () => assert.equal(
  runHook({ title: 'feat: Add X', files: ['plugins/a.md'], fail: true }), null));
test('hook rechecks a retitle', () => assert.equal(
  runHook({ title: 'feat: Add X', files: ['plugins/a.md'], command: 'gh pr edit 7 --title "feat: Add X"' }).decision, 'block'));
