// Кадр видео: фон (переливы обложки / размытая обложка / цвет), обложка, название, полоса,
// полоски под музыку и текст песни «потоком» с закраской (как в Apple Music).
import { lineTiming, songTempo, words } from './karaoke.js';

export const FORMATS = {
  vertical: [1080, 1920],
  square: [1080, 1080],
  horizontal: [1920, 1080],
};

export const DEFAULT_STYLE = {
  format: 'vertical', layout: 'left', background: 'flow', bgColor: '#1e1b4b', dim: 0.15,
  textSize: 1, fillColor: '#ffffff', softFill: true, emphasis: true,
  fillSpeed: 1, fillShift: 0, lineShift: 0, bars: true, pulse: false, quality: 'hd',
};

/** Главные цвета картинки (для переливов). */
function paletteOf(img) {
  const c = document.createElement('canvas');
  c.width = c.height = 24;
  const x = c.getContext('2d', { willReadFrequently: true });
  x.drawImage(img, 0, 0, 24, 24);
  const d = x.getImageData(0, 0, 24, 24).data;
  const buckets = new Map();
  for (let i = 0; i < d.length; i += 4) {
    const r = d[i], g = d[i + 1], b = d[i + 2];
    const max = Math.max(r, g, b), min = Math.min(r, g, b);
    const sat = max ? (max - min) / max : 0;
    const key = ((r >> 5) << 6) | ((g >> 5) << 3) | (b >> 5);
    const e = buckets.get(key) || { r: 0, g: 0, b: 0, n: 0, w: 0 };
    e.r += r; e.g += g; e.b += b; e.n++; e.w += 0.3 + sat + max / 400;
    buckets.set(key, e);
  }
  const list = [...buckets.values()].sort((a, b) => b.w - a.w).slice(0, 5)
    .map(e => `rgb(${Math.round(e.r / e.n)},${Math.round(e.g / e.n)},${Math.round(e.b / e.n)})`);
  while (list.length < 5) list.push(list[0] || '#3b2d6b');
  return list;
}

const DEFAULT_PALETTE = ['#3b2d6b', '#7c3aed', '#db2777', '#1e3a8a', '#0f766e'];

/** Обложка-заглушка: фиолетовый перелив и нота. */
function placeholder() {
  const c = document.createElement('canvas');
  c.width = c.height = 600;
  const x = c.getContext('2d');
  const g = x.createLinearGradient(0, 0, 600, 600);
  g.addColorStop(0, '#7c3aed'); g.addColorStop(1, '#db2777');
  x.fillStyle = g; x.fillRect(0, 0, 600, 600);
  x.fillStyle = 'rgba(255,255,255,0.9)';
  x.font = '300px system-ui, sans-serif';
  x.textAlign = 'center'; x.textBaseline = 'middle';
  x.fillText('♪', 300, 320);
  return c;
}

export class Scene {
  constructor() {
    this.cover = placeholder(); this.palette = DEFAULT_PALETTE;
    this.title = ''; this.artist = ''; this.durationMs = 0;
    this.lines = []; this.style = { ...DEFAULT_STYLE };
    this.cache = new Map(); this.timings = new Map(); this.layouts = new Map();
    this.levels = null;
  }

  setCover(img) {
    this.cover = img || placeholder();
    this.palette = img ? paletteOf(img) : DEFAULT_PALETTE;
    this.blurredCover = null;
    this.smallCover = null;
  }
  setLines(lines) {
    this.lines = (lines || []).filter(l => l.time != null);
    this.tempo = songTempo(this.lines);
    this.invalidate();
  }
  setStyle(style) {
    const layoutChanged = ['format', 'layout', 'textSize'].some(k => style[k] !== this.style[k]);
    this.style = { ...style };
    this.timings.clear();
    if (layoutChanged) this.invalidate();
  }
  invalidate() { this.cache.clear(); this.timings.clear(); this.layouts.clear(); }

