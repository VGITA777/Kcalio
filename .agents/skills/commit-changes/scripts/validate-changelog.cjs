#!/usr/bin/env node
'use strict';

/**
 * Validates CHANGELOG.md and app/build.gradle.kts against Kcalio's
 * docs/changelog-and-release-guide.md and .github/workflows/release.yml rules,
 * and previews the exact release notes that release.yml will extract.
 *
 * Usage:
 *   node .agents/skills/commit-changes/scripts/validate-changelog.cjs [options]
 *
 * Options:
 *   --release                Enforce strict release-cut checks (exact section present,
 *                            [Unreleased] empty, versionCode > prev tag, compare links updated)
 *   --version <ver>          Override target versionName for preview/validation
 *   --changelog <path>       Override path to CHANGELOG.md (default: <repo>/CHANGELOG.md)
 *   --gradle <path>          Override path to app/build.gradle.kts
 *   --check-all-readability  Run plain-language readability checks on all historical sections too
 *   --no-git                 Skip git tag / remote inspection
 *   --help, -h               Show help
 */

const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');

const STANDARD_CATEGORIES = new Set([
  'Added',
  'Changed',
  'Deprecated',
  'Removed',
  'Fixed',
  'Security',
]);

const DEFAULT_REPO_SLUG = 'VGITA777/Kcalio';

const PLAIN_LANGUAGE_MAX_WORDS = 35;

const TECHNICAL_JARGON_RULES = [
  // Build, tooling, and libraries
  { pattern: /\bR8\b/i, label: 'R8' },
  { pattern: /\bProGuard\b/i, label: 'ProGuard' },
  { pattern: /\bGradle\b/i, label: 'Gradle' },
  { pattern: /\bKotlin\b/i, label: 'Kotlin' },
  { pattern: /\bKtor\b/i, label: 'Ktor' },
  { pattern: /\bTink\b/i, label: 'Tink' },
  { pattern: /\bML\s+Kit\b/i, label: 'ML Kit' },
  { pattern: /\bGenAI\b/i, label: 'GenAI' },
  { pattern: /\bJetpack\b/i, label: 'Jetpack' },
  { pattern: /\bSQLite\b/i, label: 'SQLite' },
  { pattern: /\bFTS5?\b/i, label: 'FTS/FTS5' },
  { pattern: /\bAPK\b/i, label: 'APK' },
  { pattern: /\b(?:minSdk|targetSdk|compileSdk|SDK)\b/i, label: 'SDK' },
  { pattern: /\bCI\/CD\b|\bGitHub\s+Actions?\b/i, label: 'CI/GitHub Actions' },
  { pattern: /\bGitHub\s+Releases?\b/i, label: 'GitHub Releases' },
  { pattern: /\bAndroid\s+Keystore\b|\bkeystore\b/i, label: 'Keystore' },
  { pattern: /\bbuild\s+time\b/i, label: 'build time' },
  { pattern: /\brelease\s+builds?\b/i, label: 'release builds' },
  { pattern: /\b(?:debug|verbose)\s+logs?\b|\bverbose\/debug\b/i, label: 'debug/verbose logs' },
  { pattern: /\b(?:de)?serialization\b/i, label: 'serialization' },
  { pattern: /\bMarkdown(?:-driven)?\b/i, label: 'Markdown' },
  { pattern: /\bBYOK\b/i, label: 'BYOK' },
  { pattern: /\bencrypted\s+at\s+rest\b/i, label: 'encrypted at rest' },
  // Code, architecture, and networking internals
  { pattern: /\bViewModel\b/i, label: 'ViewModel' },
  { pattern: /\bSavedStateHandle\b/i, label: 'SavedStateHandle' },
  { pattern: /\bFLAG_SECURE\b/i, label: 'FLAG_SECURE' },
  { pattern: /\bCoroutines?\b/i, label: 'Coroutines' },
  { pattern: /\brecomposition\b/i, label: 'recomposition' },
  { pattern: /\bBroadcastReceiver\b/i, label: 'BroadcastReceiver' },
  { pattern: /\bRoom\s+database\b/i, label: 'Room database' },
  { pattern: /\bHTTP(?:S)?\b/i, label: 'HTTP' },
  { pattern: /\b(?:SSL|TLS)\b/i, label: 'SSL/TLS' },
  { pattern: /\bredirects?\b/i, label: 'redirects' },
  { pattern: /\bREST\b|\brest\s+client\b/, label: 'REST' },
  { pattern: /\bfail(?:s|ed|ing)?\s+closed\b/i, label: 'failing closed' },
  { pattern: /\bwarm-?up\b/i, label: 'warm-up' },
  { pattern: /\breconciliation\b/i, label: 'reconciliation' },
  { pattern: /\bfull-text\b/i, label: 'full-text' },
  { pattern: /\brefactor(?:ed|ing|s)?\b/i, label: 'refactor' },
  { pattern: /\bstack\s*trace\b/i, label: 'stack trace' },
  { pattern: /\bexceptions?\b/i, label: 'exception' },
  { pattern: /\b(?:NPE|ANR|OOM|IPC|SQL)\b/, label: 'developer acronym' },
  { pattern: /\b(?:UI\/UX|UI|UX)\b/, label: 'UI/UX' },
  { pattern: /\bschema\b/i, label: 'schema' },
  { pattern: /\bendpoints?\b/i, label: 'endpoint' },
  { pattern: /\bpayloads?\b/i, label: 'payload' },
  { pattern: /\brepository\b|\brepo\b/i, label: 'repository' },
  { pattern: /\bAPI\b(?!\s+keys?\b)/, label: 'API' },
];

