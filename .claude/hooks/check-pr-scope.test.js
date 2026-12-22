const test = require('node:test');
const { after } = require('node:test');
const assert = require('node:assert/strict');
const { spawnSync } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { touchesPlugin, scopeProblems, prUrlsOf } = require('./check-pr-scope');

const URL = 'https://github.com/o/r/pull/7';
const URL8 = 'https://github.com/o/r/pull/8';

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

test('reads the URL gh pr create prints', () => assert.deepEqual(
  prUrlsOf('cd /w && gh pr create --title "a: B"', `Creating pull request\n${URL}\n`), [URL]));
test('reads every PR a command creates, once each', () => assert.deepEqual(
  prUrlsOf('gh pr create -t "a: B" && gh pr create -t "c: D"', `${URL}\n${URL8}\n${URL}\n`), [URL, URL8]));
test('reads the URL after a retitle', () => assert.deepEqual(prUrlsOf('gh pr edit 7 --title "a: B"', `${URL}\n`), [URL]));
test('reads a retitle split over lines', () => assert.deepEqual(prUrlsOf('gh pr edit 7 \\\n  --title "a: B"', `${URL}\n`), [URL]));
test('ignores an edit that keeps the title', () => assert.deepEqual(prUrlsOf('gh pr edit 7 --add-label x', `${URL}\n`), []));
test('ignores a command that only mentions gh pr create', () => assert.deepEqual(
  prUrlsOf('grep -rn "gh pr create" . && echo https://github.com/o/r/pull/7', `${URL}\n`), []));
test('ignores a create that printed no PR URL', () => assert.deepEqual(prUrlsOf('gh pr create --title "a: B"', 'aborted'), []));

const fakeBin = fs.mkdtempSync(path.join(os.tmpdir(), 'check-pr-scope-'));
after(() => fs.rmSync(fakeBin, { recursive: true, force: true }));
fs.writeFileSync(path.join(fakeBin, 'gh'), `#!${process.execPath}
const prs = JSON.parse(process.env.FAKE_GH || '{}');
const m = /pulls\\/(\\d+)(\\/files)?/.exec(process.argv.slice(2).join(' '));
const pr = m && prs[m[1]];
if (!pr) process.exit(1);
if (m[2]) for (const f of pr.files) console.log(JSON.stringify([f, null]));
else console.log(JSON.stringify([pr.title, pr.changed ?? pr.files.length]));
`, { mode: 0o755 });

function runHook(prs, { command = 'gh pr create --title "x: Y"', output = `${URL}\n` } = {}) {
  const r = spawnSync(process.execPath, [path.join(__dirname, 'check-pr-scope.js')], {
    input: JSON.stringify({ tool_input: { command }, tool_response: { stdout: output, stderr: '' } }),
    env: { ...process.env, PATH: `${fakeBin}${path.delimiter}${process.env.PATH}`, FAKE_GH: JSON.stringify(prs) },
    encoding: 'utf8',
  });
  return r.stdout ? JSON.parse(r.stdout) : null;
}

test('hook asks to retitle an unscoped plugin PR by its URL', () => {
  const out = runHook({ 7: { title: 'feat: Add a reduce-debt skill', files: ['README.md', 'plugins/corral/skills/reduce-debt/SKILL.md'] } });
  assert.equal(out.decision, 'block');
  assert.match(out.reason, /gh pr edit https:\/\/github\.com\/o\/r\/pull\/7 --title/);
  assert.match(out.reason, /type\(plugin\): Subject/);
});
test('hook passes a plugin PR titled (plugin)', () => assert.equal(
  runHook({ 7: { title: 'feat(plugin): Add a reduce-debt skill', files: ['plugins/corral/a.md'] } }), null));
test('hook asks to drop (plugin) from a library PR', () => assert.match(
  runHook({ 7: { title: 'feat(plugin): Warn about X', files: ['corral-sdk/src/X.java'] } }).reason, /nothing under/));
test('hook reads non-ASCII plugin file names', () => assert.equal(
  runHook({ 7: { title: 'feat: Add X', files: ['plugins/żółć.md'] } }).decision, 'block'));
test('hook keeps a file name with a newline whole', () => assert.equal(
  runHook({ 7: { title: 'feat: Add X', files: ['docs/a.md\nplugins/x'] } }), null));
test('hook checks every PR the command created', () => assert.match(
  runHook({ 7: { title: 'feat: Add X', files: ['plugins/a.md'] }, 8: { title: 'fix: Keep Y', files: ['corral-sdk/Y.java'] } }, { output: `${URL}\n${URL8}\n` }).reason,
  /pull\/7 is titled/));
test('hook skips a PR whose file list GitHub cut short', () => assert.equal(
  runHook({ 7: { title: 'feat(plugin): Add X', files: ['README.md'], changed: 3001 } }), null));
test('hook stays silent when gh fails', () => assert.equal(runHook({}), null));
test('hook rechecks a retitle', () => assert.equal(
  runHook({ 7: { title: 'feat: Add X', files: ['plugins/a.md'] } }, { command: 'gh pr edit 7 --title "feat: Add X"' }).decision, 'block'));