  /** Где что в кадре размера [W]×[H]. */
  geometry(W, H) {
    const s = this.style, wide = W > H * 1.2, square = !wide && W / H > 0.8;
    const m = Math.round(Math.min(W, H) * 0.065);
    const g = { W, H, m, wide };
    if (s.layout === 'center' || !this.cover && s.layout !== 'lyrics') {
      const side = Math.round(Math.min(W * (wide ? 0.32 : 0.62), H * (wide ? 0.5 : 0.38)));
      if (wide) {
        g.cover = { x: m * 1.5, y: (H - side) / 2 - H * 0.05, s: side };
        g.info = { x: g.cover.x, y: g.cover.y + side + H * 0.05, w: side };
        g.lyrics = { x: g.cover.x + side + m * 1.5, y: m, w: W - (g.cover.x + side + m * 3), h: H - 2 * m, single: false };
      } else {
        g.cover = { x: (W - side) / 2, y: H * (square ? 0.08 : 0.12), s: side };
        g.info = { x: m, y: g.cover.y + side + H * 0.035, w: W - 2 * m, center: true };
        const top = g.info.y + H * 0.12;
        g.lyrics = { x: m, y: top, w: W - 2 * m, h: H - top - m, center: true };
      }
    } else if (s.layout === 'lyrics') {
      g.lyrics = { x: m * 1.4, y: m, w: W - 2.8 * m, h: H - 2 * m - H * 0.08 };
      g.info = { x: m * 1.4, y: H - m - H * 0.06, w: W - 2.8 * m, small: true };
    } else if (wide) {
      const side = Math.round(Math.min(W * 0.34, H * 0.52));
      g.cover = { x: m * 1.3, y: (H - side) / 2 - H * 0.12, s: side };
      g.info = { x: g.cover.x, y: g.cover.y + side + H * 0.045, w: side };
      g.lyrics = { x: g.cover.x + side + W * 0.055, y: m, w: W - (g.cover.x + side + W * 0.055) - m, h: H - 2 * m };
    } else {
      const side = Math.round(W * (square ? 0.24 : 0.3));
      g.cover = { x: m, y: m * (square ? 1 : 1.6), s: side };
      g.info = { x: m + side + m * 0.6, y: g.cover.y + side * 0.22, w: W - (m + side + m * 0.6) - m, beside: true };
      const top = g.cover.y + side + m * 0.8;
      g.lyrics = { x: m, y: top, w: W - 2 * m, h: H - top - m * 0.6 };
    }
    g.font = Math.round(Math.min(W, H) * (wide ? 0.052 : 0.066) * s.textSize * (s.layout === 'lyrics' ? 1.15 : 1));
    return g;
  }

  // ---------- Фон ----------

  drawBackground(ctx, W, H, t) {
    const s = this.style;
    if (s.background === 'color' || !this.cover && s.background === 'cover') {
      ctx.fillStyle = s.bgColor;
      ctx.fillRect(0, 0, W, H);
    } else if (s.background === 'cover') {
      if (!this.blurredCover || this.blurredCover.width !== Math.round(W / 4)) {
        const c = document.createElement('canvas');
        c.width = Math.round(W / 4); c.height = Math.round(H / 4);
        const x = c.getContext('2d');
        x.filter = `blur(${Math.round(c.width * 0.04)}px)`;
        const k = Math.max(c.width, c.height) * 1.15;
        x.drawImage(this.cover, (c.width - k) / 2, (c.height - k) / 2, k, k);
        this.blurredCover = c;
      }
      ctx.drawImage(this.blurredCover, 0, 0, W, H);
    } else {
      // Переливы: тёмная основа и пятна цветов обложки, медленно плывущие.
      const w = Math.max(16, Math.round(W / 10)), h = Math.max(16, Math.round(H / 10));
      if (!this.flow || this.flow.width !== w || this.flow.height !== h) {
        this.flow = document.createElement('canvas');
        this.flow.width = w; this.flow.height = h;
      }
      const x = this.flow.getContext('2d');
      x.filter = 'none';
      x.fillStyle = '#000';
      x.fillRect(0, 0, w, h);
      x.globalAlpha = 0.55;
      x.fillStyle = this.palette[0];
      x.fillRect(0, 0, w, h);
      x.globalAlpha = 1;
      const sec = t / 1000;
      this.palette.forEach((col, i) => {
        const a = sec * (0.05 + i * 0.013) + i * 1.7;
        const cx = w * (0.5 + 0.38 * Math.cos(a)), cy = h * (0.5 + 0.38 * Math.sin(a * 1.3 + i));
        const r = Math.max(w, h) * (0.45 + 0.12 * Math.sin(sec * 0.07 + i));
        const gr = x.createRadialGradient(cx, cy, 0, cx, cy, r);
        gr.addColorStop(0, col);
        gr.addColorStop(1, 'rgba(0,0,0,0)');
        x.globalAlpha = 0.75;
        x.fillStyle = gr;
        x.fillRect(0, 0, w, h);
      });
      x.globalAlpha = 1;
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(this.flow, 0, 0, W, H);
    }
    if (s.dim > 0) {
      ctx.fillStyle = `rgba(0,0,0,${s.dim})`;
      ctx.fillRect(0, 0, W, H);
    }
  }

