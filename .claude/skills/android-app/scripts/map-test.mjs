// Loads the bundled map page in headless Chromium with live data and takes screenshots.
//
// Setup, in an empty folder outside the repo (needs registry.npmjs.org in squid.conf):
//   npm init -y && npm i --ignore-scripts @sparticuz/chromium puppeteer-core
//   cp /workspace/.claude/skills/android-app/scripts/map-test.mjs .
// Run:
//   node map-test.mjs /workspace/android-app/weather/src/main/assets/map /tmp/shots
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import chromium from '@sparticuz/chromium';
import puppeteer from 'puppeteer-core';

const [root, out] = process.argv.slice(2);
if (!root || !out) throw new Error('usage: node map-test.mjs <map assets folder> <output folder>');
fs.mkdirSync(out, { recursive: true });

const types = { '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.css': 'text/css', '.wasm': 'application/wasm' };
const server = http.createServer((request, response) => {
  const file = path.join(root, new URL(request.url, 'http://localhost').pathname);
  if (!fs.existsSync(file)) return response.writeHead(404).end();
  response.writeHead(200, { 'content-type': types[path.extname(file)] ?? 'text/plain' });
  fs.createReadStream(file).pipe(response);
}).listen(8123);

const browser = await puppeteer.launch({
  executablePath: await chromium.executablePath(),
  headless: 'shell',
  args: [
    ...chromium.args.filter((arg) => !/disable-gpu|single-process|web-security|site-isol/.test(arg)),
    '--proxy-server=http://proxy:3128', '--proxy-bypass-list=localhost',
    '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
  ],
});
const page = await browser.newPage();
await page.setViewport({ width: 360, height: 560, deviceScaleFactor: 2 });
page.on('console', (message) => message.type() === 'error' && console.log('console error:', message.text()));
page.on('pageerror', (error) => console.log('page error:', error.message));

async function screenshot(name) {
  await new Promise((resolve) => setTimeout(resolve, 500)); // let loading start
  await page.waitForFunction(() =>
    document.querySelector('#message').textContent === '' && document.querySelector('#time output').textContent !== '',
  { timeout: 60_000 });
  await page.screenshot({ path: path.join(out, `${name}.png`) });
  const state = await page.evaluate(() => ({
    time: document.querySelector('#time output').textContent,
    mapHeight: document.querySelector('#stage').clientHeight,
    legend: [...document.querySelectorAll('#ticks span')].map((tick) => tick.textContent).join(' '),
  }));
  console.log(name, JSON.stringify(state));
}

try {
  await page.goto('http://localhost:8123/index.html?lat=48.20849&lon=16.37208&zone=Europe/Vienna');
  await screenshot('map-rain');
  await page.click('[data-variable=temperature_2m]');
  await screenshot('map-temperature');
  await page.$eval('#slider', (slider) => {
    slider.value = 10;
    slider.dispatchEvent(new Event('input'));
  });
  await screenshot('map-later');
} finally {
  await browser.close();
  server.close();
}
