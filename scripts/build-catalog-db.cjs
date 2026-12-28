'use strict';

/**
 * Kcalio Offline USDA + Philippine Catalog Database Builder (Schema v2)
 *
 * Fetches official USDA FoodData Central Foundation Foods + SR Legacy JSON ZIPs
 * (or loads from --cache-dir / offline --base-db fallback), merges all curated
 * Philippine foods from scripts/data/philippine-foods.json, extracts & normalizes
 * multi-unit portions into catalog_food_portions, builds:
 *   app/src/main/assets/databases/catalog.db
 * matching database-schema.md §4.4 verbatim, pre-seeds room_master_table from
 * Room's exported 2.json schema, rebuilds & optimizes FTS5, runs integrity,
 * foreign-key, & §6.2 domain checks, and leaves zero WAL/SHM/journal sidecars.
 *
 * Zero external npm dependencies: uses Node.js built-ins + `node:sqlite` + `node:zlib`.
 */

const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const zlib = require('node:zlib');
const { DatabaseSync } = require('node:sqlite');

const REPO_ROOT = path.resolve(__dirname, '..');
const CATALOG_SCHEMA_JSON_PATH = path.join(
  REPO_ROOT,
  'app',
  'schemas',
  'com.kcalio.app.data.local.catalog.CatalogDatabase',
  '2.json'
);
const DEFAULT_OUTPUT_PATH = path.join(
  REPO_ROOT,
  'app',
  'src',
  'main',
  'assets',
  'databases',
  'catalog.db'
);
const PHILIPPINE_FOODS_JSON_PATH = path.join(
  __dirname,
  'data',
  'philippine-foods.json'
);
const CURATED_ID_MIN = 90000000;

const FOUNDATION_URL =
  'https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_foundation_food_json_2026-10-29.zip';
const SR_LEGACY_URL =
  'https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_json_2018-04.zip';

const FOUNDATION_ZIP_NAME = 'FoodData_Central_foundation_food_json_2026-10-29.zip';
const SR_LEGACY_ZIP_NAME = 'FoodData_Central_sr_legacy_food_json_2018-04.zip';

const MAX_DOMAIN_REAL = 1e9;

// ---------------------------------------------------------------------------
// 1. CLI Arguments
// ---------------------------------------------------------------------------
function parseArgs(argv) {
  const args = {
    cacheDir: process.env.KCALIO_USDA_CACHE_DIR || null,
    baseDbPath: null,
    schemaJsonPath: CATALOG_SCHEMA_JSON_PATH,
    outPath: DEFAULT_OUTPUT_PATH,
  };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === '--cache-dir' && i + 1 < argv.length) {
      args.cacheDir = path.resolve(argv[++i]);
    } else if (arg === '--base-db' && i + 1 < argv.length) {
      args.baseDbPath = path.resolve(argv[++i]);
    } else if (arg === '--schema-json' && i + 1 < argv.length) {
      args.schemaJsonPath = path.resolve(argv[++i]);
    } else if (arg === '--out' && i + 1 < argv.length) {
      args.outPath = path.resolve(argv[++i]);
    } else if (arg === '--help' || arg === '-h') {
      console.log(
        'Usage: node scripts/build-catalog-db.cjs [--cache-dir <dir>] [--base-db <path>] [--schema-json <path>] [--out <path>]'
      );
      process.exit(0);
    } else {
      throw new Error(`Unknown or incomplete argument: ${arg}`);
    }
  }
  return args;
}

// ---------------------------------------------------------------------------
// 2. Fail-Fast Room 2.json Schema Guard
// ---------------------------------------------------------------------------
function readCatalogIdentityHash(schemaJsonPath) {
  if (!fs.existsSync(schemaJsonPath)) {
    throw new Error(
      `Missing Room schema file: ${schemaJsonPath}\n` +
        'Run `.\\gradlew.bat :app:kspDebugKotlin --no-daemon` first to export CatalogDatabase/2.json.'
    );
  }
  let parsed;
  try {
    parsed = JSON.parse(fs.readFileSync(schemaJsonPath, 'utf8'));
  } catch (err) {
    throw new Error(
      `Failed to parse ${schemaJsonPath}: ${err.message}\n` +
        'Re-run `.\\gradlew.bat :app:kspDebugKotlin --no-daemon`.'
    );
  }
  const hash = parsed?.database?.identityHash;
  if (typeof hash !== 'string' || hash.trim().length === 0) {
    throw new Error(
      `Invalid or missing database.identityHash in ${schemaJsonPath}.\n` +
        'Re-run `.\\gradlew.bat :app:kspDebugKotlin --no-daemon`.'
    );
  }
  return hash.trim();
}

// ---------------------------------------------------------------------------
// 3. Minimal Pure-Node ZIP Reader (Central Directory + deflate/store)
// ---------------------------------------------------------------------------
function readFirstJsonFromZip(zipPath) {
  const buf = fs.readFileSync(zipPath);
  const minOffset = Math.max(0, buf.length - 65557);
  let eocdOffset = -1;
  for (let i = buf.length - 22; i >= minOffset; i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) {
      const commentLen = buf.readUInt16LE(i + 20);
      if (i + 22 + commentLen === buf.length) {
        eocdOffset = i;
        break;
      }
    }
  }
  if (eocdOffset === -1) {
    throw new Error(`Invalid ZIP (missing EOCD): ${zipPath}`);
  }

  const totalEntries = buf.readUInt16LE(eocdOffset + 10);
  const cdOffset = buf.readUInt32LE(eocdOffset + 16);

  let offset = cdOffset;
  for (let idx = 0; idx < totalEntries; idx++) {
    if (buf.readUInt32LE(offset) !== 0x02014b50) {
      throw new Error(`Invalid ZIP Central Directory signature in ${zipPath} at ${offset}`);
    }
    const compressionMethod = buf.readUInt16LE(offset + 10);
    const compressedSize = buf.readUInt32LE(offset + 20);
    const fileNameLen = buf.readUInt16LE(offset + 28);
    const extraLen = buf.readUInt16LE(offset + 30);
    const commentLen = buf.readUInt16LE(offset + 32);
    const localHeaderOffset = buf.readUInt32LE(offset + 42);
    const fileName = buf.toString('utf8', offset + 46, offset + 46 + fileNameLen);

    offset += 46 + fileNameLen + extraLen + commentLen;

    if (!fileName.toLowerCase().endsWith('.json') || fileName.endsWith('/')) {
      continue;
    }

    if (buf.readUInt32LE(localHeaderOffset) !== 0x04034b50) {
      throw new Error(`Invalid ZIP local file header in ${zipPath} at ${localHeaderOffset}`);
    }
    const lhNameLen = buf.readUInt16LE(localHeaderOffset + 26);
    const lhExtraLen = buf.readUInt16LE(localHeaderOffset + 28);
    const dataStart = localHeaderOffset + 30 + lhNameLen + lhExtraLen;
    const compressedSlice = buf.subarray(dataStart, dataStart + compressedSize);

    let uncompressed;
    if (compressionMethod === 0) {
      uncompressed = compressedSlice;
    } else if (compressionMethod === 8) {
      uncompressed = zlib.inflateRawSync(compressedSlice);
    } else {
      throw new Error(`Unsupported ZIP compression method ${compressionMethod} for ${fileName}`);
    }
    return JSON.parse(uncompressed.toString('utf8'));
  }

  throw new Error(`No .json file found inside ${zipPath}`);
}

