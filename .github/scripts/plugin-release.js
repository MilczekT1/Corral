const fs = require('node:fs');
const path = require('node:path');

const RELEASE = /^\d+\.\d+\.\d+$/;
const ANY = /^\d+\.\d+\.\d+(-SNAPSHOT)?$/;

const MANIFEST = 'plugins/corral/.claude-plugin/plugin.json';
const PROGRAM = 'plugins/corral/skills/setup/scripts/CorralSetup.java';

function rewrite(file, pattern, replacement, what) {
  const text = fs.readFileSync(file, 'utf8');
  if (!pattern.test(text)) throw new Error(`${what} not found in ${file}`);
  fs.writeFileSync(file, text.replace(pattern, replacement));
}

function setVersion(root, version) {
  if (!ANY.test(version)) throw new Error(`Invalid version: ${version}`);
  const withVersion = (_, head, tail) => head + version + tail;
  rewrite(path.join(root, MANIFEST), /("version"\s*:\s*")[^"]*(")/, withVersion, '"version"');
  rewrite(path.join(root, PROGRAM), /^( {4}static final String VERSION = ")[^"]*(";)$/m, withVersion, 'VERSION constant');
}

function marketplace(releaseVersion) {
  if (!RELEASE.test(releaseVersion)) throw new Error(`Invalid release version: ${releaseVersion}`);
  return {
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
          ref: `plugin-v${releaseVersion}`,
        },
      },
    ],
  };
}

function writeMarketplace(root, releaseVersion) {
  const file = path.join(root, '.claude-plugin/marketplace.json');
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, `${JSON.stringify(marketplace(releaseVersion), null, 2)}\n`);
}

if (require.main === module) {
  const [command, version] = process.argv.slice(2);
  const root = process.cwd();
  if (command === 'set-version') setVersion(root, version);
  else if (command === 'write-marketplace') writeMarketplace(root, version);
  else {
    console.error('usage: plugin-release.js set-version <version> | write-marketplace <release>');
    process.exit(2);
  }
}

module.exports = { setVersion, marketplace, writeMarketplace };
