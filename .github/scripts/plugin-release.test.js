const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { setVersion, marketplace } = require('./plugin-release');

const MANIFEST = '{\n  "name": "corral",\n  "version": "0.6.2-SNAPSHOT",\n  "license": "MIT"\n}\n';
const PROGRAM = 'class CorralSetup {\n    static final String VERSION = "0.6.2-SNAPSHOT";\n    static final int X = 1;\n}\n';

function project(program = PROGRAM) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'plugin-release-'));
  fs.mkdirSync(path.join(root, 'plugins/corral/.claude-plugin'), { recursive: true });
  fs.mkdirSync(path.join(root, 'plugins/corral/skills/setup/scripts'), { recursive: true });
  fs.writeFileSync(path.join(root, 'plugins/corral/.claude-plugin/plugin.json'), MANIFEST);
  fs.writeFileSync(path.join(root, 'plugins/corral/skills/setup/scripts/CorralSetup.java'), program);
  return root;
}
const read = (root, rel) => fs.readFileSync(path.join(root, 'plugins/corral', rel), 'utf8');

test('setVersion rewrites plugin.json and the program constant', () => {
  const root = project();
  setVersion(root, '0.6.2');
  assert.equal(read(root, '.claude-plugin/plugin.json'), MANIFEST.replace('0.6.2-SNAPSHOT', '0.6.2'));
  assert.equal(read(root, 'skills/setup/scripts/CorralSetup.java'), PROGRAM.replace('0.6.2-SNAPSHOT', '0.6.2'));
});

test('setVersion accepts a snapshot', () => {
  const root = project();
  setVersion(root, '0.6.3-SNAPSHOT');
  assert.match(read(root, '.claude-plugin/plugin.json'), /"version": "0.6.3-SNAPSHOT"/);
  assert.match(read(root, 'skills/setup/scripts/CorralSetup.java'), /VERSION = "0.6.3-SNAPSHOT";/);
});

test('setVersion writes a version whose major has two digits', () => {
  const root = project();
  setVersion(root, '10.0.0');
  assert.match(read(root, '.claude-plugin/plugin.json'), /"version": "10.0.0"/);
  assert.match(read(root, 'skills/setup/scripts/CorralSetup.java'), /VERSION = "10.0.0";/);
});

test('setVersion throws when the program constant is missing', () => {
  const root = project('class CorralSetup {}\n');
  assert.throws(() => setVersion(root, '0.6.2'), /VERSION/);
});

test('setVersion rejects a malformed version', () => {
  const root = project();
  assert.throws(() => setVersion(root, '0.6'), /version/i);
  assert.throws(() => setVersion(root, 'v0.6.2'), /version/i);
});

test('marketplace pins the plugin tag of plugins/corral', () => {
  assert.deepEqual(marketplace('0.6.2'), {
    name: 'corral',
    owner: { name: 'MilczekT1', url: 'https://github.com/MilczekT1' },
    description: 'Agent tooling for Corral, ArchUnit rules that tell a coding agent how to fix what they flag.',
    plugins: [
      {
        name: 'corral',
        description: "Adopt Corral in a Maven or Gradle repository, turn a team's ideas into rules, upgrade it, reduce its frozen debt, rename a team's rules, and prove each.",
        source: {
          source: 'git-subdir',
          url: 'https://github.com/MilczekT1/Corral.git',
          path: 'plugins/corral',
          ref: 'plugin-v0.6.2',
        },
      },
    ],
  });
});

test('marketplace never points at a local path', () => {
  assert.ok(!JSON.stringify(marketplace('0.6.2')).includes('./plugins'));
});

test('marketplace rejects a snapshot', () => {
  assert.throws(() => marketplace('0.6.3-SNAPSHOT'), /version/i);
});
