// Вкладка «Видео с текстом»: настройки, просмотр и запись видео прямо в браузере.
import { Scene, FORMATS, DEFAULT_STYLE } from './render.js';
import { formatTime } from './player.js';
import * as lib from './library.js';

const $ = id => document.getElementById(id);
const PREVIEW_SCALE = 0.5;

export class VideoTab {
  constructor({ pauseMusic, save, lyricsFor }) {
    this.pauseMusic = pauseMusic; this.save = save; this.lyricsFor = lyricsFor;
    this.scene = new Scene();
    this.track = null;
    this.audio = new Audio();
    this.audio.preload = 'auto';
    this.canvas = $('stage');
    this.ctx = this.canvas.getContext('2d');
    this.levels = new Uint8Array(1024);
    this.from = 0; this.to = 1;
    this.visible = false;
    this.recorder = null;
    try { this.style = { ...DEFAULT_STYLE, ...JSON.parse(localStorage.getItem('videoStyle') || '{}') }; }
    catch { this.style = { ...DEFAULT_STYLE }; }
    this.bindSettings();
    this.audio.addEventListener('play', () => this.showPlay());
    this.audio.addEventListener('pause', () => this.showPlay());
    $('v-play').onclick = () => this.togglePlay();
    $('v-export').onclick = () => (this.recorder ? this.stopExport() : this.export());
    $('v-file').onchange = e => { this.openFile(e.target.files[0]); e.target.value = ''; };
    $('v-cover').onchange = async e => {
      const f = e.target.files[0];
      e.target.value = '';
      if (!f) return;
      if (this.track) { this.track.cover = f; this.save(this.track); }
      this.scene.setCover(await this.image(f));
    };
    for (const id of ['v-from', 'v-to']) $(id).oninput = () => this.segmentChanged(id);
    this.canvas.onclick = () => this.togglePlay();
    this.draw = this.draw.bind(this);
    requestAnimationFrame(this.draw);
    this.updateSegment();
  }

  // ---------- Настройки ----------
  bindSettings() {
    document.querySelectorAll('#v-settings .pills').forEach(p => {
      p.querySelectorAll('button').forEach(b => b.onclick = () => {
        const v = b.dataset.v;
        this.style[p.dataset.key] = v === 'true' ? true : v === 'false' ? false : v;
        this.applyStyle();
      });
    });
    document.querySelectorAll('#v-settings [data-num]').forEach(r => r.oninput = () => {
      this.style[r.dataset.num] = +r.value;
      this.applyStyle();
    });
    $('v-bgcolor').oninput = e => { this.style.bgColor = e.target.value; this.style.background = 'color'; this.applyStyle(); };
    $('v-fillcolor').oninput = e => { this.style.fillColor = e.target.value; this.applyStyle(); };
    $('v-reset').onclick = () => { this.style = { ...DEFAULT_STYLE }; this.applyStyle(); };
    this.applyStyle();
  }

  applyStyle() {
    const s = this.style;
    localStorage.setItem('videoStyle', JSON.stringify(s));
    document.querySelectorAll('#v-settings .pills').forEach(p => {
      p.querySelectorAll('button').forEach(b => b.classList.toggle('on', String(s[p.dataset.key]) === b.dataset.v));
    });
    const sec = ms => `${ms > 0 ? '+' : ''}${(ms / 1000).toFixed(1).replace('.', ',')} с`;
    const labels = {
      dim: v => `${Math.round(v * 100)}%`, textSize: v => `${Math.round(v * 100)}%`,
      fillSpeed: v => `×${v.toFixed(2).replace('.', ',')}`, fillShift: sec, lineShift: sec,
    };
    document.querySelectorAll('#v-settings [data-num]').forEach(r => {
      r.value = s[r.dataset.num];
      document.querySelector(`[data-val="${r.dataset.num}"]`).textContent = labels[r.dataset.num](s[r.dataset.num]);
    });
    $('v-bgcolor').value = s.bgColor;
    $('v-fillcolor').value = s.fillColor;
    this.scene.setStyle(s);
    if (!this.recorder) this.resize(PREVIEW_SCALE);
  }

  /** Размер холста: формат × качество × [scale]. */
  resize(scale) {
    const [w, h] = FORMATS[this.style.format];
    const k = (this.style.quality === 'sd' ? 720 / 1080 : 1) * scale;
    const W = Math.round(w * k / 2) * 2, H = Math.round(h * k / 2) * 2;
    if (this.canvas.width !== W || this.canvas.height !== H) {
      this.canvas.width = W; this.canvas.height = H;
      this.canvas.style.aspectRatio = `${w} / ${h}`;
    }
  }

