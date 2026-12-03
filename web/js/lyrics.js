// Тексты песен: открытая база слогов AMLL TTML DB (CC0) и LRCLIB (строки со временем).
import { parseLrc, parseTtml, plainLines } from './karaoke.js';

const AMLL = 'https://raw.githubusercontent.com/amll-dev/amll-ttml-db/main';
const LRCLIB = 'https://lrclib.net/api';

function norm(s) {
  return (s || '').toLowerCase().normalize('NFKD').replace(/[̀-ͯ]/g, '')
    .replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
}

/** Название без «(feat. …)», «[Remastered]», « - Live» и т. п. */
export function titleKey(t) {
  return norm((t || '').replace(/\s*[([].*?[)\]]/g, '').replace(/\s+-\s+.*$/, '').replace(/\s+(feat|ft)\.?\s.*$/i, ''));
}

const HARMFUL = ['live', 'remix', 'acoustic', 'instrumental', 'karaoke', 'sped up', 'slowed', 'nightcore', 'cover', 'demo', 'english', 'version'];
function versionOf(t) {
  const s = norm(t);
  return HARMFUL.filter(w => new RegExp(`\\b${w}\\b`).test(s) && !/taylor s version/.test(s)).sort().join(',');
}

function artistMatches(wanted, list) {
  const w = new Set(norm(wanted).split(' ').filter(Boolean));
  if (!w.size) return true;
  return list.some(a => {
    const t = norm(a).split(' ').filter(Boolean);
    return t.length && (t.every(x => w.has(x)) || [...w].every(x => t.includes(x)));
  });
}

// ---------- Открытая база (время каждого слога) ----------

let amllIndex = null;
async function loadAmllIndex() {
  if (amllIndex) return amllIndex;
  let text = null;
  try {
    const cache = await caches.open('amll');
    const hit = await cache.match('index');
    const fresh = hit && Date.now() - +(hit.headers.get('x-saved') || 0) < 7 * 864e5;
    if (fresh) text = await hit.text();
    if (!text) {
      const r = await fetch(`${AMLL}/metadata/raw-lyrics-index.jsonl`);
      if (r.ok) {
        text = await r.text();
        await cache.put('index', new Response(text, { headers: { 'x-saved': String(Date.now()) } }));
      } else if (hit) text = await hit.text();
    }
  } catch {
    try { const r = await fetch(`${AMLL}/metadata/raw-lyrics-index.jsonl`); if (r.ok) text = await r.text(); } catch { /* нет сети */ }
  }
  if (!text) return null;
  const entries = [];
  for (const line of text.split('\n')) {
    if (!line.trim()) continue;
    try {
      const o = JSON.parse(line);
      const titles = [], artists = [];
      for (const [k, v] of o.metadata || []) {
        if (k === 'musicName') titles.push(...v);
        if (k === 'artists') artists.push(...v);
      }
      if (o.rawLyricFile && titles.length && artists.length) entries.push({ file: o.rawLyricFile, titles, artists });
    } catch { /* битая строка */ }
  }
  amllIndex = entries;
  return entries;
}

async function findAmll(title, artist, durationMs) {
  const idx = await loadAmllIndex();
  if (!idx) return null;
  const key = titleKey(title), ver = versionOf(title);
  if (!key) return null;
  const hits = idx.filter(e => e.titles.some(t => titleKey(t) === key && versionOf(t) === ver) && artistMatches(artist, e.artists)).reverse();
  for (const e of hits.slice(0, 4)) {
    if (!/^[A-Za-z0-9._-]+$/.test(e.file)) continue;
    try {
      const r = await fetch(`${AMLL}/raw-lyrics/${e.file}`);
      if (!r.ok) continue;
      const xml = await r.text();
      const lines = parseTtml(xml);
      if (!lines) continue;
      const dur = /dur="([^"]+)"/.exec(xml);
      if (durationMs && dur) {
        const { ttmlTime } = await import('./karaoke.js');
        const d = ttmlTime(dur[1]);
        if (d && Math.abs(d - durationMs) > 8000) continue;
      }
      return { lines, source: 'открытая база AMLL (время каждого слога)' };
    } catch { /* следующий */ }
  }
  return null;
}

// ---------- LRCLIB ----------

async function lrclib(path) {
  const r = await fetch(`${LRCLIB}${path}`);
  if (!r.ok) return null;
  return r.json();
}

function fromLrclib(o) {
  if (!o) return null;
  if (o.syncedLyrics) return { lines: parseLrc(o.syncedLyrics), source: 'LRCLIB (время строк)' };
  if (o.plainLyrics) return { lines: plainLines(o.plainLyrics), source: 'LRCLIB (без времени — закраски не будет)' };
  return null;
}

/** Найти текст: сначала открытая база слогов, потом LRCLIB. */
export async function findLyrics(title, artist, durationMs) {
  try {
    const a = await findAmll(title, artist, durationMs);
    if (a) return a;
  } catch { /* дальше */ }
  try {
    const q = new URLSearchParams({ track_name: title, artist_name: artist || '' });
    if (durationMs) q.set('duration', String(Math.round(durationMs / 1000)));
    const exact = fromLrclib(await lrclib(`/get?${q}`));
    if (exact?.lines?.length) return exact;
  } catch { /* дальше */ }
  try {
    const list = await lrclib(`/search?${new URLSearchParams({ q: `${artist || ''} ${title}`.trim() })}`);
    const best = (list || []).find(o => o.syncedLyrics) || (list || [])[0];
    return fromLrclib(best);
  } catch { return null; }
}

/** Поиск вариантов текста (для выбора вручную). */
export async function searchLyrics(query) {
  const list = await lrclib(`/search?${new URLSearchParams({ q: query })}`);
  return (list || []).slice(0, 20).map(o => ({
    label: `${o.artistName} — ${o.trackName}${o.duration ? ` (${Math.floor(o.duration / 60)}:${String(Math.round(o.duration % 60)).padStart(2, '0')})` : ''}${o.syncedLyrics ? '' : ' · без времени'}`,
    get: () => fromLrclib(o),
  }));
}

/** Обложка по названию (iTunes Search API), если в файле её нет. */
export async function findCover(title, artist) {
  try {
    const r = await fetch(`https://itunes.apple.com/search?${new URLSearchParams({ term: `${artist} ${title}`, entity: 'song', limit: '1' })}`);
    if (!r.ok) return null;
    const j = await r.json();
    const url = j.results?.[0]?.artworkUrl100;
    return url ? url.replace('100x100bb', '1000x1000bb') : null;
  } catch { return null; }
}