// ---------------------------------------------------------------------------
// 4. Download Helper
// ---------------------------------------------------------------------------
async function ensureZipDownloaded(url, destPath) {
  if (fs.existsSync(destPath) && fs.statSync(destPath).size > 0) {
    console.log(`  Using cached ZIP: ${destPath}`);
    return;
  }
  console.log(`  Downloading ${url} ...`);
  const response = await fetch(url, {
    headers: { 'User-Agent': 'Kcalio-CatalogBuilder/2.0' },
  });
  if (!response.ok) {
    throw new Error(`HTTP ${response.status} ${response.statusText} fetching ${url}`);
  }
  const arrayBuffer = await response.arrayBuffer();
  fs.mkdirSync(path.dirname(destPath), { recursive: true });
  fs.writeFileSync(destPath, Buffer.from(arrayBuffer));
  console.log(`  Downloaded ${(arrayBuffer.byteLength / (1024 * 1024)).toFixed(2)} MB -> ${destPath}`);
}

// ---------------------------------------------------------------------------
// 5. Portion Unit Normalization & USDA Extraction
// ---------------------------------------------------------------------------
function stripNulAndTrim(value) {
  if (typeof value !== 'string') return '';
  return value.replace(/\u0000/g, '').trim();
}

function isValidNutritionValue(val) {
  return typeof val === 'number' && Number.isFinite(val) && val >= 0.0 && val <= MAX_DOMAIN_REAL;
}

function findNutrientAmount(foodNutrients, numbers, ids, { excludeKj = false } = {}) {
  for (const fn of foodNutrients) {
    if (!fn || typeof fn.amount !== 'number' || !Number.isFinite(fn.amount)) continue;
    const nutrient = fn.nutrient;
    if (!nutrient) continue;
    const num = nutrient.number != null ? String(nutrient.number).trim() : '';
    const nid = typeof nutrient.id === 'number' ? nutrient.id : null;
    if (!numbers.includes(num) && (nid == null || !ids.includes(nid))) continue;
    if (excludeKj && typeof nutrient.unitName === 'string' && nutrient.unitName.trim().toLowerCase() === 'kj') {
      continue;
    }
    return fn.amount;
  }
  return null;
}

const UNUSABLE_EXACT_TOKENS = new Set([
  'undetermined',
  'quantity not specified',
  'not specified',
  'nfs',
  'racc',
  'n/a',
  'none',
  'unknown',
  'ckd pr g',
  'paired cooked w',
  'guideline amount',
]);

function isUsableLabelToken(text) {
  if (!text) return false;
  const lower = text.toLowerCase().trim();
  if (!lower) return false;
  if (UNUSABLE_EXACT_TOKENS.has(lower)) return false;
  if (
    lower.startsWith('racc') ||
    lower.includes('quantity not specified') ||
    lower.includes('undetermined') ||
    lower.includes('not specified')
  ) {
    return false;
  }
  return true;
}