  // ---------- Обложка, подписи, полоса ----------

  drawCover(ctx, g, t) {
    if (!g.cover || !this.cover) return;
    const { x, y, s } = g.cover;
    let k = 1;
    if (this.style.pulse && this.levels) {
      let bass = 0;
      for (let i = 1; i < 12; i++) bass += this.levels[i];
      k = 1 + Math.min(0.06, Math.max(0, bass / 11 / 255 - 0.45) * 0.15);
    }
    const ss = s * k, xx = x - (ss - s) / 2, yy = y - (ss - s) / 2;
    const r = s * 0.045;
    ctx.save();
    ctx.shadowColor = 'rgba(0,0,0,0.45)';
    ctx.shadowBlur = s * 0.08;
    ctx.shadowOffsetY = s * 0.03;
    ctx.beginPath();
    ctx.roundRect(xx, yy, ss, ss, r);
    ctx.fillStyle = '#000';
    ctx.fill();
    ctx.restore();
    ctx.save();
    ctx.beginPath();
    ctx.roundRect(xx, yy, ss, ss, r);
    ctx.clip();
    const iw = this.cover.width || this.cover.naturalWidth, ih = this.cover.height || this.cover.naturalHeight;
    const c = Math.min(iw, ih);
    ctx.drawImage(this.cover, (iw - c) / 2, (ih - c) / 2, c, c, xx, yy, ss, ss);
    ctx.restore();
  }

  drawInfo(ctx, g, t, startMs, endMs) {
    const i = g.info;
    if (!i) return;
    const base = Math.min(g.W, g.H);
    const big = Math.round(base * (i.small ? 0.032 : i.beside ? 0.045 : 0.04));
    ctx.save();
    ctx.textAlign = i.center ? 'center' : 'left';
    ctx.textBaseline = 'top';
    const x = i.center ? i.x + i.w / 2 : i.x;
    ctx.fillStyle = '#fff';
    ctx.font = `800 ${big}px system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`;
    let y = i.y;
    const fit = (text, font) => {
      ctx.font = font;
      let s = text;
      while (s.length > 1 && ctx.measureText(s).width > i.w) s = s.slice(0, -2);
      return s === text ? s : `${s.trimEnd()}…`;
    };
    ctx.fillText(fit(this.title, ctx.font), x, y);
    y += big * 1.25;
    ctx.fillStyle = 'rgba(255,255,255,0.65)';
    const artistFont = `600 ${Math.round(big * 0.8)}px system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`;
    ctx.fillText(fit(this.artist, artistFont), x, y);
    y += big * 1.5;
    if (!i.small) {
      // Полоса: сколько прошло; полоски под музыку — над ней.
      const left = i.center ? i.x + i.w * 0.1 : i.x, w = i.center ? i.w * 0.8 : i.w;
      const p = this.durationMs ? Math.min(1, t / this.durationMs) : 0;
      if (this.style.bars && this.levels) {
        const n = 40, gap = w / n, bh = big * 1.6;
        for (let k = 0; k < n; k++) {
          const v = this.levels[Math.floor(2 + Math.pow(k / n, 1.6) * 300)] / 255;
          const h = Math.max(big * 0.12, bh * Math.pow(v, 1.5));
          ctx.fillStyle = k / n <= p ? 'rgba(255,255,255,0.95)' : 'rgba(255,255,255,0.4)';
          ctx.beginPath();
          ctx.roundRect(left + k * gap + gap * 0.2, y + bh - h, gap * 0.6, h, gap * 0.3);
          ctx.fill();
        }
        y += bh + big * 0.4;
      }
      const lh = Math.max(3, base * 0.006);
      ctx.fillStyle = 'rgba(255,255,255,0.3)';
      ctx.beginPath(); ctx.roundRect(left, y, w, lh, lh / 2); ctx.fill();
      ctx.fillStyle = '#fff';
      ctx.beginPath(); ctx.roundRect(left, y, Math.max(lh, w * p), lh, lh / 2); ctx.fill();
      ctx.font = `600 ${Math.round(big * 0.55)}px system-ui, sans-serif`;
      ctx.fillStyle = 'rgba(255,255,255,0.6)';
      ctx.textAlign = 'left';
      ctx.fillText(fmt(t), left, y + lh * 3);
      ctx.textAlign = 'right';
      ctx.fillText(`-${fmt(Math.max(0, this.durationMs - t))}`, left + w, y + lh * 3);
    }
    ctx.restore();
  }

