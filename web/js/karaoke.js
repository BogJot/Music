// Время закраски: слоги, строки, разбор LRC и TTML (как в приложении, проще).

const VOWELS = 'aeiouyàáâãäåæèéêëìíîïòóôõöøùúûüýÿœаеёиоуыэюяіїєў';

/** Сколько слогов в слове (по группам гласных; английское немое «e» на конце не считается). */
export function syllables(word) {
  const w = word.toLowerCase().replace(/[^\p{L}\p{N}']/gu, '');
  if (!w) return 0;
  let n = 0, prev = false;
  for (let i = 0; i < w.length; i++) {
    const v = VOWELS.includes(w[i]);
    if (v && !prev) n++;
    prev = v;
  }
  if (n > 1 && /[^aeiouy]e$/.test(w) && !/[^aeiouy]le$/.test(w)) n--;
  if (n > 1 && /[^aeiouy]es$|[^aeiouytd]ed$/.test(w)) n--;
  return Math.max(1, n);
}

/** Слова строки: [начало, конец) по символам. */
export function words(text) {
  const out = [];
  const re = /\S+/g;
  let m;
  while ((m = re.exec(text))) out.push([m.index, m.index + m[0].length]);
  return out;
}

const MIN_LINE_MS = 500, MS_PER_SYLLABLE = 320, FILL_SHARE = 0.93;

/** Темп песни (мс на слог) по промежуткам между строками. */
export function songTempo(lines) {
  const per = [];
  for (let i = 0; i + 1 < lines.length; i++) {
    const a = lines[i], b = lines[i + 1];
    const s = words(a.text).reduce((sum, [x, y]) => sum + syllables(a.text.slice(x, y)), 0);
    const gap = b.time - a.time;
    if (s > 0 && gap > 0 && gap <= 9000) per.push(gap / s);
  }
  if (per.length < 3) return MS_PER_SYLLABLE;
  per.sort((x, y) => x - y);
  return Math.min(900, Math.max(240, per[Math.min(per.length - 1, Math.floor(per.length * 0.35))]));
}

/** Закраска строки: точки (время, место в тексте); между ними — равномерно. */
export class Timing {
  constructor(ms, pos) { this.ms = ms; this.pos = pos; }
  get end() { return this.ms.length ? this.ms[this.ms.length - 1] : 0; }
  at(t) {
    const { ms, pos } = this;
    if (!ms.length) return 0;
    if (t < ms[0]) return pos[0];
    if (t >= ms[ms.length - 1]) return pos[pos.length - 1];
    let lo = 0, hi = ms.length - 1;
    while (lo < hi) { const mid = (lo + hi + 1) >> 1; if (ms[mid] <= t) lo = mid; else hi = mid - 1; }
    const j = lo + 1;
    if (j >= ms.length || ms[j] === ms[lo]) return pos[lo];
    return pos[lo] + (pos[j] - pos[lo]) * (t - ms[lo]) / (ms[j] - ms[lo]);
  }
  /** Скорость (0,5 — вдвое медленнее) и сдвиг (мс, больше нуля — позже); не дольше начала следующей строки. */
  adjusted(speed, shift, limit) {
    if (!this.ms.length || (speed === 1 && !shift)) return this;
    const start = this.ms[0] + shift;
    const out = this.ms.map(m => start + (m - this.ms[0]) / speed);
    const cap = limit != null ? limit - 80 : null;
    if (cap != null && out[out.length - 1] > cap && cap > start) {
      const k = (cap - start) / (out[out.length - 1] - start);
      for (let i = 0; i < out.length; i++) out[i] = start + (out[i] - start) * k;
    }
    return new Timing(out, this.pos);
  }
}

/** Время закраски строки: из разметки слогов или оценка по слогам и темпу. */
export function lineTiming(line, next, tempo = MS_PER_SYLLABLE) {
  const text = line.text;
  if (line.keys && line.keys.length >= 2) {
    const keys = [...line.keys].sort((a, b) => a[1] - b[1]);
    return new Timing(keys.map(k => k[1]), keys.map(k => k[0]));
  }
  const ws = words(text);
  if (!ws.length) return new Timing([], []);
  const weights = ws.map(([a, b]) => syllables(text.slice(a, b)) || 1);
  const total = weights.reduce((x, y) => x + y, 0);
  let dur = MIN_LINE_MS + total * tempo;
  if (next != null) dur = Math.min(dur, (next - line.time) * FILL_SHARE);
  dur = Math.max(dur, 200);
  const ms = [], pos = [];
  let t = line.time;
  ws.forEach(([a, b], i) => {
    const d = dur * weights[i] / total;
    ms.push(t, t + d); pos.push(a, b);
    t += d;
  });
  return new Timing(ms, pos);
}

// ---------- Разбор ----------

function parseClock(s) {
  const m = /^(?:(\d+):)?(\d+):(\d+(?:\.\d+)?)$/.exec(s.trim());
  if (!m) return null;
  return Math.round(((+(m[1] || 0)) * 3600 + (+m[2]) * 60 + (+m[3])) * 1000);
}

/** LRC: «[мм:сс.сс] строка», с метками слов «<мм:сс.сс>» (если есть). */
export function parseLrc(text) {
  const lines = [];
  for (const raw of text.split(/\r?\n/)) {
    const tags = [...raw.matchAll(/\[(\d+:\d+(?:\.\d+)?)\]/g)];
    if (!tags.length) continue;
    let body = raw.replace(/\[[^\]]*\]/g, '');
    const keys = [];
    let clean = '';
    const parts = body.split(/(<\d+:\d+(?:\.\d+)?>)/);
    for (const p of parts) {
      const m = /^<(.+)>$/.exec(p);
      if (m) { const t = parseClock(m[1]); if (t != null) keys.push([clean.length, t]); }
      else clean += p;
    }
    const lead = clean.length - clean.trimStart().length;
    clean = clean.trim();
    const shifted = keys.map(([p, t]) => [Math.max(0, Math.min(clean.length, p - lead)), t]);
    for (const tag of tags) {
      const t = parseClock(tag[1]);
      if (t != null) lines.push({ time: t, text: clean, keys: shifted.length >= 2 ? shifted : undefined });
    }
  }
  lines.sort((a, b) => a.time - b.time);
  return lines;
}

/** Время TTML: «12.5s», «1:02.300», «00:01:02.300». */
export function ttmlTime(s) {
  if (!s) return null;
  s = s.trim();
  if (/^[\d.]+s$/.test(s)) return Math.round(parseFloat(s) * 1000);
  if (/^[\d.]+ms$/.test(s)) return Math.round(parseFloat(s));
  if (/^[\d.]+$/.test(s)) return Math.round(parseFloat(s) * 1000);
  return parseClock(s);
}

/** TTML (как в Apple Music и открытой базе AMLL): строки и время каждого слога. */
export function parseTtml(xml) {
  const doc = new DOMParser().parseFromString(xml, 'application/xml');
  if (doc.querySelector('parsererror')) return null;
  const skip = el => {
    const role = el.getAttribute('ttm:role') || el.getAttributeNS('http://www.w3.org/ns/ttml#metadata', 'role');
    return role && /x-bg|x-translation|x-roman/.test(role);
  };
  const lines = [];
  let prevEnd = 0;
  for (const p of doc.getElementsByTagName('p')) {
    let text = '';
    const keys = [];
    const walk = node => {
      for (const c of node.childNodes) {
        if (c.nodeType === 3) {
          if (c.parentNode === p || !c.parentNode.getAttribute?.('begin')) text += c.nodeValue.replace(/\s+/g, ' ');
        } else if (c.nodeType === 1) {
          if (skip(c)) continue;
          const b = ttmlTime(c.getAttribute('begin')), e = ttmlTime(c.getAttribute('end'));
          const leaf = ![...c.childNodes].some(x => x.nodeType === 1);
          if (leaf && b != null && e != null) {
            const start = text.length;
            text += c.textContent;
            keys.push([start, b], [text.length, e]);
          } else walk(c);
        }
      }
    };
    walk(p);
    const begin = ttmlTime(p.getAttribute('begin')) ?? (keys[0]?.[1]);
    if (begin == null) continue;
    const lead = text.length - text.trimStart().length;
    const clean = text.trim();
    if (!clean) continue;
    if (lines.length && begin - prevEnd >= 2500) lines.push({ time: prevEnd, text: '' });
    lines.push({ time: begin, text: clean, keys: keys.length >= 2 ? keys.map(([q, t]) => [Math.max(0, Math.min(clean.length, q - lead)), t]) : undefined });
    prevEnd = ttmlTime(p.getAttribute('end')) ?? (keys.length ? keys[keys.length - 1][1] : begin + 3000);
  }
  return lines.length ? lines : null;
}

/** Строки без времени (обычный текст) — без закраски, но показать можно. */
export function plainLines(text) {
  return text.split(/\r?\n/).map(t => t.trim()).filter(Boolean).map(t => ({ time: null, text: t }));
}