const UNIT_ALIASES = new Map([
  ['g', 'g'],
  ['gm', 'g'],
  ['gms', 'g'],
  ['gram', 'g'],
  ['grams', 'g'],
  ['gr', 'g'],
  ['oz', 'oz'],
  ['ozs', 'oz'],
  ['ounce', 'oz'],
  ['ounces', 'oz'],
  ['fl oz', 'fl oz'],
  ['fl. oz', 'fl oz'],
  ['fl. oz.', 'fl oz'],
  ['floz', 'fl oz'],
  ['fluid ounce', 'fl oz'],
  ['fluid ounces', 'fl oz'],
  ['ml', 'ml'],
  ['mls', 'ml'],
  ['milliliter', 'ml'],
  ['milliliters', 'ml'],
  ['millilitre', 'ml'],
  ['millilitres', 'ml'],
  ['l', 'liter'],
  ['liter', 'liter'],
  ['liters', 'liter'],
  ['litre', 'liter'],
  ['litres', 'liter'],
  ['tbsp', 'tbsp'],
  ['tbs', 'tbsp'],
  ['tbsps', 'tbsp'],
  ['tablespoon', 'tbsp'],
  ['tablespoons', 'tbsp'],
  ['tsp', 'tsp'],
  ['tsps', 'tsp'],
  ['teaspoon', 'tsp'],
  ['teaspoons', 'tsp'],
  ['cup', 'cup'],
  ['cups', 'cup'],
  ['c', 'cup'],
  ['pc', 'piece'],
  ['pcs', 'piece'],
  ['piece', 'piece'],
  ['pieces', 'piece'],
  ['each', 'piece'],
  ['ea', 'piece'],
  ['item', 'piece'],
  ['items', 'piece'],
  ['unit', 'piece'],
  ['units', 'piece'],
  ['slice', 'slice'],
  ['slices', 'slice'],
  ['slc', 'slice'],
  ['bowl', 'bowl'],
  ['bowls', 'bowl'],
  ['stick', 'stick'],
  ['sticks', 'stick'],
  ['serving', 'serving'],
  ['servings', 'serving'],
  ['svg', 'serving'],
  ['svgs', 'serving'],
  ['nlea serving', 'serving'],
  ['portion', 'serving'],
  ['portions', 'serving'],
  ['pack', 'pack'],
  ['packs', 'pack'],
  ['packet', 'pack'],
  ['packets', 'pack'],
  ['package', 'pack'],
  ['packages', 'pack'],
  ['pkg', 'pack'],
  ['pkgs', 'pack'],
  ['bar', 'bar'],
  ['bars', 'bar'],
  ['can', 'can'],
  ['cans', 'can'],
  ['bottle', 'bottle'],
  ['bottles', 'bottle'],
  ['btl', 'bottle'],
  ['sandwich', 'sandwich'],
  ['sandwiches', 'sandwich'],
  ['burger', 'burger'],
  ['burgers', 'burger'],
  ['pie', 'pie'],
  ['pies', 'pie'],
  ['scoop', 'scoop'],
  ['scoops', 'scoop'],
  ['whole', 'whole'],
  ['lb', 'lb'],
  ['lbs', 'lb'],
  ['pound', 'lb'],
  ['pounds', 'lb'],
  ['jar', 'jar'],
  ['jars', 'jar'],
  ['fillet', 'fillet'],
  ['fillets', 'fillet'],
  ['steak', 'steak'],
  ['steaks', 'steak'],
  ['roast', 'roast'],
  ['roasts', 'roast'],
  ['chop', 'chop'],
  ['chops', 'chop'],
  ['link', 'link'],
  ['links', 'link'],
  ['patty', 'patty'],
  ['patties', 'patty'],
  ['roll', 'roll'],
  ['rolls', 'roll'],
  ['cracker', 'cracker'],
  ['crackers', 'cracker'],
  ['cookie', 'cookie'],
  ['cookies', 'cookie'],
  ['waffle', 'waffle'],
  ['waffles', 'waffle'],
  ['pancake', 'pancake'],
  ['pancakes', 'pancake'],
  ['muffin', 'muffin'],
  ['muffins', 'muffin'],
  ['egg', 'egg'],
  ['eggs', 'egg'],
  ['loaf', 'loaf'],
  ['loaves', 'loaf'],
  ['bagel', 'bagel'],
  ['bagels', 'bagel'],
  ['tortilla', 'tortilla'],
  ['tortillas', 'tortilla'],
  ['spear', 'spear'],
  ['spears', 'spear'],
  ['wedge', 'wedge'],
  ['wedges', 'wedge'],
  ['clove', 'clove'],
  ['cloves', 'clove'],
  ['stalk', 'stalk'],
  ['stalks', 'stalk'],
  ['sprig', 'sprig'],
  ['sprigs', 'sprig'],
  ['leaf', 'leaf'],
  ['leaves', 'leaf'],
  ['bunch', 'bunch'],
  ['bunches', 'bunch'],
  ['head', 'head'],
  ['heads', 'head'],
  ['ear', 'ear'],
  ['ears', 'ear'],
  ['quart', 'quart'],
  ['quarts', 'quart'],
  ['qt', 'quart'],
  ['qts', 'quart'],
  ['pint', 'pint'],
  ['pints', 'pint'],
  ['pt', 'pint'],
  ['pts', 'pint'],
  ['gallon', 'gallon'],
  ['gallons', 'gallon'],
  ['gal', 'gallon'],
  ['container', 'container'],
  ['containers', 'container'],
  ['pouch', 'pouch'],
  ['pouches', 'pouch'],
  ['box', 'box'],
  ['boxes', 'box'],
  ['bag', 'bag'],
  ['bags', 'bag'],
  ['cube', 'cube'],
  ['cubes', 'cube'],
  ['strip', 'strip'],
  ['strips', 'strip'],
  ['breast', 'breast'],
  ['breasts', 'breast'],
  ['thigh', 'thigh'],
  ['thighs', 'thigh'],
  ['wing', 'wing'],
  ['wings', 'wing'],
  ['drumstick', 'drumstick'],
  ['drumsticks', 'drumstick'],
  ['leg', 'leg'],
  ['legs', 'leg'],
  ['fruit', 'fruit'],
  ['fruits', 'fruit'],
  ['tomatoes', 'tomato'],
  ['cakes', 'cake'],
  ['twists', 'twist'],
  ['biscuits', 'biscuit'],
  ['chips', 'chip'],
  ['pretzels', 'pretzel'],
  ['nuggets', 'nugget'],
  ['tenders', 'tender'],
  ['olives', 'olive'],
  ['olive', 'olive'],
  ['order', 'order'],
  ['orders', 'order'],
  ['onions', 'onion'],
  ['onion', 'onion'],
  ['bananas', 'banana'],
  ['banana', 'banana'],
  ['lemons', 'lemon'],
  ['lemon', 'lemon'],
  ['ribs', 'rib'],
  ['rib', 'rib'],
  ['plates', 'plate'],
  ['plate', 'plate'],
  ['meals', 'meal'],
  ['meal', 'meal'],
  ['glasses', 'glass'],
  ['glass', 'glass'],
  ['mugs', 'mug'],
  ['mug', 'mug'],
  ['pecho', 'pecho'],
  ['paa', 'paa'],
  ['siopao', 'siopao'],
  ['hotdog', 'hotdog'],
  ['hotdogs', 'hotdog'],
  ['lauriat', 'lauriat'],
  ['fish', 'fish'],
  // Irregulars, plurals & USDA unit cleanups
  ['anchovy', 'anchovy'],
  ['anchovies', 'anchovy'],
  ['berry', 'berry'],
  ['berries', 'berry'],
  ['raspberry', 'raspberry'],
  ['raspberries', 'raspberry'],
  ['strawberry', 'strawberry'],
  ['strawberries', 'strawberry'],
  ['blueberry', 'blueberry'],
  ['blueberries', 'blueberry'],
  ['blackberry', 'blackberry'],
  ['blackberries', 'blackberry'],
  ['cranberry', 'cranberry'],
  ['cranberries', 'cranberry'],
  ['cherry', 'cherry'],
  ['cherries', 'cherry'],
  ['half', 'half'],
  ['halves', 'half'],
  ['fry', 'fry'],
  ['fries', 'fry'],
  ['bean', 'bean'],
  ['beans', 'bean'],
  ['beet', 'beet'],
  ['beets', 'beet'],
  ['nut', 'nut'],
  ['nuts', 'nut'],
  ['grape', 'grape'],
  ['grapes', 'grape'],
  ['raisin', 'raisin'],
  ['raisins', 'raisin'],
  ['mushroom', 'mushroom'],
  ['mushrooms', 'mushroom'],
  ['ring', 'ring'],
  ['rings', 'ring'],
  ['seed', 'seed'],
  ['seeds', 'seed'],
  ['sheet', 'sheet'],
  ['sheets', 'sheet'],
  ['wafer', 'wafer'],
  ['wafers', 'wafer'],
  ['hotcake', 'hotcake'],
  ['hotcakes', 'hotcake'],
  ['gummy bear', 'gummy bear'],
  ['gummy bears', 'gummy bear'],
  ['gummy worm', 'gummy worm'],
  ['gummy worms', 'gummy worm'],
  ['gummy dinosaur', 'gummy dinosaur'],
  ['gummy dinosaurs', 'gummy dinosaur'],
  ['cantaloupe ball', 'cantaloupe ball'],
  ['cantaloupe balls', 'cantaloupe ball'],
  ['honeydew ball', 'honeydew ball'],
  ['honeydew balls', 'honeydew ball'],
  ['watermelon ball', 'watermelon ball'],
  ['watermelon balls', 'watermelon ball'],
  ['pea pod', 'pea pod'],
  ['pea pods', 'pea pod'],
  ['pod', 'pod'],
  ['pods', 'pod'],
  ['floweret', 'floweret'],
  ['flowerets', 'floweret'],
  ['crumble', 'crumble'],
  ['crumbles', 'crumble'],
  ['miniature', 'miniature'],
  ['miniatures', 'miniature'],
  ['saltine', 'saltine'],
  ['saltines', 'saltine'],
  ['sardine', 'sardine'],
  ['sardines', 'sardine'],
  ['sausage', 'sausage'],
  ['sausages', 'sausage'],
  ['sprout', 'sprout'],
  ['sprouts', 'sprout'],
  ['triscuit', 'triscuit'],
  ['triscuits', 'triscuit'],
  ['triscuit bit', 'triscuit bit'],
  ['triscuit bits', 'triscuit bit'],
  ['waterchestnut', 'waterchestnut'],
  ['waterchestnuts', 'waterchestnut'],
  ["butterfinger bb's", 'butterfinger bb'],
  ['butterfinger bb', 'butterfinger bb'],
  ['chiclet', 'chiclet'],
  ['chiclets', 'chiclet'],
  ['donette', 'donette'],
  ['donettes', 'donette'],
  ['gumdrop', 'gumdrop'],
  ['gumdrops', 'gumdrop'],
  ['puff', 'puff'],
  ['puffs', 'puff'],
  ['kernel', 'kernel'],
  ['kernels', 'kernel'],
  ['cap', 'cap'],
  ['caps', 'cap'],
  ['block', 'block'],
  ['blocks', 'block'],
  ['crispy crown', 'crispy crown'],
  ['crispy crowns', 'crispy crown'],
  ['giblet', 'giblet'],
  ['giblets', 'giblet'],
  ['pattie', 'patty'],
  ['scope', 'scoop'],
  ['dish', 'dish'],
  ['dishes', 'dish'],
  ['potato', 'potato'],
  ['potatoes', 'potato'],
  ['mango', 'mango'],
  ['mangoes', 'mango'],
  ['avocado', 'avocado'],
  ['avocadoes', 'avocado'],
  ['knife', 'knife'],
  ['knives', 'knife'],
  ['calf', 'calf'],
  ['calves', 'calf'],
  ['shelf', 'shelf'],
  ['shelves', 'shelf'],
  ['sheaf', 'sheaf'],
  ['sheaves', 'sheaf'],
  ['brownie', 'brownie'],
  ['brownies', 'brownie'],
  ['smoothie', 'smoothie'],
  ['smoothies', 'smoothie'],
  ['veggie', 'veggie'],
  ['veggies', 'veggie'],
  ['hoagie', 'hoagie'],
  ['hoagies', 'hoagie'],
  ['piggie', 'piggie'],
  ['piggies', 'piggie'],
  ['calorie', 'calorie'],
  ['calories', 'calorie'],
  ['shoe', 'shoe'],
  ['shoes', 'shoe'],
  ['canoe', 'canoe'],
  ['canoes', 'canoe'],
  ['toe', 'toe'],
  ['toes', 'toe'],
  ['crackers square', 'cracker square'],
  ['cracker square', 'cracker square'],
  ['prunes with liquid', 'prune with liquid'],
  ['prune with liquid', 'prune with liquid'],
  ['wafers mini wafers', 'mini wafer'],
]);