  // ---------- Текст песни ----------

  timing(i) {
    let tm = this.timings.get(i);
    if (!tm) {
      const shift = this.style.lineShift;
      const line = this.lines[i];
      const next = this.lines[i + 1]?.time;
      const shifted = { ...line, time: line.time + shift, keys: line.keys?.map(([p, t]) => [p, t + shift]) };
      tm = lineTiming(shifted, next != null ? next + shift : null, this.tempo)
        .adjusted(this.style.fillSpeed, this.style.fillShift, next != null ? next + shift : null);
      this.timings.set(i, tm);
    }
    return tm;
  }

  /** Строки по ширине колонки: [{a, b}] — куски текста. */
  layout(ctx, i, width) {
    const key = `${i}:${width}:${ctx.font}`;
    let rows = this.layouts.get(key);
    if (rows) return rows;
    const text = this.lines[i].text;
    rows = [];
    let start = 0, lastEnd = 0;
    for (const [a, b] of words(text)) {
      if (ctx.measureText(text.slice(start, b)).width > width && lastEnd > start) {
        rows.push({ a: start, b: lastEnd });
        start = a;
      }
      lastEnd = b;
    }
    if (text.trim()) rows.push({ a: start, b: lastEnd || text.length });
    this.layouts.set(key, rows);
    return rows;
  }

  lineIndexAt(t) {
    const shift = this.style.lineShift;
    let idx = -1;
    for (let i = 0; i < this.lines.length; i++) if (this.lines[i].time + shift <= t) idx = i; else break;
    return idx;
  }

  /** Строка картинкой (размытая или нет) — чтобы не рисовать текст заново каждый кадр. */
  lineImage(ctx, i, rows, lh, width, blur, color) {
    const key = `${i}:${blur}:${color}:${ctx.font}:${width}`;
    let c = this.cache.get(key);
    if (c) return c;
    const pad = blur * 3 + Math.ceil(lh * 0.2);
    c = document.createElement('canvas');
    c.width = Math.ceil(width + 2 * pad);
    c.height = Math.ceil(rows.length * lh + 2 * pad);
    const x = c.getContext('2d');
    x.font = ctx.font;
    x.textBaseline = 'alphabetic';
    x.textAlign = ctx.textAlign;
    x.fillStyle = color;
    if (blur) x.filter = `blur(${blur}px)`;
    const text = this.lines[i].text;
    rows.forEach((r, k) => x.fillText(text.slice(r.a, r.b), ctx.textAlign === 'center' ? pad + width / 2 : pad, pad + k * lh + lh * 0.78));
    c.pad = pad;
    if (this.cache.size > 80) this.cache.delete(this.cache.keys().next().value);
    this.cache.set(key, c);
    return c;
  }