  // ---------- Песня ----------
  async image(blob) {
    try { return await createImageBitmap(blob); } catch { return null; }
  }

  async open(track) {
    if (this.recorder) return;
    this.pauseMusic();
    this.audio.pause();
    if (track.kind !== 'file') {
      $('v-song').textContent = 'Эта песня — ссылка YouTube: браузер не даёт взять из неё звук. Для видео откройте аудиофайл этой песни.';
      return;
    }
    this.track = track;
    if (this.url) URL.revokeObjectURL(this.url);
    this.url = URL.createObjectURL(track.blob);
    this.audio.src = this.url;
    await new Promise(ok => { this.audio.onloadedmetadata = ok; this.audio.onerror = ok; });
    this.duration = Number.isFinite(this.audio.duration) ? this.audio.duration * 1000 : track.duration || 0;
    this.scene.title = track.title; this.scene.artist = track.artist; this.scene.durationMs = this.duration;
    this.scene.setCover(track.cover ? await this.image(track.cover) : null);
    this.scene.setLines([]);
    this.from = 0; this.to = 1;
    $('v-from').value = 0; $('v-to').value = 1;
    this.updateSegment();
    $('v-song').textContent = `${track.title}${track.artist ? ` — ${track.artist}` : ''} · ищу текст…`;
    const ly = await this.lyricsFor(track);
    if (track !== this.track) return;
    const timed = ly?.lines?.some(l => l.time != null);
    this.scene.setLines(timed ? ly.lines : []);
    $('v-song').textContent = `${track.title}${track.artist ? ` — ${track.artist}` : ''} · ${timed ? `текст: ${ly.source}` : 'нет текста со временем строк — добавьте его во вкладке «Музыка» (✎ Свой текст)'}`;
    // Начать с первой строки текста.
    const first = timed ? ly.lines.find(l => l.time != null && l.text.trim()) : null;
    if (first && this.duration) {
      this.from = Math.max(0, (first.time - 2000) / this.duration);
      $('v-from').value = this.from;
      this.updateSegment();
    }
    this.audio.currentTime = this.from * this.duration / 1000;
  }

  async openFile(file) {
    if (!file) return;
    const t = await lib.fromFile(file);
    await this.save(t);
    this.open(t);
  }

  segmentChanged(id) {
    let a = +$('v-from').value, b = +$('v-to').value;
    if (b - a < 0.01) { if (id === 'v-from') a = Math.max(0, b - 0.01); else b = Math.min(1, a + 0.01); }
    $('v-from').value = a; $('v-to').value = b;
    this.from = a; this.to = b;
    this.updateSegment();
    if (this.duration) this.audio.currentTime = (id === 'v-from' ? a : Math.max(a, b - 0.01)) * this.duration / 1000;
  }
  updateSegment() {
    const d = this.duration || 0;
    $('v-from-l').textContent = formatTime(this.from * d);
    $('v-to-l').textContent = formatTime(this.to * d);
  }

  // ---------- Звук ----------
  graph() {
    if (!this.actx) {
      this.actx = new AudioContext();
      const src = this.actx.createMediaElementSource(this.audio);
      this.analyser = this.actx.createAnalyser();
      this.analyser.fftSize = 2048;
      this.analyser.smoothingTimeConstant = 0.7;
      this.recDest = this.actx.createMediaStreamDestination();
      src.connect(this.analyser);
      this.analyser.connect(this.actx.destination);
      src.connect(this.recDest);
    }
    if (this.actx.state === 'suspended') this.actx.resume();
  }

  togglePlay() {
    if (!this.track || this.recorder) return;
    if (this.audio.paused) {
      this.pauseMusic();
      this.graph();
      const t = this.audio.currentTime * 1000;
      if (t < this.from * this.duration || t >= this.to * this.duration - 50) this.audio.currentTime = this.from * this.duration / 1000;
      this.audio.play();
    } else this.audio.pause();
  }
  showPlay() { $('v-play').textContent = this.audio.paused ? '▶ Смотреть' : '⏸ Пауза'; }

  shown() { this.visible = true; }
  hidden() { this.visible = false; if (!this.recorder) this.audio.pause(); }