const REPO_FILENAME_RE =
  /\b(?:README\.md|CHANGELOG\.md|PRIVACY_POLICY\.md|TERMS_OF_USE\.md|LICENSE|[A-Za-z0-9_.-]+\.(?:kt|kts|java|xml|gradle|md|yml|yaml|cjs|mjs|js|ts|pro|keep|jks|keystore|properties|apk|aab|db|sqlite))\b/g;

const ALLOWED_CAMEL_WORDS = new Set([
  'iOS',
  'iPhone',
  'iPad',
  'macOS',
  'eBay',
  'kCal',
  'mL',
  'kJ',
]);

const PASCAL_CODE_SUFFIX_RE =
  /\b[A-Z][a-z]+[A-Z][A-Za-z0-9]*(?:ViewModel|Repository|UseCase|Client|Screen|Manager|Store|Holder|Helper|Sanitizer|Provider|Activity|Fragment|Service|Worker|Adapter|Dao|Entity|Handler|Interceptor|Serializer|Controller|Factory)\b/g;

function parseArgs(argv) {
  const opts = {
    release: false,
    version: null,
    changelog: null,
    gradle: null,
    checkAllReadability: false,
    noGit: false,
    help: false,
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--release') {
      opts.release = true;
    } else if (arg === '--check-all-readability') {
      opts.checkAllReadability = true;
    } else if (arg === '--no-git') {
      opts.noGit = true;
    } else if (arg === '--help' || arg === '-h') {
      opts.help = true;
    } else if (arg === '--version') {
      if (i + 1 >= argv.length) throw new Error('Missing value for --version');
      opts.version = argv[++i];
    } else if (arg === '--changelog') {
      if (i + 1 >= argv.length) throw new Error('Missing value for --changelog');
      opts.changelog = argv[++i];
    } else if (arg === '--gradle') {
      if (i + 1 >= argv.length) throw new Error('Missing value for --gradle');
      opts.gradle = argv[++i];
    } else {
      throw new Error(`Unknown option: ${arg}`);
    }
  }
  return opts;
}

function findRepoRoot(startDir) {
  let dir = path.resolve(startDir);
  while (true) {
    if (fs.existsSync(path.join(dir, '.git'))) {
      return dir;
    }
    const parent = path.dirname(dir);
    if (parent === dir) {
      return path.resolve(startDir);
    }
    dir = parent;
  }
}

function runGit(repoRoot, args) {
  try {
    return execFileSync('git', args, {
      cwd: repoRoot,
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'pipe'],
    }).trim();
  } catch {
    return null;
  }
}

function detectRepoSlug(repoRoot) {
  const remoteUrl = runGit(repoRoot, ['remote', 'get-url', 'origin']);
  if (!remoteUrl) return DEFAULT_REPO_SLUG;
  const match = remoteUrl.match(/github\.com[:/]([^/]+\/[^/.]+?)(?:\.git)?$/i);
  return match ? match[1] : DEFAULT_REPO_SLUG;
}

// --- Exact mirrors of .github/workflows/release.yml AWK extractor functions ---

function normalizeVersion(tok) {
  if (/^[vV][0-9]/.test(tok)) {
    return tok.slice(1);
  }
  return tok;
}