const INVARIANT_PLURAL_WORDS = new Set(['kids', 'species', 'series']);

function singularizeWord(word) {
  if (!word) return '';
  if (UNIT_ALIASES.has(word)) return UNIT_ALIASES.get(word);
  if (word.length <= 3) return word;
  if (INVARIANT_PLURAL_WORDS.has(word)) return word;
  if (/(?:ss|us|is|'s)$/i.test(word)) return word;
  if (word.endsWith('ies') && word.length > 4 && !/[aeiou]ies$/.test(word)) {
    return word.slice(0, -3) + 'y';
  }
  if (/(?:[aeou]l|ea)ves$/.test(word) && word.length > 4) {
    return word.slice(0, -3) + 'f';
  }
  if (word.endsWith('oes') && word.length > 4) {
    return word.slice(0, -2);
  }
  if (/(?:ch|sh|x|z|ss)es$/.test(word) && word.length > 4) {
    return word.slice(0, -2);
  }
  if (word.endsWith('s')) {
    return word.slice(0, -1);
  }
  return word;
}

function normalizeUnitLabel(raw) {
  let s = stripNulAndTrim(raw).replace(/\s+/g, ' ');
  if (!s) return '';
  if (s === 'T') return 'tbsp';
  if (s === 't') return 'tsp';
  s = s.toLowerCase();
  if (UNIT_ALIASES.has(s)) return UNIT_ALIASES.get(s);

  if (s.endsWith(' with liquid')) {
    const prefix = s.slice(0, -' with liquid'.length).trim();
    const parts = prefix.split(' ');
    parts[parts.length - 1] = singularizeWord(parts[parts.length - 1]);
    const joined = `${parts.join(' ')} with liquid`;
    return UNIT_ALIASES.get(joined) || joined;
  }

  const parts = s.split(' ');
  const lastIdx = parts.length - 1;
  parts[lastIdx] = singularizeWord(parts[lastIdx]);
  const singularized = parts.join(' ');
  return UNIT_ALIASES.get(singularized) || singularized;
}

function parseUnitAndQuantity(rawText, rawAmount) {
  let s = stripNulAndTrim(rawText);
  if (!isUsableLabelToken(s)) return null;

  // Strip closed parentheticals, unclosed '(' tails, and comma-delimited prep/refuse suffixes
  s = s.replace(/\([^)]*\)/g, ' ');
  s = s.replace(/\([^)]*$/g, ' ');
  const commaIdx = s.indexOf(',');
  if (commaIdx !== -1) s = s.slice(0, commaIdx);
  s = s.replace(/\s+/g, ' ').trim();
  if (!s) return null;

  // Recognize gram-masquerading serving labels like "grams 1 serving" (USDA 173864)
  const gramsServingMatch = s.match(/^grams?\s+(\d+(?:\.\d+)?)\s+(serving|servings|svg|svgs)$/i);
  if (gramsServingMatch) {
    const servingQty = Number(gramsServingMatch[1]);
    const finalServingQty =
      Number.isFinite(servingQty) && servingQty > 0.0 && servingQty <= MAX_DOMAIN_REAL
        ? servingQty
        : 1.0;
    return { unitLabel: 'serving', defaultQuantity: finalServingQty };
  }

  let qty = rawAmount;
  const leadFrac = s.match(/^(\d+)\s*\/\s*(\d+)\s+(.+)$/);
  if (leadFrac) {
    const num = Number(leadFrac[1]) / Number(leadFrac[2]);
    if (qty == null && Number.isFinite(num) && num > 0) qty = num;
    s = leadFrac[3].trim();
  } else {
    const leadNum = s.match(/^(\d+(?:\.\d+)?)\s+(.+)$/);
    if (leadNum) {
      const num = Number(leadNum[1]);
      if (qty == null && Number.isFinite(num) && num > 0) qty = num;
      s = leadNum[2].trim();
    }
  }

  // Clean noisy USDA prefixes/suffixes and duplicate words
  s = s.replace(/^each\s+/i, '');
  s = s.replace(/^(\S+)\s+\1\b\s*/i, '$1 ');
  s = s.replace(/^wafers?\s+mini\s+wafers?$/i, 'mini wafer');
  s = s.replace(/^cookie\s+\d+\s+(pre-sliced|rolled)\s+cookie\s+dough$/i, '$1 cookie');
  s = s.replace(/\s+dough\s+for\s+\d*\s*rolled\s+cookie$/i, '');
  s = s.replace(/\s+\d+(?:\.\d+)?\s+[a-z]+\s*=\s*.*$/i, '');
  s = s.replace(/\s+\d+(?:\.\d+)?\s+servings?$/i, '');
  s = s.replace(/\s+(?:(?:ghirardelli|hershey's)\s+)?(?:label\s+\d{4}|\d{4}\s+label)$/i, '');
  s = s.replace(/\s+regular\s+size\s+biscuit$/i, '');
  s = s.replace(/\s+1\/6\s+of\s+the\s+loaf$/i, '');
  s = s.replace(/^jigger\s+\d+(?:\.\d+)?\s*fl\s+oz$/i, 'jigger');

  // Strip noisy USDA descriptors/yield tails
  s = s.replace(/\s+(without refuse|without pits|as purchased|yields|boneless|1 nlea serving|1 pie)\b.*$/i, '');
  s = s.replace(/\s+\d+(?:\.\d+)?\s*oz$/i, '');
  s = s.replace(/^nlea\s+serving$/i, 'serving');
  s = s.replace(
    /^(cup|cups|tbsp|tsp|oz|fl oz|serving|piece|pieces|unit|slice|slices|pack|package|jar|can|bottle|link|links|fruit|chop|roast|steak|rib|wedge|pint|lemon)\b.*$/i,
    '$1'
  );

  const norm = normalizeUnitLabel(s);
  if (!isUsableLabelToken(norm) || norm === 'g') return null;
  if (/^\d+(?:\.\d+)?$/.test(norm)) return null;
  if (norm.length > 32) return null;

  const finalQty =
    typeof qty === 'number' && Number.isFinite(qty) && qty > 0.0 && qty <= MAX_DOMAIN_REAL
      ? qty
      : 1.0;
  return { unitLabel: norm, defaultQuantity: finalQty };
}

function extractUsdaPortions(foodPortions) {
  if (!Array.isArray(foodPortions) || foodPortions.length === 0) {
    return [];
  }

  const indexed = foodPortions
    .map((p, idx) => ({ p, idx }))
    .filter(
      ({ p }) =>
        p &&
        typeof p.gramWeight === 'number' &&
        Number.isFinite(p.gramWeight) &&
        p.gramWeight >= 0.1 &&
        p.gramWeight <= MAX_DOMAIN_REAL
    )
    .sort((a, b) => {
      const sa =
        typeof a.p.sequenceNumber === 'number' && Number.isFinite(a.p.sequenceNumber)
          ? a.p.sequenceNumber
          : Number.MAX_SAFE_INTEGER;
      const sb =
        typeof b.p.sequenceNumber === 'number' && Number.isFinite(b.p.sequenceNumber)
          ? b.p.sequenceNumber
          : Number.MAX_SAFE_INTEGER;
      return sa !== sb ? sa - sb : a.idx - b.idx;
    });

  const portions = [];
  const seenUnits = new Set();

  for (const { p } of indexed) {
    const rawAmount =
      typeof p.amount === 'number' &&
      Number.isFinite(p.amount) &&
      p.amount > 0.0 &&
      p.amount <= MAX_DOMAIN_REAL
        ? p.amount
        : null;

    const abbr = stripNulAndTrim(p.measureUnit?.abbreviation);
    const unitName = stripNulAndTrim(p.measureUnit?.name);
    const modifier = stripNulAndTrim(p.modifier);
    const desc = stripNulAndTrim(p.portionDescription);

    if (abbr.toLowerCase() === 'racc' || unitName.toLowerCase() === 'racc') {
      continue;
    }

    let parsed = null;
    if (isUsableLabelToken(abbr)) parsed = parseUnitAndQuantity(abbr, rawAmount);
    if (!parsed && isUsableLabelToken(unitName)) parsed = parseUnitAndQuantity(unitName, rawAmount);
    if (!parsed && isUsableLabelToken(modifier)) parsed = parseUnitAndQuantity(modifier, rawAmount);
    if (!parsed && isUsableLabelToken(desc)) parsed = parseUnitAndQuantity(desc, rawAmount);

    if (!parsed) continue;

    const gramsPerUnit = p.gramWeight / parsed.defaultQuantity;
    if (!Number.isFinite(gramsPerUnit) || gramsPerUnit < 0.1 || gramsPerUnit > MAX_DOMAIN_REAL) {
      continue;
    }

    const key = parsed.unitLabel.toLowerCase();
    if (seenUnits.has(key)) continue;
    seenUnits.add(key);

    portions.push({
      unitLabel: parsed.unitLabel,
      gramsPerUnit,
      defaultQuantity: parsed.defaultQuantity,
      sortOrder: portions.length,
    });
  }

  return portions;
}

function parseUsdaFood(rawFood) {
  if (!rawFood || typeof rawFood !== 'object') return null;
  const fdcId = rawFood.fdcId;
  if (!Number.isInteger(fdcId) || fdcId <= 0) return null;

  const name = stripNulAndTrim(rawFood.description);
  if (name.length === 0) return null;

  const brand = stripNulAndTrim(rawFood.foodCategory?.description);
  const nutrients = Array.isArray(rawFood.foodNutrients) ? rawFood.foodNutrients : [];

  const rawProtein = findNutrientAmount(nutrients, ['203'], [1003]);
  const rawFat204 = findNutrientAmount(nutrients, ['204'], [1004]);
  const rawFat = rawFat204 !== null ? rawFat204 : findNutrientAmount(nutrients, ['298'], [1085]);
  const rawCarbs = findNutrientAmount(nutrients, ['205'], [1005]);

  const protein = rawProtein !== null ? rawProtein : 0.0;
  const fat = rawFat !== null ? rawFat : 0.0;
  const carbs = rawCarbs !== null ? rawCarbs : 0.0;

  let kcal = findNutrientAmount(nutrients, ['208'], [1008], { excludeKj: true });
  if (kcal === null) {
    kcal = findNutrientAmount(nutrients, ['958'], [2048], { excludeKj: true });
  }
  if (kcal === null) {
    kcal = findNutrientAmount(nutrients, ['957'], [2047], { excludeKj: true });
  }
  if (kcal === null) {
    const hasAnyMacro = rawProtein !== null || rawFat !== null || rawCarbs !== null;
    if (!hasAnyMacro) return null;
    kcal = 4.0 * protein + 4.0 * carbs + 9.0 * fat;
  }

  if (
    !isValidNutritionValue(kcal) ||
    !isValidNutritionValue(protein) ||
    !isValidNutritionValue(carbs) ||
    !isValidNutritionValue(fat)
  ) {
    return null;
  }

  const portions = extractUsdaPortions(rawFood.foodPortions);

  return {
    id: fdcId,
    name,
    brand,
    kcalPer100g: kcal,
    proteinPer100g: protein,
    carbsPer100g: carbs,
    fatPer100g: fat,
    portions,
  };
}

function extractFoodArray(datasetObj) {
  if (Array.isArray(datasetObj)) return datasetObj;
  if (datasetObj && typeof datasetObj === 'object') {
    if (Array.isArray(datasetObj.FoundationFoods)) return datasetObj.FoundationFoods;
    if (Array.isArray(datasetObj.SRLegacyFoods)) return datasetObj.SRLegacyFoods;
    for (const val of Object.values(datasetObj)) {
      if (Array.isArray(val)) return val;
    }
  }
  throw new Error('Unexpected USDA JSON dataset structure: no food array found.');
}

// ---------------------------------------------------------------------------
// 6. Verbatim v2 DDL & Domain Audits (database-schema.md §4.4, §6.2)
// ---------------------------------------------------------------------------
const CATALOG_DDL = `
PRAGMA journal_mode = DELETE;

CREATE TABLE IF NOT EXISTS \`catalog_foods\` (
    \`id\` INTEGER NOT NULL,
    \`name\` TEXT NOT NULL COLLATE NOCASE,
    \`brand\` TEXT NOT NULL DEFAULT '',
    \`kcal_per_100g\` REAL NOT NULL,
    \`protein_per_100g\` REAL NOT NULL,
    \`carbs_per_100g\` REAL NOT NULL,
    \`fat_per_100g\` REAL NOT NULL,
    PRIMARY KEY(\`id\`)
);

CREATE INDEX IF NOT EXISTS \`idx_catalog_foods_name\`
    ON \`catalog_foods\` (\`name\`);

CREATE TABLE IF NOT EXISTS \`catalog_food_portions\` (
    \`id\` INTEGER NOT NULL,
    \`catalog_food_id\` INTEGER NOT NULL,
    \`unit_label\` TEXT NOT NULL,
    \`grams_per_unit\` REAL NOT NULL,
    \`default_quantity\` REAL NOT NULL DEFAULT 1.0,
    \`sort_order\` INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY(\`id\`),
    FOREIGN KEY(\`catalog_food_id\`) REFERENCES \`catalog_foods\`(\`id\`) ON UPDATE NO ACTION ON DELETE CASCADE
);

CREATE UNIQUE INDEX IF NOT EXISTS \`idx_catalog_food_portions_food_sort\`
    ON \`catalog_food_portions\` (\`catalog_food_id\`, \`sort_order\`);

CREATE VIRTUAL TABLE IF NOT EXISTS \`catalog_foods_fts\` USING FTS5(
    \`name\`,
    \`brand\`,
    tokenize=\`unicode61 remove_diacritics 2\`,
    content=\`catalog_foods\`,
    content_rowid=\`id\`
);
`;

const CATALOG_FOODS_DOMAIN_AUDIT_SQL = `
SELECT id FROM catalog_foods WHERE (
    typeof(id) = 'integer' AND id > 0
    AND typeof(name) = 'text' AND length(trim(name, char(9, 10, 11, 12, 13, 32))) > 0
    AND typeof(brand) = 'text'
    AND typeof(kcal_per_100g) IN ('integer', 'real') AND kcal_per_100g != 9e999 AND kcal_per_100g != -9e999 AND kcal_per_100g >= 0.0 AND kcal_per_100g <= 1e9
    AND typeof(protein_per_100g) IN ('integer', 'real') AND protein_per_100g != 9e999 AND protein_per_100g != -9e999 AND protein_per_100g >= 0.0 AND protein_per_100g <= 1e9
    AND typeof(carbs_per_100g) IN ('integer', 'real') AND carbs_per_100g != 9e999 AND carbs_per_100g != -9e999 AND carbs_per_100g >= 0.0 AND carbs_per_100g <= 1e9
    AND typeof(fat_per_100g) IN ('integer', 'real') AND fat_per_100g != 9e999 AND fat_per_100g != -9e999 AND fat_per_100g >= 0.0 AND fat_per_100g <= 1e9
) IS NOT 1;
`;

const CATALOG_PORTIONS_DOMAIN_AUDIT_SQL = `
SELECT id FROM catalog_food_portions WHERE (
    typeof(id) = 'integer' AND id > 0
    AND typeof(catalog_food_id) = 'integer' AND catalog_food_id > 0
    AND typeof(unit_label) = 'text' AND length(trim(unit_label, char(9, 10, 11, 12, 13, 32))) > 0
    AND lower(trim(unit_label, char(9, 10, 11, 12, 13, 32))) != 'g'
    AND typeof(grams_per_unit) IN ('integer', 'real') AND grams_per_unit != 9e999 AND grams_per_unit != -9e999 AND grams_per_unit >= 0.1 AND grams_per_unit <= 1e9
    AND typeof(default_quantity) IN ('integer', 'real') AND default_quantity != 9e999 AND default_quantity != -9e999 AND default_quantity > 0.0 AND default_quantity <= 1e9
    AND typeof(sort_order) = 'integer' AND sort_order >= 0
) IS NOT 1;
`;

function removeSidecars(dbPath) {
  for (const suffix of ['-wal', '-shm', '-journal']) {
    const p = dbPath + suffix;
    if (fs.existsSync(p)) {
      fs.rmSync(p, { force: true });
    }
  }
}

function normalizeAndValidatePortionsList(rawPortions, contextName) {
  const result = [];
  const seenUnits = new Set();
  for (const p of rawPortions) {
    assert.ok(p && typeof p === 'object', `Invalid portion object for ${contextName}`);
    const unitRaw = stripNulAndTrim(p.unitLabel);
    const unitLabel = normalizeUnitLabel(unitRaw);
    assert.ok(unitLabel.length > 0, `Blank unitLabel for ${contextName}`);
    assert.notEqual(unitLabel.toLowerCase(), 'g', `Forbidden 'g' unitLabel in portions for ${contextName}`);
    assert.ok(
      typeof p.gramsPerUnit === 'number' &&
        Number.isFinite(p.gramsPerUnit) &&
        p.gramsPerUnit >= 0.1 &&
        p.gramsPerUnit <= MAX_DOMAIN_REAL,
      `Invalid gramsPerUnit (${p.gramsPerUnit}) for ${contextName} (${unitLabel})`
    );
    const defaultQuantity = p.defaultQuantity == null ? 1.0 : p.defaultQuantity;
    assert.ok(
      typeof defaultQuantity === 'number' &&
        Number.isFinite(defaultQuantity) &&
        defaultQuantity > 0.0 &&
        defaultQuantity <= MAX_DOMAIN_REAL,
      `Invalid defaultQuantity (${defaultQuantity}) for ${contextName} (${unitLabel})`
    );
    const key = unitLabel.toLowerCase();
    if (seenUnits.has(key)) continue;
    seenUnits.add(key);
    result.push({
      unitLabel,
      gramsPerUnit: p.gramsPerUnit,
      defaultQuantity,
      sortOrder: result.length,
    });
  }
  return result;
}

function deriveFallbackPortionsFromLabel(label, totalGrams) {
  const cleaned = stripNulAndTrim(label);
  if (!cleaned) return [];
  if (/^\d+(?:\.\d+)?\s*g$/i.test(cleaned)) return [];
  if (typeof totalGrams !== 'number' || !Number.isFinite(totalGrams) || totalGrams < 0.1 || totalGrams > MAX_DOMAIN_REAL) {
    return [];
  }
  const parsed = parseUnitAndQuantity(cleaned, null);
  if (!parsed) return [];
  const gramsPerUnit = totalGrams / parsed.defaultQuantity;
  if (!Number.isFinite(gramsPerUnit) || gramsPerUnit < 0.1 || gramsPerUnit > MAX_DOMAIN_REAL) {
    return [];
  }
  return [
    {
      unitLabel: parsed.unitLabel,
      gramsPerUnit,
      defaultQuantity: parsed.defaultQuantity,
      sortOrder: 0,
    },
  ];
}

function loadCuratedPhilippineFoods() {
  if (!fs.existsSync(PHILIPPINE_FOODS_JSON_PATH)) {
    throw new Error(`Missing curated Philippine foods dataset: ${PHILIPPINE_FOODS_JSON_PATH}`);
  }
  const rawList = JSON.parse(fs.readFileSync(PHILIPPINE_FOODS_JSON_PATH, 'utf8'));
  assert.ok(Array.isArray(rawList) && rawList.length > 0, 'philippine-foods.json must be a non-empty array');

  const seenIds = new Set();
  const parsed = [];
  for (const item of rawList) {
    assert.ok(Number.isInteger(item.id) && item.id >= CURATED_ID_MIN, `Invalid curated food ID: ${item.id}`);
    assert.ok(!seenIds.has(item.id), `Duplicate curated food ID: ${item.id}`);
    seenIds.add(item.id);

    const name = stripNulAndTrim(item.name);
    const brand = stripNulAndTrim(item.brand);
    assert.ok(name.length > 0, `Empty name for curated food ID ${item.id}`);
    assert.ok(isValidNutritionValue(item.kcalPer100g), `Invalid kcal for ${name}`);
    assert.ok(isValidNutritionValue(item.proteinPer100g), `Invalid protein for ${name}`);
    assert.ok(isValidNutritionValue(item.carbsPer100g), `Invalid carbs for ${name}`);
    assert.ok(isValidNutritionValue(item.fatPer100g), `Invalid fat for ${name}`);

    let portions;
    if (Array.isArray(item.portions) && item.portions.length > 0) {
      portions = normalizeAndValidatePortionsList(item.portions, `${item.id} (${name})`);
    } else {
      portions = deriveFallbackPortionsFromLabel(item.defaultServingLabel, item.defaultServingGrams);
    }

    parsed.push({
      id: item.id,
      name,
      brand,
      kcalPer100g: item.kcalPer100g,
      proteinPer100g: item.proteinPer100g,
      carbsPer100g: item.carbsPer100g,
      fatPer100g: item.fatPer100g,
      portions,
    });
  }
  return parsed;
}

function loadBaseUsdaFoodsFromDb(baseDbPath) {
  assert.ok(fs.existsSync(baseDbPath), `Base catalog DB not found: ${baseDbPath}`);
  const db = new DatabaseSync(baseDbPath, { readOnly: true });
  try {
    const hasPortionsTable = Boolean(
      db
        .prepare("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'catalog_food_portions'")
        .get()
    );

    if (hasPortionsTable) {
      const foodRows = db
        .prepare(
          `SELECT id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g
           FROM catalog_foods
           WHERE id < ?
           ORDER BY id ASC`
        )
        .all(CURATED_ID_MIN);

      const portionRows = db
        .prepare(
          `SELECT catalog_food_id, unit_label, grams_per_unit, default_quantity, sort_order
           FROM catalog_food_portions
           WHERE catalog_food_id < ?
           ORDER BY catalog_food_id ASC, sort_order ASC`
        )
        .all(CURATED_ID_MIN);

      const portionsByFood = new Map();
      for (const p of portionRows) {
        const totalGrams = p.grams_per_unit * p.default_quantity;
        if (!Number.isFinite(totalGrams) || totalGrams < 0.1 || totalGrams > MAX_DOMAIN_REAL) {
          continue;
        }
        const parsed = parseUnitAndQuantity(p.unit_label, p.default_quantity);
        if (!parsed) continue;
        const gramsPerUnit = totalGrams / parsed.defaultQuantity;
        if (!Number.isFinite(gramsPerUnit) || gramsPerUnit < 0.1 || gramsPerUnit > MAX_DOMAIN_REAL) {
          continue;
        }
        if (!portionsByFood.has(p.catalog_food_id)) {
          portionsByFood.set(p.catalog_food_id, []);
        }
        portionsByFood.get(p.catalog_food_id).push({
          unitLabel: parsed.unitLabel,
          gramsPerUnit,
          defaultQuantity: parsed.defaultQuantity,
        });
      }

      return foodRows.map((row) => ({
        id: row.id,
        name: row.name,
        brand: row.brand,
        kcalPer100g: row.kcal_per_100g,
        proteinPer100g: row.protein_per_100g,
        carbsPer100g: row.carbs_per_100g,
        fatPer100g: row.fat_per_100g,
        portions: normalizeAndValidatePortionsList(
          portionsByFood.get(row.id) || [],
          `base-db v2 food ${row.id}`
        ),
      }));
    }

    // Legacy v1 base-db fallback
    const rows = db
      .prepare(
        `SELECT id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g,
                default_serving_label, default_serving_grams
         FROM catalog_foods
         WHERE id < ?
         ORDER BY id ASC`
      )
      .all(CURATED_ID_MIN);

    return rows.map((row) => ({
      id: row.id,
      name: row.name,
      brand: row.brand,
      kcalPer100g: row.kcal_per_100g,
      proteinPer100g: row.protein_per_100g,
      carbsPer100g: row.carbs_per_100g,
      fatPer100g: row.fat_per_100g,
      portions: deriveFallbackPortionsFromLabel(row.default_serving_label, row.default_serving_grams),
    }));
  } finally {
    db.close();
  }
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  const identityHash = readCatalogIdentityHash(args.schemaJsonPath);
  console.log(`Read CatalogDatabase v2 identityHash: ${identityHash}`);

  let tempWorkDir = null;
  const byFdcId = new Map();

  try {
    if (args.baseDbPath) {
      console.log(`Loading existing USDA base foods from ${args.baseDbPath} ...`);
      const baseFoods = loadBaseUsdaFoodsFromDb(args.baseDbPath);
      for (const food of baseFoods) {
        byFdcId.set(food.id, food);
      }
      console.log(`  Base USDA foods loaded: ${baseFoods.length}`);
    } else {
      const zipDir =
        args.cacheDir || (tempWorkDir = fs.mkdtempSync(path.join(os.tmpdir(), 'kcalio-usda-')));
      const foundationZipPath = path.join(zipDir, FOUNDATION_ZIP_NAME);
      const srLegacyZipPath = path.join(zipDir, SR_LEGACY_ZIP_NAME);

      await ensureZipDownloaded(FOUNDATION_URL, foundationZipPath);
      await ensureZipDownloaded(SR_LEGACY_URL, srLegacyZipPath);

      console.log('Parsing USDA datasets...');

      const foundationRaw = extractFoodArray(readFirstJsonFromZip(foundationZipPath));
      let foundationParsed = 0;
      for (const raw of foundationRaw) {
        const parsed = parseUsdaFood(raw);
        if (parsed && !byFdcId.has(parsed.id)) {
          byFdcId.set(parsed.id, parsed);
          foundationParsed++;
        }
      }
      console.log(`  Foundation Foods: ${foundationParsed} / ${foundationRaw.length} entries accepted`);

      const srLegacyRaw = extractFoodArray(readFirstJsonFromZip(srLegacyZipPath));
      let srLegacyParsed = 0;
      let srLegacySkippedCollision = 0;
      for (const raw of srLegacyRaw) {
        const parsed = parseUsdaFood(raw);
        if (!parsed) continue;
        if (byFdcId.has(parsed.id)) {
          srLegacySkippedCollision++;
          continue;
        }
        byFdcId.set(parsed.id, parsed);
        srLegacyParsed++;
      }
      console.log(
        `  SR Legacy Foods:  ${srLegacyParsed} / ${srLegacyRaw.length} entries accepted (${srLegacySkippedCollision} Foundation collisions preserved)`
      );
    }

    const philippineFoods = loadCuratedPhilippineFoods();
    for (const food of philippineFoods) {
      assert.ok(!byFdcId.has(food.id), `Curated Philippine food ID ${food.id} collided with USDA ID`);
      byFdcId.set(food.id, food);
    }
    console.log(`  Curated Philippine foods added: ${philippineFoods.length}`);
    console.log(`  Total merged catalog foods: ${byFdcId.size}`);
    assert.ok(byFdcId.size > 7000, `Expected > 7000 catalog foods, got ${byFdcId.size}`);

    // Build database in staging file in temp dir first, then atomically replace target
    const buildDir = fs.mkdtempSync(path.join(os.tmpdir(), 'kcalio-catalog-build-'));
    try {
      const stagingDbPath = path.join(buildDir, 'catalog.db');
      const db = new DatabaseSync(stagingDbPath);
      let totalPortionsInserted = 0;
      try {
        db.exec('PRAGMA foreign_keys = ON;');
        db.exec(CATALOG_DDL);

        db.exec('CREATE TABLE IF NOT EXISTS `room_master_table` (`id` INTEGER PRIMARY KEY, `identity_hash` TEXT);');
        db.prepare('INSERT OR REPLACE INTO `room_master_table` (`id`, `identity_hash`) VALUES (42, ?)').run(
          identityHash
        );

        const insertFoodStmt = db.prepare(`
          INSERT INTO \`catalog_foods\` (
            \`id\`, \`name\`, \`brand\`,
            \`kcal_per_100g\`, \`protein_per_100g\`, \`carbs_per_100g\`, \`fat_per_100g\`
          ) VALUES (?, ?, ?, ?, ?, ?, ?)
        `);

        const insertPortionStmt = db.prepare(`
          INSERT INTO \`catalog_food_portions\` (
            \`id\`, \`catalog_food_id\`, \`unit_label\`, \`grams_per_unit\`, \`default_quantity\`, \`sort_order\`
          ) VALUES (?, ?, ?, ?, ?, ?)
        `);

        const sortedFoods = Array.from(byFdcId.values()).sort((a, b) => a.id - b.id);
        let nextPortionId = 1;
        db.exec('BEGIN IMMEDIATE;');
        try {
          for (const food of sortedFoods) {
            insertFoodStmt.run(
              food.id,
              food.name,
              food.brand,
              food.kcalPer100g,
              food.proteinPer100g,
              food.carbsPer100g,
              food.fatPer100g
            );
            const portions = Array.isArray(food.portions) ? food.portions : [];
            for (let idx = 0; idx < portions.length; idx++) {
              const p = portions[idx];
              insertPortionStmt.run(
                nextPortionId++,
                food.id,
                p.unitLabel,
                p.gramsPerUnit,
                p.defaultQuantity,
                idx
              );
              totalPortionsInserted++;
            }
          }
          db.exec('COMMIT;');
        } catch (err) {
          db.exec('ROLLBACK;');
          throw err;
        }

        // FTS5 rebuild, optimize, integrity-check(1), VACUUM, user_version
        db.exec("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('rebuild');");
        db.exec("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('optimize');");
        db.exec("INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`, rank) VALUES('integrity-check', 1);");
        db.exec('VACUUM;');
        db.exec('PRAGMA user_version = 2;');

        // Verify before closing
        const icRows = db.prepare('PRAGMA integrity_check;').all();
        assert.equal(icRows.length, 1);
        assert.equal(icRows[0].integrity_check, 'ok', `integrity_check failed: ${JSON.stringify(icRows)}`);

        const fkRows = db.prepare('PRAGMA foreign_key_check;').all();
        assert.equal(fkRows.length, 0, `foreign_key_check failed: ${JSON.stringify(fkRows)}`);

        const uv = db.prepare('PRAGMA user_version;').get().user_version;
        assert.equal(uv, 2, `Expected user_version = 2, got ${uv}`);

        const jm = db.prepare('PRAGMA journal_mode;').get().journal_mode;
        assert.equal(jm, 'delete', `Expected journal_mode = 'delete', got ${jm}`);

        const rmRow = db.prepare('SELECT identity_hash FROM room_master_table WHERE id = 42').get();
        assert.equal(rmRow?.identity_hash, identityHash, 'room_master_table identity_hash mismatch');

        const foodViolations = db.prepare(CATALOG_FOODS_DOMAIN_AUDIT_SQL).all();
        assert.equal(
          foodViolations.length,
          0,
          `Found ${foodViolations.length} §6.2 catalog_foods domain violations`
        );

        const portionViolations = db.prepare(CATALOG_PORTIONS_DOMAIN_AUDIT_SQL).all();
        assert.equal(
          portionViolations.length,
          0,
          `Found ${portionViolations.length} §6.2 catalog_food_portions domain violations`
        );

        const sortGaps = db
          .prepare(
            `SELECT catalog_food_id FROM catalog_food_portions
             GROUP BY catalog_food_id
             HAVING MIN(sort_order) != 0 OR MAX(sort_order) != COUNT(*) - 1`
          )
          .all();
        assert.equal(sortGaps.length, 0, `Non-contiguous sort_order found for ${sortGaps.length} foods`);

        const dupUnits = db
          .prepare(
            `SELECT catalog_food_id, lower(unit_label) AS u, COUNT(*) AS cnt
             FROM catalog_food_portions
             GROUP BY catalog_food_id, lower(unit_label)
             HAVING cnt > 1`
          )
          .all();
        assert.equal(dupUnits.length, 0, `Duplicate unit_label found for ${dupUnits.length} foods`);

        const countRow = db.prepare('SELECT COUNT(*) AS cnt FROM catalog_foods').get();
        assert.equal(countRow.cnt, byFdcId.size);
        const portionCountRow = db.prepare('SELECT COUNT(*) AS cnt FROM catalog_food_portions').get();
        assert.equal(portionCountRow.cnt, totalPortionsInserted);
      } finally {
        db.close();
      }

      // Copy finalized single-file DB to output destination
      fs.mkdirSync(path.dirname(args.outPath), { recursive: true });
      removeSidecars(args.outPath);
      fs.copyFileSync(stagingDbPath, args.outPath);
      removeSidecars(args.outPath);

      // Verify zero sidecars at destination
      for (const suffix of ['-wal', '-shm', '-journal']) {
        assert.equal(
          fs.existsSync(args.outPath + suffix),
          false,
          `Unexpected sidecar ${args.outPath + suffix}`
        );
      }

      // Re-open destination strictly read-only to confirm final file integrity
      const verifyDb = new DatabaseSync(args.outPath, { readOnly: true });
      try {
        const ic = verifyDb.prepare('PRAGMA integrity_check;').get().integrity_check;
        const uv = verifyDb.prepare('PRAGMA user_version;').get().user_version;
        const jm = verifyDb.prepare('PRAGMA journal_mode;').get().journal_mode;
        const cnt = verifyDb.prepare('SELECT COUNT(*) AS cnt FROM catalog_foods').get().cnt;
        const pCnt = verifyDb.prepare('SELECT COUNT(*) AS cnt FROM catalog_food_portions').get().cnt;
        const fk = verifyDb.prepare('PRAGMA foreign_key_check;').all();
        assert.equal(ic, 'ok');
        assert.equal(uv, 2);
        assert.equal(jm, 'delete');
        assert.equal(cnt, byFdcId.size);
        assert.equal(pCnt, totalPortionsInserted);
        assert.equal(fk.length, 0);
      } finally {
        verifyDb.close();
      }

      const sizeBytes = fs.statSync(args.outPath).size;
      console.log(
        `SUCCESS: Built ${args.outPath} (${cntLabel(byFdcId.size)} foods, ${cntLabel(totalPortionsInserted)} portions, ${(sizeBytes / (1024 * 1024)).toFixed(2)} MB, ${sizeBytes} bytes)`
      );
    } finally {
      fs.rmSync(buildDir, { recursive: true, force: true });
    }
  } finally {
    if (tempWorkDir) {
      fs.rmSync(tempWorkDir, { recursive: true, force: true });
    }
  }
}

function cntLabel(n) {
  return n.toLocaleString('en-US');
}

main().catch((err) => {
  console.error(`ERROR: ${err.stack || err.message}`);
  process.exit(1);
});
