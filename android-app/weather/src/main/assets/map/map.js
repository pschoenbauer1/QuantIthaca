// Forecast map: ECMWF data from Open-Meteo's public files, drawn over an OpenFreeMap base map.
// Opened as index.html?lat=..&lon=..&zone=..; the app calls showCity() when the city changes.
import * as maplibregl from './lib/maplibre-gl.mjs';
import { defaultOmProtocolSettings, getColorScale, omProtocol, updateCurrentBounds } from './lib/index.mjs';

const DATA_URL = 'https://openmeteo.s3.amazonaws.com/data_spatial/ecmwf_ifs';
const STYLE_URL = 'https://tiles.openfreemap.org/styles/dark';
const HOUR = 3600_000;
const MAX_HOURS = 72; // the model has hourly steps for about this long
/** Slider steps: hourly for the first 6 hours from now, then every 3 hours. */
const isShown = (hours) => hours >= 0 && hours <= MAX_HOURS && (hours <= 6 || hours % 3 === 0);

const LEGEND_STEPS = 6;
const LEGEND_RANGE = { precipitation: [0, 12], temperature_2m: [-20, 40] };

const $ = (selector) => document.querySelector(selector);
const slider = $('#slider');
const params = new URLSearchParams(location.search);

let zone = params.get('zone') || 'UTC';
let variable = 'precipitation';
let run; // { reference, steps: [Date], fetchedAt }

// Blue below 0 °C, green from 0 to 20, yellow to red above. Each colour applies from its breakpoint up.
const TEMPERATURE_COLORS = [
  [-40, '#2A0A6B'], [-20, '#1A237E'], [-15, '#1F3BB3'], [-10, '#2962FF'], [-6, '#4688FF'], [-4, '#6BA6FF'], [-2, '#9CCBFF'],
  [0, '#004D1A'], [2, '#00661F'], [4, '#0B7D2B'], [6, '#1B9338'], [8, '#2EA847'], [10, '#45B957'],
  [12, '#60C868'], [14, '#7DD67B'], [16, '#9BE28F'], [18, '#BCEDA6'],
  [20, '#FFF176'], [22, '#FFE033'], [24, '#FFC400'], [26, '#FFA000'], [28, '#FF7A00'], [30, '#FF4D00'],
  [33, '#E51C00'], [36, '#B00000'], [40, '#7A0000'],
];
const colorScales = {
  ...defaultOmProtocolSettings.colorScales,
  temperature_2m: {
    type: 'breakpoint',
    unit: '°C',
    breakpoints: TEMPERATURE_COLORS.map(([from]) => from),
    colors: TEMPERATURE_COLORS.map(([, hex]) => [...[1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)), 1]),
  },
};

// Android's WebView has no usable SharedArrayBuffer, but the library's default assumes one
const settings = {
  ...defaultOmProtocolSettings,
  colorScales,
  fileReaderConfig: { ...defaultOmProtocolSettings.fileReaderConfig, useSAB: false },
};
maplibregl.addProtocol('om', (request, abort) => omProtocol(request, abort, settings));
const map = new maplibregl.Map({
  container: 'map',
  style: STYLE_URL,
  center: [Number(params.get('lon')), Number(params.get('lat'))],
  zoom: 5.5,
  minZoom: 3.5, // zoomed out further, each time step would be a large download
  maxZoom: 10,
  dragRotate: false,
  pitchWithRotate: false,
  touchPitch: false,
  attributionControl: { compact: true },
});
map.touchZoomRotate.disableRotation();
const pin = new maplibregl.Marker({ color: '#FFCA28', scale: 0.7 }).setLngLat(map.getCenter()).addTo(map);

function message(text, retry) {
  $('#message').textContent = text;
  if (!retry) return;
  const button = document.createElement('button');
  button.textContent = 'Try again';
  button.onclick = retry;
  $('#message').append(button);
}

const pad = (n) => String(n).padStart(2, '0');
const day = (d) => [d.getUTCFullYear(), pad(d.getUTCMonth() + 1), pad(d.getUTCDate())];

function layerUrl() {
  const step = run.steps[slider.value];
  const { reference } = run;
  const folder = `${day(reference).join('/')}/${pad(reference.getUTCHours())}00Z`;
  const file = `${day(step).join('-')}T${pad(step.getUTCHours())}00.om`;
  return `om://${DATA_URL}/${folder}/${file}?variable=${variable}&dark=true&delta_time_hours=1`;
}

/** Only the visible area is downloaded. */
function limitToView() {
  const b = map.getBounds();
  updateCurrentBounds([b.getWest(), b.getSouth(), b.getEast(), b.getNorth()]);
}