function extractHeadingToken(line) {
  const rest = line.replace(/^##[ \t]+/, '');
  let tok = '';
  if (rest.startsWith('[')) {
    const closeIdx = rest.indexOf(']');
    if (closeIdx > 1) {
      tok = rest.slice(1, closeIdx);
    }
  } else {
    tok = rest.replace(/[ \t].*$/, '');
  }
  return tok.replace(/^[ \t]+|[ \t]+$/g, '');
}

function fenceMarker(line) {
  const trimmed = line.replace(/^[ \t]*/, '');
  const ch = trimmed.charAt(0);
  if (ch !== '`' && ch !== '~') return null;
  let len = 0;
  while (len < trimmed.length && trimmed.charAt(len) === ch) {
    len++;
  }
  if (len < 3) return null;
  const rest = trimmed.slice(len);
  if (ch === '`' && rest.includes('`')) return null;
  return {
    ch,
    len,
    kind: /^[ \t]*$/.test(rest) ? 'close' : 'open',
  };
}

function isEscapedAt(s, pos) {
  let bs = 0;
  let i = pos - 1;
  while (i >= 0 && s.charAt(i) === '\\') {
    bs++;
    i--;
  }
  return bs % 2 === 1;
}

function findClosingTicks(s, startPos, nticks) {
  const n = s.length;
  let p = startPos;
  while (p < n) {
    if (s.charAt(p) === '`') {
      let run = 0;
      while (p + run < n && s.charAt(p + run) === '`') {
        run++;
      }
      if (run === nticks) return p;
      p += run;
    } else {
      p++;
    }
  }
  return -1;
}

function stripHtmlComments(line, state) {
  if (!state.inComment && !line.includes('<!--')) {
    state.hadComment = false;
    return line;
  }
  let out = '';
  state.hadComment = false;
  const n = line.length;
  let p = 0;
  while (p < n) {
    if (state.inComment) {
      state.hadComment = true;
      const endRel = line.indexOf('-->', p);
      if (endRel !== -1) {
        p = endRel + 3;
        state.inComment = false;
      } else {
        p = n;
      }
      continue;
    }
    const ch = line.charAt(p);
    if (ch === '`' && !isEscapedAt(line, p)) {
      let run = 0;
      while (p + run < n && line.charAt(p + run) === '`') {
        run++;
      }
      const closePos = findClosingTicks(line, p + run, run);
      if (closePos !== -1) {
        out += line.slice(p, closePos + run);
        p = closePos + run;
      } else {
        out += line.slice(p, p + run);
        p += run;
      }
      continue;
    }
    if (ch === '<' && line.startsWith('<!--', p)) {
      state.hadComment = true;
      const endRel = line.indexOf('-->', p + 4);
      if (endRel !== -1) {
        p = endRel + 3;
      } else {
        state.inComment = true;
        p = n;
      }
      continue;
    }
    out += ch;
    p++;
  }
  if (n === 0 && state.inComment) {
    state.hadComment = true;
  }
  return out;
}

function stripInlineCodeSpans(line) {
  let out = '';
  const n = line.length;
  let p = 0;
  while (p < n) {
    if (line.charAt(p) === '`' && !isEscapedAt(line, p)) {
      let run = 0;
      while (p + run < n && line.charAt(p + run) === '`') {
        run++;
      }
      const closePos = findClosingTicks(line, p + run, run);
      if (closePos !== -1) {
        p = closePos + run;
      } else {
        out += line.slice(p, p + run);
        p += run;
      }
      continue;
    }
    out += line.charAt(p);
    p++;
  }
  return out;
}

const LINK_REF_DEF_RE =
  /^[ \t]*\[([^\]]+)\]:[ \t]*(<[^<> \t]+>|[^ \t<>]+)([ \t]+("[^"]*"|'[^']*'|\([^)]*\)))?[ \t]*$/;

function isLinkRefDef(line) {
  return LINK_REF_DEF_RE.test(line);
}

function isHorizontalRule(line) {
  return (
    /^[ \t]*-[ \t]*-[ \t]*-[ \t-]*$/.test(line) ||
    /^[ \t]*\*[ \t]*\*[ \t]*\*[ \t*]*$/.test(line) ||
    /^[ \t]*_[ \t]*_[ \t]*_[ \t_]*$/.test(line)
  );
}

function splitChangelogLines(content) {
  let text = content;
  if (text.startsWith('\uFEFF')) {
    text = text.slice(1);
  }
  const rawLines = text.split('\n').map((l) => l.replace(/\r$/, ''));
  if (rawLines.length > 0 && rawLines[rawLines.length - 1] === '') {
    rawLines.pop();
  }
  return rawLines;
}

function extractSection(lines, mode, target) {
  let found = false;
  let capturing = false;
  let done = false;
  let inFence = false;
  const scanState = { inComment: false, hadComment: false };
  let captureStartComment = false;
  let curFenceChar = '';
  let curFenceLen = 0;
  const raw = [];

  for (let idx = 0; idx < lines.length; idx++) {
    if (done) break;
    const line = lines[idx];

    if (!scanState.inComment) {
      const fm = fenceMarker(line);
      if (fm) {
        if (!inFence) {
          inFence = true;
          curFenceChar = fm.ch;
          curFenceLen = fm.len;
        } else if (
          fm.kind === 'close' &&
          fm.ch === curFenceChar &&
          fm.len >= curFenceLen
        ) {
          inFence = false;
          curFenceChar = '';
          curFenceLen = 0;
        }
        if (capturing) {
          raw.push({ line, inFence: true, lineNo: idx + 1 });
        }
        continue;
      }
    }

    if (!inFence) {
      const wasInComment = scanState.inComment;
      const scanLine = stripHtmlComments(line, scanState);

      if (!wasInComment && (/^##[ \t]+/.test(line) || /^#[ \t]+/.test(line))) {
        if (capturing) {
          capturing = false;
          done = true;
          continue;
        }
        if (/^##[ \t]+/.test(line)) {
          const tok = extractHeadingToken(scanLine);
          if (mode === 'version') {
            if (tok !== '' && normalizeVersion(tok) === target) {
              found = true;
              capturing = true;
              captureStartComment = scanState.inComment;
            }
          } else if (mode === 'unreleased') {
            if (tok.toLowerCase() === 'unreleased') {
              found = true;
              capturing = true;
              captureStartComment = scanState.inComment;
            }
          }
        }
        continue;
      }
    }

    if (capturing) {
      raw.push({ line, inFence, lineNo: idx + 1 });
    }
  }

  if (!found) {
    return { status: 'missing', text: '', cleanedLines: [] };
  }

  const clean = [];
  const cleanState = { inComment: captureStartComment, hadComment: false };
  for (const item of raw) {
    if (item.inFence) {
      clean.push({ line: item.line, inFence: true, lineNo: item.lineNo });
      continue;
    }
    const stripped = stripHtmlComments(item.line, cleanState);
    if (cleanState.hadComment && /^[ \t]*$/.test(stripped)) {
      continue;
    }
    clean.push({ line: stripped, inFence: false, lineNo: item.lineNo });
  }

  let firstIdx = 0;
  while (
    firstIdx < clean.length &&
    !clean[firstIdx].inFence &&
    /^[ \t]*$/.test(clean[firstIdx].line)
  ) {
    firstIdx++;
  }
  let lastIdx = clean.length - 1;
  while (lastIdx >= firstIdx && !clean[lastIdx].inFence) {
    const l = clean[lastIdx].line;
    if (/^[ \t]*$/.test(l) || isLinkRefDef(l)) {
      lastIdx--;
    } else {
      break;
    }
  }

  let hasSubstance = false;
  for (let i = firstIdx; i <= lastIdx; i++) {
    if (clean[i].inFence) {
      hasSubstance = true;
      break;
    }
    const l = clean[i].line;
    if (/^[ \t]*$/.test(l)) continue;
    if (/^[ \t]*#+([ \t]+.*|[ \t]*)$/.test(l)) continue;
    if (isHorizontalRule(l)) continue;
    hasSubstance = true;
    break;
  }

  const trimmedSlice = clean.slice(firstIdx, lastIdx + 1);
  if (!hasSubstance) {
    return { status: 'empty', text: '', cleanedLines: trimmedSlice };
  }

  const outLines = [];
  let blankRun = 0;
  for (const item of trimmedSlice) {
    if (!item.inFence && /^[ \t]*$/.test(item.line)) {
      blankRun++;
      if (blankRun > 1) continue;
    } else {
      blankRun = 0;
    }
    outLines.push(item.line);
  }

  return { status: 'ok', text: outLines.join('\n'), cleanedLines: trimmedSlice };
}

function parseChangelogStructure(lines) {
  const sections = [];
  const bottomLinkDefs = new Map();
  let inFence = false;
  let curFenceChar = '';
  let curFenceLen = 0;
  const scanState = { inComment: false, hadComment: false };
  let currentSection = null;

  for (let idx = 0; idx < lines.length; idx++) {
    const line = lines[idx];
    const lineNo = idx + 1;

    if (!scanState.inComment) {
      const fm = fenceMarker(line);
      if (fm) {
        if (!inFence) {
          inFence = true;
          curFenceChar = fm.ch;
          curFenceLen = fm.len;
        } else if (
          fm.kind === 'close' &&
          fm.ch === curFenceChar &&
          fm.len >= curFenceLen
        ) {
          inFence = false;
          curFenceChar = '';
          curFenceLen = 0;
        }
        if (currentSection) {
          currentSection.lines.push({ line, inFence: true, lineNo });
        }
        continue;
      }
    }

    if (!inFence) {
      const wasInComment = scanState.inComment;
      const scanLine = stripHtmlComments(line, scanState);

      if (!wasInComment && (/^##[ \t]+/.test(line) || /^#[ \t]+/.test(line))) {
        if (/^##[ \t]+/.test(line)) {
          const rawToken = extractHeadingToken(scanLine);
          const isUnreleased = rawToken.toLowerCase() === 'unreleased';
          currentSection = {
            lineNo,
            heading: line,
            rawToken,
            normalized: isUnreleased ? 'unreleased' : normalizeVersion(rawToken),
            isUnreleased,
            lines: [],
          };
          sections.push(currentSection);
        } else {
          currentSection = null;
        }
        continue;
      }

      if (!wasInComment && !scanState.inComment) {
        const refMatch = scanLine.match(LINK_REF_DEF_RE);
        if (refMatch) {
          const key = refMatch[1].trim();
          const url = refMatch[2].replace(/^<|>$/g, '');
          bottomLinkDefs.set(key.toLowerCase(), { key, url, lineNo });
        }
      }

      if (currentSection) {
        if (!(scanState.hadComment && /^[ \t]*$/.test(scanLine))) {
          currentSection.lines.push({ line: scanLine, inFence: false, lineNo });
        }
      }
      continue;
    }

    if (currentSection) {
      currentSection.lines.push({ line, inFence: true, lineNo });
    }
  }

  return { sections, bottomLinkDefs };
}

function readGradleVersion(gradlePath) {
  if (!fs.existsSync(gradlePath)) {
    throw new Error(`Gradle file not found: ${gradlePath}`);
  }
  const content = fs.readFileSync(gradlePath, 'utf8');
  return parseGradleVersionText(content);
}

function parseGradleVersionText(content) {
  let versionName = null;
  let versionCode = null;
  for (const rawLine of content.split(/\r?\n/)) {
    if (versionName === null) {
      const m = rawLine.match(/^[ \t]*versionName[ \t]*=[ \t]*"([^"]+)"/);
      if (m) versionName = m[1];
    }
    if (versionCode === null) {
      const m = rawLine.match(/^[ \t]*versionCode[ \t]*=[ \t]*([0-9]+)/);
      if (m) versionCode = parseInt(m[1], 10);
    }
    if (versionName !== null && versionCode !== null) break;
  }
  return { versionName, versionCode };
}

function extractInlineCodeSpans(line) {
  const spans = [];
  const n = line.length;
  let p = 0;
  while (p < n) {
    if (line.charAt(p) === '`' && !isEscapedAt(line, p)) {
      let run = 0;
      while (p + run < n && line.charAt(p + run) === '`') {
        run++;
      }
      const closePos = findClosingTicks(line, p + run, run);
      if (closePos !== -1) {
        const inner = line.slice(p + run, closePos).trim();
        if (inner) spans.push(inner);
        p = closePos + run;
      } else {
        p += run;
      }
      continue;
    }
    p++;
  }
  return spans;
}

function stripUrlsForReadability(line) {
  // Replace inline markdown links [label](url) with just label, then remove bare URLs
  return line
    .replace(/!?\[([^\]]*)\]\([^)]+\)/g, '$1')
    .replace(/https?:\/\/\S+/gi, ' ');
}

function inspectLinePlainLanguage(line, lineNo, warnings) {
  if (/^[ \t]*#+/.test(line) || isHorizontalRule(line)) return;
  if (/Full Changelog/i.test(line)) return;

  // 1. Flag inline code spans (`...`)
  const codeSpans = Array.from(new Set(extractInlineCodeSpans(line)));
  if (codeSpans.length > 0) {
    const preview = codeSpans
      .slice(0, 3)
      .map((s) => `\`${s}\``)
      .join(', ');
    const more = codeSpans.length > 3 ? ` (+${codeSpans.length - 3} more)` : '';
    warnings.push(
      `CHANGELOG.md:${lineNo}: [plain-language] Avoid inline code formatting (${preview}${more}) in user-facing release notes; use plain words or **bold** for in-app screen/button names.`
    );
  }

  // Prepare plain text without URLs and backtick delimiters so filename & jargon checks inspect full wording
  const prose = stripUrlsForReadability(line).replace(/`/g, '');

  // 2. Flag repo/source filenames
  const filenames = new Set();
  REPO_FILENAME_RE.lastIndex = 0;
  let m;
  while ((m = REPO_FILENAME_RE.exec(prose)) !== null) {
    filenames.add(m[0]);
  }
  if (filenames.size > 0) {
    warnings.push(
      `CHANGELOG.md:${lineNo}: [plain-language] Avoid repo or source filenames (${Array.from(filenames).join(', ')}); describe the in-app change for everyday users instead.`
    );
  }

  // 3. Flag developer jargon and code identifiers
  const jargonHits = new Set();
  for (const rule of TECHNICAL_JARGON_RULES) {
    if (rule.pattern.test(prose)) {
      jargonHits.add(rule.label);
    }
  }

  // camelCase identifiers (excluding common brand/unit words)
  const camelRe = /\b[a-z]{2,}[A-Z][A-Za-z0-9]*\b/g;
  while ((m = camelRe.exec(prose)) !== null) {
    if (!ALLOWED_CAMEL_WORDS.has(m[0])) {
      jargonHits.add(m[0]);
    }
  }

  // PascalCase Android/Kotlin class names
  PASCAL_CODE_SUFFIX_RE.lastIndex = 0;
  while ((m = PASCAL_CODE_SUFFIX_RE.exec(prose)) !== null) {
    jargonHits.add(m[0]);
  }

  // snake_case / UPPER_SNAKE_CASE identifiers (ignoring filenames already flagged)
  const snakeRe = /\b[A-Za-z0-9]+_[A-Za-z0-9]+(?:_[A-Za-z0-9]+)*\b/g;
  while ((m = snakeRe.exec(prose)) !== null) {
    if (!filenames.has(m[0]) && !filenames.has(`${m[0]}.md`)) {
      jargonHits.add(m[0]);
    }
  }

  if (jargonHits.size > 0) {
    const terms = Array.from(jargonHits).slice(0, 5).join(', ');
    const extra = jargonHits.size > 5 ? ` (+${jargonHits.size - 5} more)` : '';
    warnings.push(
      `CHANGELOG.md:${lineNo}: [plain-language] Possible technical jargon (${terms}${extra}); rewrite in plain, non-technical language for Kcalio users.`
    );
  }

  // 4. Flag overly dense bullets
  if (/^[ \t]*(?:[-*+]|\d+\.)[ \t]+/.test(line)) {
    const cleanForWords = prose
      .replace(/^[ \t]*(?:[-*+]|\d+\.)[ \t]+/, '')
      .replace(/[*_~]/g, '')
      .trim();
    const wordCount = cleanForWords ? cleanForWords.split(/\s+/).length : 0;
    if (wordCount > PLAIN_LANGUAGE_MAX_WORDS) {
      warnings.push(
        `CHANGELOG.md:${lineNo}: [plain-language] Bullet is long (${wordCount} words) and may feel dense to non-technical readers; consider shortening to ~10-25 words or splitting.`
      );
    }
  }
}

function inspectSectionQuality(
  section,
  bottomLinkDefs,
  warnings,
  errors,
  strictEmptyCategories,
  checkPlainLanguage
) {
  // Trim trailing link ref defs and blanks
  let end = section.lines.length - 1;
  while (
    end >= 0 &&
    !section.lines[end].inFence &&
    (/^[ \t]*$/.test(section.lines[end].line) || isLinkRefDef(section.lines[end].line))
  ) {
    end--;
  }
  const body = section.lines.slice(0, end + 1);

  let activeCategory = null;
  let activeCategoryHasItem = false;

  const finalizeCategory = () => {
    if (activeCategory && !activeCategoryHasItem) {
      const msg = `CHANGELOG.md:${activeCategory.lineNo}: Empty category heading "### ${activeCategory.name}" under "${section.heading}" (omit unused headings per docs/changelog-and-release-guide.md).`;
      if (strictEmptyCategories) {
        errors.push(msg);
      } else {
        warnings.push(msg);
      }
    }
  };

  for (const item of body) {
    if (item.inFence) {
      if (activeCategory) activeCategoryHasItem = true;
      continue;
    }
    const line = item.line;
    if (/^[ \t]*$/.test(line)) continue;

    const catMatch = line.match(/^###[ \t]+(.+?)[ \t]*$/);
    if (catMatch) {
      finalizeCategory();
      const catName = catMatch[1];
      activeCategory = { name: catName, lineNo: item.lineNo };
      activeCategoryHasItem = false;
      if (!STANDARD_CATEGORIES.has(catName)) {
        warnings.push(
          `CHANGELOG.md:${item.lineNo}: Non-standard category "### ${catName}" (standard Keep a Changelog headings: ${Array.from(STANDARD_CATEGORIES).join(', ')}).`
        );
      }
      continue;
    }

    if (!/^[ \t]*#+/.test(line) && !isHorizontalRule(line)) {
      if (activeCategory) activeCategoryHasItem = true;
    }

    // Check links outside inline code spans
    const noCode = stripInlineCodeSpans(line);

    // Inline markdown links: [label](target)
    const inlineLinkRe = /!?\[[^\]]*\]\(([^)\s]+)(?:[ \t]+[^)]*)?\)/g;
    let m;
    while ((m = inlineLinkRe.exec(noCode)) !== null) {
      const target = m[1].replace(/^<|>$/g, '');
      if (!/^(https?:\/\/|mailto:)/i.test(target)) {
        warnings.push(
          `CHANGELOG.md:${item.lineNo}: Relative or non-HTTP link "${target}" inside "${section.heading}". Use full https:// URLs so links work on GitHub Releases.`
        );
      }
    }

    // Reference-style markdown links: [label][ref] or [ref][]
    const refLinkRe = /\[([^\]]+)\]\[([^\]]*)\]/g;
    while ((m = refLinkRe.exec(noCode)) !== null) {
      const refKey = (m[2] || m[1]).trim().toLowerCase();
      if (bottomLinkDefs.has(refKey)) {
        warnings.push(
          `CHANGELOG.md:${item.lineNo}: Reference-style link "[${m[1]}][${m[2]}]" relies on a bottom link definition that release.yml strips. Use an inline https:// URL instead.`
        );
      }
    }

    // Shortcut reference links: [ref] (not part of ![alt], [label][ref], [label](url), or [ref]:)
    const shortcutRefRe = /(?<![!\]])\[([^\]]+)\](?!\s*[\(\[:])/g;
    while ((m = shortcutRefRe.exec(noCode)) !== null) {
      const refKey = m[1].trim().toLowerCase();
      if (bottomLinkDefs.has(refKey)) {
        warnings.push(
          `CHANGELOG.md:${item.lineNo}: Shortcut reference link "[${m[1]}]" matches a bottom link definition that release.yml strips. Use an inline https:// URL instead.`
        );
      }
    }

    if (checkPlainLanguage) {
      inspectLinePlainLanguage(line, item.lineNo, warnings);
    }
  }
  finalizeCategory();
}

