'use strict';

/**
 * Compiles and executes scripts/VerifyBundledSqliteDriver.java against the pinned
 * androidx.sqlite:sqlite-bundled-jvm:2.7.1 native C SQLite binary (SQLite 3.50.1,
 * THREADSAFE=2, ENABLE_FTS5, ENABLE_STAT4) using the local JDK.
 */

const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

const REPO_ROOT = path.resolve(__dirname, '..');
const SCHEMA_MD = path.join(REPO_ROOT, 'docs', 'database-schema.md');
const JAVA_SRC = path.join(__dirname, 'VerifyBundledSqliteDriver.java');

const ARTIFACTS = [
  {
    name: 'sqlite-bundled-jvm-2.7.1.jar',
    url: 'https://dl.google.com/dl/android/maven2/androidx/sqlite/sqlite-bundled-jvm/2.7.1/sqlite-bundled-jvm-2.7.1.jar',
  },
  {
    name: 'sqlite-jvm-2.7.1.jar',
    url: 'https://dl.google.com/dl/android/maven2/androidx/sqlite/sqlite-jvm/2.7.1/sqlite-jvm-2.7.1.jar',
  },
  {
    name: 'kotlin-stdlib-2.1.20.jar',
    url: 'https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.1.20/kotlin-stdlib-2.1.20.jar',
  },
];

function findJdkBin() {
  const javacExe = process.platform === 'win32' ? 'javac.exe' : 'javac';
  const gradlePropsPath = path.join(REPO_ROOT, 'gradle.properties');
  if (fs.existsSync(gradlePropsPath)) {
    const props = fs.readFileSync(gradlePropsPath, 'utf8');
    const m = props.match(/^org\.gradle\.java\.home=(.+)$/m);
    if (m) {
      const candidate = path.join(m[1].trim().replace(/\\:/g, ':'), 'bin');
      if (fs.existsSync(path.join(candidate, javacExe))) return candidate;
    }
  }
  if (process.env.JAVA_HOME) {
    const candidate = path.join(process.env.JAVA_HOME, 'bin');
    if (fs.existsSync(path.join(candidate, javacExe))) return candidate;
  }
  if (process.platform === 'win32') {
    const roots = [
      'C:\\Program Files\\Java',
      'C:\\Program Files\\Eclipse Adoptium',
      'C:\\Program Files\\Microsoft',
      'C:\\Program Files\\Android\\Android Studio',
    ];
    for (const root of roots) {
      if (!fs.existsSync(root)) continue;
      const entries = fs.readdirSync(root, { withFileTypes: true })
        .filter((e) => e.isDirectory())
        .map((e) => e.name)
        .sort()
        .reverse();
      for (const sub of entries) {
        const candidate = path.join(root, sub, 'bin');
        if (fs.existsSync(path.join(candidate, javacExe))) return candidate;
      }
    }
  }
  return '';
}

function findInGradleCache(prefix) {
  const gradleCache = path.join(os.homedir(), '.gradle', 'caches', 'modules-2', 'files-2.1');
  if (!fs.existsSync(gradleCache)) return null;
  const stack = [gradleCache];
  while (stack.length > 0) {
    const dir = stack.pop();
    for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, ent.name);
      if (ent.isDirectory()) {
        stack.push(full);
      } else if (ent.name.startsWith(prefix) && ent.name.endsWith('.jar') && !ent.name.includes('-sources') && !ent.name.includes('-javadoc')) {
        return full;
      }
    }
  }
  return null;
}

async function resolveJars(cacheDir) {
  fs.mkdirSync(cacheDir, { recursive: true });
  const paths = [];
  for (const art of ARTIFACTS) {
    const target = path.join(cacheDir, art.name);
    if (fs.existsSync(target)) {
      paths.push(target);
      continue;
    }
    const prefix = art.name.startsWith('kotlin-stdlib') ? 'kotlin-stdlib-2.' : art.name.replace('.jar', '');
    const cached = findInGradleCache(prefix);
    if (cached) {
      fs.copyFileSync(cached, target);
      paths.push(target);
      continue;
    }
    const res = await fetch(art.url);
    if (!res.ok) {
      throw new Error(`Failed to fetch ${art.url}: HTTP ${res.status}`);
    }
    fs.writeFileSync(target, Buffer.from(await res.arrayBuffer()));
    paths.push(target);
  }
  return paths;
}

async function main() {
  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'kcalio-bundled-verify-'));
  const jarCache = path.join(os.tmpdir(), 'kcalio-bundled-sqlite-jars-2.7.1');
  try {
    const jarPaths = await resolveJars(jarCache);
    const jdkBin = findJdkBin();
    const javac = jdkBin ? path.join(jdkBin, process.platform === 'win32' ? 'javac.exe' : 'javac') : 'javac';
    const java = jdkBin ? path.join(jdkBin, process.platform === 'win32' ? 'java.exe' : 'java') : 'java';
    const sep = process.platform === 'win32' ? ';' : ':';
    const compileCp = jarPaths.join(sep);

    execFileSync(javac, ['-Xlint:-classfile', '-proc:none', '-encoding', 'UTF-8', '-cp', compileCp, '-d', tmpRoot, JAVA_SRC], {
      stdio: 'inherit',
    });

    const runCp = [tmpRoot, ...jarPaths].join(sep);
    execFileSync(java, ['-Dfile.encoding=UTF-8', '-Dsun.stdout.encoding=UTF-8', '-Dsun.stderr.encoding=UTF-8', '--enable-native-access=ALL-UNNAMED', '-cp', runCp, 'VerifyBundledSqliteDriver', SCHEMA_MD], {
      stdio: 'inherit',
    });
  } finally {
    try { fs.rmSync(tmpRoot, { recursive: true, force: true }); } catch (_) {}
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