function showTime() {
  const step = run.steps[slider.value];
  $('#time output').textContent = Number(slider.value) === 0
    ? 'Now'
    : new Intl.DateTimeFormat('en-GB', { weekday: 'short', hour: '2-digit', minute: '2-digit', timeZone: zone }).format(step);
}

function showLegend() {
  const scale = getColorScale(variable, true, colorScales);
  const [low, high] = LEGEND_RANGE[variable];
  const colors = scale.type === 'breakpoint'
    ? scale.breakpoints.map((value, i) => [value, scale.colors[i]])
    : scale.colors.map((color, i) => [scale.min + ((scale.max - scale.min) * i) / (scale.colors.length - 1), color]);
  const stops = colors
    .filter(([value]) => value >= low && value <= high)
    .flatMap(([value, [r, g, b, a]], i, all) => {
      const percent = (v) => `${((v - low) / (high - low)) * 100}%`;
      const end = all[i + 1]?.[0] ?? high; // solid blocks, as on the map
      return [`rgba(${r},${g},${b},${a}) ${percent(value)}`, `rgba(${r},${g},${b},${a}) ${percent(end)}`];
    });
  $('#bar').style.background = `linear-gradient(to right, ${stops.join(',')})`;
  const unit = variable === 'precipitation' ? 'mm/h' : '°C';
  $('#ticks').replaceChildren(...Array.from({ length: LEGEND_STEPS + 1 }, (_, i) => i).map((i) => {
    const tick = document.createElement('span');
    tick.textContent = `${Math.round(low + ((high - low) * i) / LEGEND_STEPS)}${i === LEGEND_STEPS ? ' ' + unit : ''}`;
    return tick;
  }));
}

function showWeather() {
  message('Loading…');
  limitToView();
  const source = map.getSource('weather');
  if (source) {
    source.setUrl(layerUrl());
    return;
  }
  map.addSource('weather', { type: 'raster', url: layerUrl() });
  map.addLayer(
    { id: 'weather', type: 'raster', source: 'weather', paint: { 'raster-opacity': 0.75, 'raster-fade-duration': 0 } },
    map.getStyle().layers.find((layer) => layer.id.startsWith('boundary'))?.id,
  );
}

async function loadRun() {
  try {
    const response = await fetch(`${DATA_URL}/latest.json`, { cache: 'no-cache' });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const meta = await response.json();
    const now = Math.floor(Date.now() / HOUR) * HOUR;
    const steps = meta.valid_times.map((time) => new Date(time)).filter((time) => isShown((time - now) / HOUR));
    if (!steps.length) throw new Error('forecast is out of date');
    run = { reference: new Date(meta.reference_time), steps, fetchedAt: Date.now() };
    slider.max = steps.length - 1;
    slider.value = 0;
    showTime();
    showWeather();
  } catch (error) {
    console.error(error);
    message("Couldn't load the map", loadRun);
  }
}

/** Highlights borders and place names, which the dark style draws too faintly to see over weather colours. */
function brightenLabels() {
  for (const { id, type } of map.getStyle().layers) {
    if (id.startsWith('boundary_country')) map.setPaintProperty(id, 'line-color', '#90A4AE');
    if (id.startsWith('place_') && type === 'symbol') map.setPaintProperty(id, 'text-color', '#ECEFF1');
  }
}

for (const button of document.querySelectorAll('#variables button')) {
  button.setAttribute('aria-pressed', button.dataset.variable === variable);
  button.onclick = () => {
    variable = button.dataset.variable;
    document.querySelectorAll('#variables button').forEach((b) => b.setAttribute('aria-pressed', b === button));
    showLegend();
    if (run) showWeather();
  };
}

let sliding;
slider.oninput = () => {
  showTime();
  clearTimeout(sliding); // wait for the thumb to settle before downloading
  sliding = setTimeout(showWeather, 200);
};

map.on('movestart', limitToView);
map.on('move', limitToView);
map.on('idle', () => { if ($('#message').textContent === 'Loading…') message(''); });
map.on('error', (event) => {
  console.error(event.error);
  message("Couldn't load part of the map", () => (map.getSource('weather') ? showWeather() : location.reload()));
});
map.on('load', () => {
  brightenLabels();
  loadRun();
});
document.addEventListener('visibilitychange', () => {
  if (!document.hidden && run && Date.now() - run.fetchedAt > HOUR) loadRun();
});

window.showCity = (lat, lon, cityZone) => {
  zone = cityZone;
  pin.setLngLat([lon, lat]);
  map.jumpTo({ center: [lon, lat], zoom: 5.5 });
  if (run) showTime();
};

showLegend();