function getGitTagContext(repoRoot, currentTag) {
  const rawTags = runGit(repoRoot, [
    '-c',
    'versionsort.suffix=-',
    'tag',
    '--list',
    '--sort=-v:refname',
  ]);
  if (rawTags === null) {
    return { available: false, tags: [], tagExists: false, prevTag: null, compareTag: null, prevVersionCode: null };
  }
  const tags = rawTags
    .split(/\r?\n/)
    .map((t) => t.trim())
    .filter(Boolean);

  const tagExists = tags.includes(currentTag);
  const priorTags = tags.filter((t) => t !== currentTag && /^v[0-9]/i.test(t));
  const prevTag = priorTags[0] || null;
  let compareTag = prevTag;
  if (!currentTag.includes('-')) {
    const stablePrior = priorTags.find((t) => !t.includes('-'));
    if (stablePrior) compareTag = stablePrior;
  }

  let prevVersionCode = null;
  if (prevTag) {
    const prevGradle = runGit(repoRoot, ['show', `${prevTag}:app/build.gradle.kts`]);
    if (prevGradle) {
      prevVersionCode = parseGradleVersionText(prevGradle).versionCode;
    }
  }

  return { available: true, tags, tagExists, prevTag, compareTag, prevVersionCode };
}

function main() {
  let opts;
  try {
    opts = parseArgs(process.argv.slice(2));
  } catch (err) {
    console.error(`Error: ${err.message}`);
    process.exit(1);
  }

  if (opts.help) {
    console.log(
      [
        'Usage: node .agents/skills/commit-changes/scripts/validate-changelog.cjs [options]',
        '',
        'Options:',
        '  --release                Strict release-cut validation',
        '  --version <ver>          Override versionName from app/build.gradle.kts',
        '  --changelog <path>       Path to CHANGELOG.md',
        '  --gradle <path>          Path to app/build.gradle.kts',
        '  --check-all-readability  Run plain-language checks on all historical sections too',
        '  --no-git                 Skip git tag / remote checks',
        '  --help, -h               Show this help message',
      ].join('\n')
    );
    process.exit(0);
  }

  const repoRoot = findRepoRoot(process.cwd());
  const changelogPath = path.resolve(opts.changelog || path.join(repoRoot, 'CHANGELOG.md'));
  const gradlePath = path.resolve(opts.gradle || path.join(repoRoot, 'app', 'build.gradle.kts'));
  const repoSlug = opts.noGit ? DEFAULT_REPO_SLUG : detectRepoSlug(repoRoot);

  const errors = [];
  const warnings = [];

  // 1. Read and validate Gradle version fields
  let gradleVersion = { versionName: null, versionCode: null };
  try {
    gradleVersion = readGradleVersion(gradlePath);
  } catch (err) {
    errors.push(err.message);
  }

  const effectiveVersionName = opts.version || gradleVersion.versionName;
  const effectiveVersionCode = gradleVersion.versionCode;

  if (!effectiveVersionName) {
    errors.push(`Could not read versionName from ${gradlePath}.`);
  } else {
    if (!/^[A-Za-z0-9._+-]+$/.test(effectiveVersionName)) {
      errors.push(
        `Invalid versionName "${effectiveVersionName}": only [A-Za-z0-9._+-] characters are allowed by release.yml.`
      );
    }
    if (/^[vV][0-9]/.test(effectiveVersionName)) {
      warnings.push(
        `versionName "${effectiveVersionName}" has a leading "v". Keep versionName without a leading "v" (release.yml prepends "v" automatically).`
      );
    }
  }

  if (effectiveVersionCode === null || !Number.isInteger(effectiveVersionCode) || effectiveVersionCode <= 0) {
    errors.push(`Invalid or missing versionCode in ${gradlePath}: must be a positive integer.`);
  }

  const normalizedVersion = effectiveVersionName ? normalizeVersion(effectiveVersionName) : '';
  const releaseTag = normalizedVersion ? `v${normalizedVersion}` : '';

  // 2. Check git tag context
  const gitCtx =
    opts.noGit || !releaseTag
      ? { available: false, tags: [], tagExists: false, prevTag: null, compareTag: null, prevVersionCode: null }
      : getGitTagContext(repoRoot, releaseTag);

  const isUnpublishedVersion = gitCtx.available && !gitCtx.tagExists && !opts.version;

  if (gitCtx.available && gitCtx.prevTag && gitCtx.prevVersionCode !== null && effectiveVersionCode !== null) {
    if ((opts.release || isUnpublishedVersion) && effectiveVersionCode <= gitCtx.prevVersionCode) {
      errors.push(
        `versionCode (${effectiveVersionCode}) must be strictly greater than previous release ${gitCtx.prevTag}'s versionCode (${gitCtx.prevVersionCode}).`
      );
    }
  }

  // 3. Read and inspect CHANGELOG.md
  if (!fs.existsSync(changelogPath)) {
    errors.push(`CHANGELOG.md not found at ${changelogPath}.`);
  }

  let unreleasedResult = { status: 'missing', text: '' };
  let versionResult = { status: 'missing', text: '' };
  let structure = { sections: [], bottomLinkDefs: new Map() };

  if (fs.existsSync(changelogPath)) {
    const content = fs.readFileSync(changelogPath, 'utf8');
    const lines = splitChangelogLines(content);
    structure = parseChangelogStructure(lines);

    // Check duplicate headings and malformed ## headings
    const seenTokens = new Map();
    for (const sec of structure.sections) {
      if (!sec.rawToken) {
        errors.push(`CHANGELOG.md:${sec.lineNo}: Level-2 heading "${sec.heading}" has an empty version token.`);
        continue;
      }
      const key = sec.isUnreleased ? 'unreleased' : `ver:${sec.normalized}`;
      if (seenTokens.has(key)) {
        errors.push(
          `CHANGELOG.md:${sec.lineNo}: Duplicate section "${sec.heading}" (already defined at line ${seenTokens.get(key)}).`
        );
      } else {
        seenTokens.set(key, sec.lineNo);
      }

      const isTargetSection = !sec.isUnreleased && sec.normalized === normalizedVersion;
      const checkPlainLanguage =
        opts.checkAllReadability ||
        sec.isUnreleased ||
        (isTargetSection && (opts.release || Boolean(opts.version) || isUnpublishedVersion));
      inspectSectionQuality(
        sec,
        structure.bottomLinkDefs,
        warnings,
        errors,
        opts.release && (isTargetSection || sec.isUnreleased),
        checkPlainLanguage
      );
    }

    unreleasedResult = extractSection(lines, 'unreleased', '');
    if (normalizedVersion) {
      versionResult = extractSection(lines, 'version', normalizedVersion);
    }

    if (unreleasedResult.status === 'missing') {
      warnings.push('CHANGELOG.md is missing an "## [Unreleased]" section.');
    }

    // Bottom reference link checks
    const releasedSections = structure.sections.filter((s) => !s.isUnreleased && s.normalized);
    const newestReleased = releasedSections[0] || null;
    if (newestReleased) {
      const expectedUnreleasedUrl = `https://github.com/${repoSlug}/compare/v${newestReleased.normalized}...HEAD`;
      const unreleasedDef = structure.bottomLinkDefs.get('unreleased');
      if (!unreleasedDef) {
        const msg = `Missing bottom reference link: [Unreleased]: ${expectedUnreleasedUrl}`;
        (opts.release ? errors : warnings).push(msg);
      } else if (unreleasedDef.url !== expectedUnreleasedUrl) {
        const msg = `Bottom link [Unreleased] points to "${unreleasedDef.url}" (expected "${expectedUnreleasedUrl}").`;
        (opts.release ? errors : warnings).push(msg);
      }
    }

    for (let i = 0; i < releasedSections.length; i++) {
      const sec = releasedSections[i];
      const hasInlineHeadingLink = /^##[ \t]+\[[^\]]+\]\([^)]+\)/.test(sec.heading);
      if (hasInlineHeadingLink) continue;

      const def = structure.bottomLinkDefs.get(sec.rawToken.toLowerCase()) ||
        structure.bottomLinkDefs.get(sec.normalized.toLowerCase());
      const isTarget = sec.normalized === normalizedVersion;
      if (!def) {
        const msg = `Missing bottom reference link for section [${sec.normalized}] at CHANGELOG.md:${sec.lineNo}.`;
        (opts.release && isTarget ? errors : warnings).push(msg);
      } else {
        const expectedTag = `v${sec.normalized}`;
        const urlTargetsTag =
          def.url.endsWith(`...${expectedTag}`) ||
          def.url.endsWith(`/tag/${expectedTag}`);
        if (!urlTargetsTag) {
          const msg = `Bottom link [${def.key}] at CHANGELOG.md:${def.lineNo} points to "${def.url}", which does not end with "...${expectedTag}" or "/tag/${expectedTag}".`;
          (opts.release && isTarget ? errors : warnings).push(msg);
        }
      }
    }

    // Release-mode checks (or bumped-version awareness)
    if (opts.release) {
      if (versionResult.status === 'missing') {
        errors.push(
          `Release mode requires an exact "## [${normalizedVersion}] - YYYY-MM-DD" section in CHANGELOG.md matching versionName="${effectiveVersionName}".`
        );
      } else if (versionResult.status === 'empty') {
        errors.push(
          `Section "## [${normalizedVersion}]" exists in CHANGELOG.md but is empty. release.yml will fall back to GitHub auto-generated notes instead of [Unreleased].`
        );
      }
      if (unreleasedResult.status === 'ok') {
        errors.push(
          'Release mode expects "## [Unreleased]" to be empty after moving items into the new version section.'
        );
      }
      if (gitCtx.available && gitCtx.tagExists && !opts.version) {
        errors.push(
          `Git tag ${releaseTag} already exists. Bump versionName and versionCode in app/build.gradle.kts before cutting a new release.`
        );
      }
    } else if (isUnpublishedVersion) {
      if (versionResult.status === 'missing') {
        warnings.push(
          `versionName="${effectiveVersionName}" has no local git tag ${releaseTag} yet and no "## [${normalizedVersion}]" section in CHANGELOG.md. If you are preparing a release, run with --release after cutting the section.`
        );
      } else if (versionResult.status === 'empty') {
        errors.push(
          `Section "## [${normalizedVersion}]" in CHANGELOG.md is empty; release.yml would skip [Unreleased] and fall back to GitHub auto-generated notes.`
        );
      }
    }
  }

  // 4. Determine exact release.yml resolution outcome
  let resolvedSource = 'github-generated (--generate-notes)';
  let resolvedNotes = '';
  if (versionResult.status === 'ok') {
    resolvedSource = `CHANGELOG.md ([${normalizedVersion}])`;
    resolvedNotes = versionResult.text;
  } else if (versionResult.status === 'empty') {
    resolvedSource = 'github-generated (matched version section is empty)';
  } else if (unreleasedResult.status === 'ok') {
    resolvedSource = 'CHANGELOG.md ([Unreleased] fallback)';
    resolvedNotes = unreleasedResult.text;
  }

  if (
    resolvedNotes &&
    gitCtx.compareTag &&
    !/(\/compare\/|Full Changelog)/i.test(resolvedNotes)
  ) {
    resolvedNotes += `\n\n**Full Changelog**: https://github.com/${repoSlug}/compare/${gitCtx.compareTag}...${releaseTag}`;
  }

  // 5. Print concise report
  const verLabel = `[${normalizedVersion || '?'}]:`;
  const padWidth = Math.max(15, verLabel.length + 1);
  const fmt = (label, value) => `${label.padEnd(padWidth)}${value}`;
  console.log('=== Kcalio Changelog Validation ===');
  console.log(fmt('Mode:', opts.release ? 'release (strict)' : 'development'));
  console.log(
    fmt(
      'App version:',
      `versionName="${effectiveVersionName || '?'}" (tag ${releaseTag || '?'}), versionCode=${effectiveVersionCode ?? '?'}`
    )
  );
  if (gitCtx.available) {
    console.log(
      fmt(
        'Git tags:',
        `${gitCtx.tagExists ? `${releaseTag} already exists` : `${releaseTag} not tagged yet`}${gitCtx.prevTag ? ` (prev: ${gitCtx.prevTag}, versionCode=${gitCtx.prevVersionCode ?? '?'})` : ''}`
      )
    );
  }
  console.log(fmt('[Unreleased]:', unreleasedResult.status));
  console.log(fmt(verLabel, versionResult.status));
  console.log(fmt('release.yml ->', resolvedSource));

  if (unreleasedResult.status === 'ok') {
    console.log('\n--- [Unreleased] Preview ---');
    console.log(unreleasedResult.text);
  }

  if (resolvedNotes && (opts.release || opts.version || versionResult.status === 'ok')) {
    console.log(`\n--- Extracted GitHub Release Notes Preview (${releaseTag}) ---`);
    console.log(resolvedNotes);
  }

  if (warnings.length > 0) {
    console.log('\nWarnings:');
    for (const w of warnings) console.log(`  - ${w}`);
  }
  if (errors.length > 0) {
    console.log('\nErrors:');
    for (const e of errors) console.log(`  - ${e}`);
  }

  if (errors.length > 0) {
    console.log('\nResult: FAILED');
    process.exit(1);
  }

  console.log(`\nResult: OK${warnings.length > 0 ? ` (${warnings.length} warning(s))` : ''}`);
}

main();