  // ---------- Кадры ----------
  draw() {
    requestAnimationFrame(this.draw);
    if (!this.visible && !this.recorder) return;
    this.frame();
  }

  frame() {
    const t = this.audio.currentTime * 1000;
    if (!this.audio.paused && this.duration && t >= this.to * this.duration) {
      if (this.recorder) this.stopExport(); else this.audio.pause();
    }
    if (this.analyser && !this.audio.paused) {
      this.analyser.getByteFrequencyData(this.levels);
      this.scene.levels = this.levels;
    } else if (!this.scene.levels) this.scene.levels = null;
    const { width: W, height: H } = this.canvas;
    this.scene.draw(this.ctx, W, H, t);
    $('v-time').textContent = this.duration ? `${formatTime(t)} / ${formatTime(this.to * this.duration)}` : '';
  }

  // ---------- Запись ----------
  mime() {
    const list = ['video/mp4;codecs=avc1.640028,mp4a.40.2', 'video/mp4;codecs=avc1,mp4a', 'video/mp4',
      'video/webm;codecs=vp9,opus', 'video/webm;codecs=vp8,opus', 'video/webm'];
    return list.find(m => window.MediaRecorder?.isTypeSupported?.(m)) || null;
  }

  async export() {
    const status = $('v-export-status');
    if (!this.track) { status.textContent = 'Сначала выберите песню.'; return; }
    const mime = this.mime();
    if (!mime || !this.canvas.captureStream) { status.textContent = 'Этот браузер не умеет записывать видео. Откройте сайт в Chrome, Edge или Firefox.'; return; }
    this.pauseMusic();
    this.graph();
    this.resize(1);
    const stream = this.canvas.captureStream(30);
    for (const tr of this.recDest.stream.getAudioTracks()) stream.addTrack(tr);
    const hd = this.style.quality !== 'sd';
    const chunks = [];
    this.recorder = new MediaRecorder(stream, { mimeType: mime, videoBitsPerSecond: hd ? 10_000_000 : 5_000_000, audioBitsPerSecond: 192_000 });
    this.recorder.ondataavailable = e => { if (e.data.size) chunks.push(e.data); };
    const done = new Promise(ok => { this.recorder.onstop = ok; });
    $('v-export').textContent = '■ Остановить';
    $('v-play').disabled = true;
    document.body.classList.add('exporting');
    this.audio.pause();
    this.audio.currentTime = this.from * this.duration / 1000;
    await new Promise(ok => this.audio.addEventListener('seeked', ok, { once: true }));
    this.frame();
    this.recorder.start(1000);
    await this.audio.play();
    const startedAt = performance.now();
    const total = (this.to - this.from) * this.duration;
    this.progress = setInterval(() => {
      const p = Math.min(1, (this.audio.currentTime * 1000 - this.from * this.duration) / total);
      status.textContent = `Записываю… ${Math.round(p * 100)}% · осталось ~${formatTime(total - (performance.now() - startedAt))}. Не закрывайте и не сворачивайте вкладку.`;
    }, 500);
    await done;
    clearInterval(this.progress);
    this.recorder = null;
    stream.getVideoTracks().forEach(t => t.stop());
    $('v-export').textContent = '⬇ Сохранить видео';
    $('v-play').disabled = false;
    document.body.classList.remove('exporting');
    this.resize(PREVIEW_SCALE);
    if (this.cancelled) { this.cancelled = false; status.textContent = 'Запись остановлена.'; return; }
    const type = mime.split(';')[0];
    const blob = new Blob(chunks, { type });
    const ext = type === 'video/mp4' ? 'mp4' : 'webm';
    const name = `${[this.track.artist, this.track.title].filter(Boolean).join(' - ').replace(/[\\/:*?"<>|]+/g, '_') || 'video'}.${ext}`;
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
    status.textContent = `Готово: ${name} (${(blob.size / 1048576).toFixed(1).replace('.', ',')} МБ) — файл в «Загрузках».${ext === 'webm' ? ' Формат WebM: если телефон или соцсеть его не берёт, откройте сайт в свежем Chrome — он пишет MP4.' : ''}`;
  }

  stopExport(cancel = false) {
    if (!this.recorder) return;
    if (cancel === false && this.audio.currentTime * 1000 < this.to * this.duration - 100) this.cancelled = true;
    this.audio.pause();
    if (this.recorder.state !== 'inactive') this.recorder.stop();
  }
}