  drawLyrics(ctx, g, t) {
    const L = g.lyrics;
    if (!L || !this.lines.length) return;
    const s = this.style;
    const font = g.font, lh = Math.round(font * 1.18), gap = Math.round(font * 0.55);
    ctx.save();
    ctx.beginPath();
    ctx.rect(L.x - font, L.y, L.w + 2 * font, L.h);
    ctx.clip();
    ctx.font = `800 ${font}px system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`;
    ctx.textAlign = L.center ? 'center' : 'left';
    const cur = this.lineIndexAt(t);
    // Высоты строк и прокрутка: за 0,5 с после начала строки колонка доезжает до неё.
    const heights = this.lines.map((ln, i) => ln.text.trim() ? this.layout(ctx, i, L.w).length * lh : (this.isPause(i) ? font : 0));
    const tops = [];
    let y = 0;
    heights.forEach((h, i) => { tops.push(y); if (h > 0) y += h + gap; });
    const curTop = cur >= 0 ? tops[cur] : -lh - gap;
    const prevTop = cur > 0 ? tops[cur - 1] : curTop - lh - gap;
    const since = cur >= 0 ? t - (this.lines[cur].time + s.lineShift) : 1e9;
    const e = 1 - Math.pow(1 - Math.min(1, since / 520), 3);
    const scroll = prevTop + (curTop - prevTop) * e;
    const anchor = L.y + L.h * 0.3;
    const focus = (cur - 1) + e;
    for (let i = 0; i < this.lines.length; i++) {
      if (!heights[i]) continue;
      const top = anchor + tops[i] - scroll;
      if (top + heights[i] < L.y - lh || top > L.y + L.h) continue;
      const d = i - focus;
      const ahead = i > cur;
      const alpha = i < cur ? 0.62 * Math.pow(0.88, Math.max(0, -d - 1))
        : i === cur ? 1 : 0.4 * Math.pow(0.88, Math.max(0, d - 1));
      if (!this.lines[i].text.trim()) {
        if (i === cur) this.drawDots(ctx, L, top, t, i);
        continue;
      }
      const rows = this.layout(ctx, i, L.w);
      if (i === cur) { this.drawSung(ctx, L, i, rows, top, lh, t); continue; }
      const blur = ahead ? Math.min(6, Math.round(font * 0.02 * Math.min(3, d))) : 0;
      const img = this.lineImage(ctx, i, rows, lh, L.w, blur, '#fff');
      ctx.globalAlpha = alpha * (ahead ? 1 : 1);
      ctx.drawImage(img, L.x - img.pad, top - img.pad);
      ctx.globalAlpha = 1;
    }
    ctx.restore();
  }

  isPause(i) {
    const ln = this.lines[i], next = this.lines[i + 1];
    return !ln.text.trim() && next && next.time - ln.time >= 2500;
  }

  drawDots(ctx, L, top, t, i) {
    const from = this.lines[i].time + this.style.lineShift, to = this.lines[i + 1].time + this.style.lineShift;
    const p = Math.min(1, Math.max(0, (t - from) / (to - from)));
    const r = Math.min(L.w, 2000) * 0.012;
    const x0 = L.center ? L.x + L.w / 2 - 4 * r : L.x + r;
    for (let k = 0; k < 3; k++) {
      const lit = Math.min(1, Math.max(0, p * 3 - k));
      ctx.fillStyle = `rgba(255,255,255,${0.35 + 0.65 * lit})`;
      ctx.beginPath();
      ctx.arc(x0 + k * 4 * r, top + r * 2, r * (0.9 + 0.25 * lit), 0, Math.PI * 2);
      ctx.fill();
    }
  }

