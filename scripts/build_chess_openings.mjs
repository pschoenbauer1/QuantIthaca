// Builds quantsseus-dash/openings_component/openings.json from Lichess' CC0 opening list.
//
//   git clone --depth 1 https://github.com/lichess-org/chess-openings.git <dir>
//   node scripts/build_chess_openings.mjs <dir>
//
// Output:
//   lines: [eco, name, "e2e4 e7e5 ..."]            one per named opening
//   nodes: [lineIndex | -1, [san, uci, childNode, lineCount, ...]]
//          one per distinct position (transpositions merged); node 0 is the start.
//          lineIndex names the position, lineCount = named openings through that move.
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const component = join(dirname(fileURLToPath(import.meta.url)), '../quantsseus-dash/openings_component');
const source = readFileSync(join(component, 'vendor/chess.js'), 'utf8');
// The vendored file is an ES module without a package.json, so import it as a data: URL.
const { Chess } = await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'));

const dir = process.argv[2];
if (!dir) {
  console.error('usage: node scripts/build_chess_openings.mjs <chess-openings checkout>');
  process.exit(1);
}

const epd = (chess) => chess.fen().split(' ').slice(0, 4).join(' ');
const ids = new Map();
const nodes = [];
const nodeFor = (key) => {
  if (!ids.has(key)) {
    ids.set(key, nodes.length);
    nodes.push({ name: -1, moves: new Map() });
  }
  return ids.get(key);
};
nodeFor(epd(new Chess()));

const lines = [];
for (const volume of 'abcde') {
  const rows = readFileSync(join(dir, `${volume}.tsv`), 'utf8').trim().split(/\r?\n/).slice(1);
  for (const row of rows) {
    const [eco, name, pgn] = row.split('\t');
    const chess = new Chess();
    const ucis = [];
    let node = 0;
    for (const san of pgn.split(/\s+/).filter((t) => !/^\d+\.+$/.test(t))) {
      const move = chess.move(san); // throws on an illegal move
      const uci = move.from + move.to + (move.promotion ?? '');
      const child = nodeFor(epd(chess));
      const edge = nodes[node].moves.get(uci) ?? { san: move.san, child, count: 0 };
      edge.count += 1;
      nodes[node].moves.set(uci, edge);
      ucis.push(uci);
      node = child;
    }
    nodes[node].name = lines.length;
    lines.push([eco, name, ucis.join(' ')]);
  }
}

const out = {
  lines,
  nodes: nodes.map(({ name, moves }) => [
    name,
    [...moves].sort((a, b) => b[1].count - a[1].count).flatMap(([uci, e]) => [e.san, uci, e.child, e.count]),
  ]),
};
writeFileSync(join(component, 'openings.json'), JSON.stringify(out));
console.log(`${lines.length} openings, ${nodes.length} positions`);
