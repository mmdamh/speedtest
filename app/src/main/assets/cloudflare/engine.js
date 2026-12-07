// Glue between the official @cloudflare/speedtest library (speedtest.js, MIT) and the Android app.
// The page has no UI. It only reports measurements to Kotlin through the "SpeedBridge" object.
import SpeedTest from './speedtest.js';

const bridge = window.SpeedBridge;
const send = (message) => bridge.post(JSON.stringify(message));
const sum = (points) => points.reduce((total, p) => total + (p.transferSize > 0 ? p.transferSize : p.bytes), 0);
const bigSamples = (points) => points.filter((p) => p.bytes >= 1e6).map((p) => p.bps / 1e6);
const finite = (v) => (typeof v === 'number' && Number.isFinite(v) ? v : null);

let engine = null;
let ended = false;

function bandwidthMessage(dir, results) {
  const down = dir === 'down';
  const points = down ? results.getDownloadBandwidthPoints() : results.getUploadBandwidthPoints();
  const last = points.length ? points[points.length - 1] : null;
  send({
    t: 'bw',
    dir,
    n: points.length,
    bytes: sum(points),
    last: last ? last.bps / 1e6 : null,
    mbps: finite(down ? results.getDownloadBandwidth() : results.getUploadBandwidth()) / 1e6 || null,
    loaded: finite(down ? results.getDownLoadedLatency() : results.getUpLoadedLatency()),
  });
}

async function fetchMeta() {
  // Optional: shows the network and the nearest Cloudflare location. Failure is harmless.
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 4000);
  try {
    const response = await fetch('https://speed.cloudflare.com/meta', { signal: controller.signal });
    if (!response.ok) return {};
    const meta = await response.json();
    return {
      ip: meta.clientIp || null,
      network: meta.asOrganization || null,
      country: meta.country || null,
      colo: meta.colo ? [meta.colo.iata, meta.colo.city].filter(Boolean).join(' · ') : null,
    };
  } catch {
    return {};
  } finally {
    clearTimeout(timer);
  }
}

window.startTest = async (configJson) => {
  const { measurements } = JSON.parse(configJson);
  const metaPromise = fetchMeta();
  engine = new SpeedTest({
    autoStart: false,
    measurements,
    // Telemetry off: results are never sent anywhere. No account, no token, no Authorization header.
    logAimApiUrl: null,
    logMeasurementApiUrl: null,
    abortRequestDuration: 20000,
    abortTestDuration: 120000,
  });
  engine.onPhaseChange = ({ measurement }) => send({ t: 'phase', type: measurement.type });
  engine.onResultsChange = ({ type }) => {
    if (ended) return;
    const results = engine.results;
    if (type === 'latency') {
      send({
        t: 'latency',
        n: results.getUnloadedLatencyPoints().length,
        ping: finite(results.getUnloadedLatency()),
        jitter: finite(results.getUnloadedJitter()),
      });
    } else if (type === 'download') {
      bandwidthMessage('down', results);
    } else if (type === 'upload') {
      bandwidthMessage('up', results);
    }
  };
  engine.onError = (message, status) => send({ t: 'warn', message: String(message), status: status ?? null });
  engine.onFinish = async (results) => {
    if (ended) return;
    ended = true;
    const meta = await metaPromise;
    send({
      t: 'done',
      ping: finite(results.getUnloadedLatency()),
      jitter: finite(results.getUnloadedJitter()),
      down: finite(results.getDownloadBandwidth()),
      up: finite(results.getUploadBandwidth()),
      loadedDown: finite(results.getDownLoadedLatency()),
      loadedUp: finite(results.getUpLoadedLatency()),
      downSamples: bigSamples(results.getDownloadBandwidthPoints()),
      upSamples: bigSamples(results.getUploadBandwidthPoints()),
      meta,
    });
  };
  engine.play();
};

window.stopTest = () => {
  ended = true;
  try {
    engine?.pause();
  } catch {
    /* already stopped */
  }
};

send({ t: 'ready' });