  /** Поющаяся строка: бледный текст, поверх — закраска до места, где сейчас поют. */
  drawSung(ctx, L, i, rows, top, lh, t) {
    const s = this.style, text = this.lines[i].text;
    const tm = this.timing(i);
    const pos = tm.at(t);
    const base = this.lineImage(ctx, i, rows, lh, L.w, 0, '#fff');
    ctx.globalAlpha = 0.45;
    ctx.drawImage(base, L.x - base.pad, top - base.pad);
    ctx.globalAlpha = 1;
    const font = parseInt(ctx.font.match(/(\d+)px/)[1], 10);
    const edge = s.softFill ? font * 0.9 : 0;
    // Слово, которое поют сейчас, — чуть выше; долгое ещё и светится.
    let liftWord = null, glow = 0;
    if (s.emphasis) {
      for (const [a, b] of words(text)) {
        if (pos >= a && pos < b) {
          const t0 = tm.at ? timeAt(tm, a) : 0, t1 = timeAt(tm, b);
          liftWord = [a, b];
          glow = Math.min(1, Math.max(0, (t1 - t0 - 600) / 800));
          break;
        }
      }
    }
    rows.forEach((r, k) => {
      const rowText = text.slice(r.a, r.b);
      const rowW = ctx.measureText(rowText).width;
      const x0 = L.center ? L.x + (L.w - rowW) / 2 : L.x;
      const baseY = top + k * lh + lh * 0.78;
      let fillX;
      if (pos <= r.a) fillX = x0 - edge - 1;
      else if (pos >= r.b) fillX = x0 + rowW + edge;
      else {
        const whole = Math.floor(pos);
        const w0 = ctx.measureText(text.slice(r.a, whole)).width;
        const cw = whole < text.length ? ctx.measureText(text[whole]).width : 0;
        fillX = x0 + w0 + cw * (pos - whole);
      }
      if (fillX <= x0 - edge) return;
      ctx.save();
      ctx.textAlign = 'left';
      ctx.fillStyle = s.fillColor;
      // Мягкий край: краска тает на ширину буквы.
      if (edge > 0) {
        const gr = ctx.createLinearGradient(fillX - edge, 0, fillX, 0);
        gr.addColorStop(0, s.fillColor);
        gr.addColorStop(1, hexAlpha(s.fillColor, 0));
        ctx.fillStyle = gr;
      }
      ctx.beginPath();
      ctx.rect(x0 - font, baseY - lh, fillX - x0 + font, lh * 1.5);
      ctx.clip();
      if (liftWord && liftWord[0] < r.b && liftWord[1] > r.a) {
        // Текст до слова, само слово (выше и со свечением), текст после.
        const a = Math.max(r.a, liftWord[0]), b = Math.min(r.b, liftWord[1]);
        const xa = x0 + ctx.measureText(text.slice(r.a, a)).width;
        ctx.fillText(text.slice(r.a, a), x0, baseY);
        ctx.save();
        if (glow > 0) { ctx.shadowColor = hexAlpha(s.fillColor, 0.9 * glow); ctx.shadowBlur = font * 0.35 * glow; }
        ctx.fillText(text.slice(a, b), xa, baseY - font * 0.035);
        ctx.restore();
        ctx.fillText(text.slice(b, r.b), xa + ctx.measureText(text.slice(a, b)).width, baseY);
      } else {
        ctx.fillText(rowText, x0, baseY);
      }
      ctx.restore();
    });
  }

  /** Весь кадр в момент [t] (мс песни). */
  draw(ctx, W, H, t) {
    const g = this.geometry(W, H);
    this.drawBackground(ctx, W, H, t);
    this.drawCover(ctx, g, t);
    this.drawInfo(ctx, g, t);
    this.drawLyrics(ctx, g, t);
  }
}

function timeAt(tm, p) {
  const { ms, pos } = tm;
  if (!ms.length) return 0;
  if (p <= pos[0]) return ms[0];
  for (let k = 1; k < pos.length; k++) {
    if (pos[k] >= p) {
      const dp = pos[k] - pos[k - 1];
      return dp <= 0 ? ms[k] : ms[k - 1] + (ms[k] - ms[k - 1]) * (p - pos[k - 1]) / dp;
    }
  }
  return ms[ms.length - 1];
}

function hexAlpha(hex, a) {
  const n = parseInt(hex.slice(1), 16);
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${a})`;
}

function fmt(ms) {
  const s = Math.max(0, Math.floor(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}
