// Вкладка «Музыка»: моя музыка, очередь, плеер и текст песни в такт.
import * as lib from './library.js';
import { Player, formatTime } from './player.js';
import { findLyrics, searchLyrics, findCover } from './lyrics.js';
import { lineTiming, songTempo, words, parseLrc, parseTtml, plainLines } from './karaoke.js';
import { VideoTab } from './video.js';
import * as gyt from './google.js';

const $ = id => document.getElementById(id);
const player = new Player();
let tracks = [];
let current = null;
let order = [];
let shuffle = localStorage.getItem('shuffle') === '1';
let repeat = localStorage.getItem('repeat') || 'off'; // off | all | one
const coverUrls = new Map();

// ---------- Вкладки ----------
const video = new VideoTab({ pauseMusic: () => player.pause(), save: t => saveTrack(t), lyricsFor: t => ensureLyrics(t) });
function showView(name) {
  document.querySelectorAll('.tab').forEach(b => b.classList.toggle('active', b.dataset.view === name));
  document.querySelectorAll('.view').forEach(v => v.classList.toggle('active', v.id === `view-${name}`));
  if (name === 'video') video.shown(); else video.hidden();
}
document.querySelectorAll('.tab').forEach(b => b.onclick = () => showView(b.dataset.view));

// ---------- Окно ----------
const dlg = $('dlg');
function ask(title, body, okText = 'Готово') {
  $('dlg-title').textContent = title;
  $('dlg-body').replaceChildren(...[].concat(body));
  $('dlg-ok').textContent = okText;
  $('dlg-ok').hidden = !okText;
  dlg.returnValue = '';
  dlg.showModal();
  return new Promise(ok => dlg.addEventListener('close', () => ok(dlg.returnValue === 'ok'), { once: true }));
}
function el(tag, props = {}, ...kids) {
  const e = Object.assign(document.createElement(tag), props);
  e.append(...kids);
  return e;
}

// ---------- Обложки ----------
function coverSrc(t) {
  if (t.cover) {
    if (!coverUrls.has(t.id)) coverUrls.set(t.id, URL.createObjectURL(t.cover));
    return coverUrls.get(t.id);
  }
  return t.coverUrl || '';
}
async function ensureCover(t) {
  if (t.cover || t.coverTried) return;
  t.coverTried = true;
  const url = await findCover(t.title, t.artist);
  if (url) {
    try {
      const r = await fetch(url);
      if (r.ok) t.cover = await r.blob();
    } catch { /* без обложки */ }
  }
  await saveTrack(t);
  renderLibrary();
  if (t === current) showNow();
}

// ---------- Моя музыка ----------
async function saveTrack(t) { await lib.put(t); }

async function load() {
  tracks = await lib.all();
  renderLibrary();
  const last = tracks.find(t => t.id === localStorage.getItem('last'));
  if (last) select(last, false);
}

function visible() {
  const q = $('lib-search').value.trim().toLowerCase();
  const pl = $('lib-filter').value;
  return tracks.filter(t => (!pl || t.playlists?.includes(pl)) && (!q || `${t.title} ${t.artist}`.toLowerCase().includes(q)));
}

function renderFilter() {
  const names = [...new Set(tracks.flatMap(t => t.playlists || []))].sort((a, b) => a.localeCompare(b));
  const sel = $('lib-filter'), cur = sel.value;
  sel.replaceChildren(el('option', { value: '', textContent: `Вся музыка (${tracks.length})` }),
    ...names.map(n => el('option', { value: n, textContent: `${n} (${tracks.filter(t => t.playlists?.includes(n)).length})` })));
  sel.value = names.includes(cur) ? cur : '';
  sel.hidden = !names.length;
}

function renderLibrary() {
  renderFilter();
  const list = visible();
  $('drop-hint').hidden = tracks.length > 0;
  $('lib-list').replaceChildren(...list.map(t => {
    const src = coverSrc(t);
    const pic = src ? el('img', { src, alt: '', loading: 'lazy' }) : el('div', { className: 'ph', textContent: t.kind === 'youtube' ? '▶' : '♪' });
    const del = el('button', { className: 'del', title: 'Убрать', textContent: '✕' });
    del.onclick = async e => {
      e.stopPropagation();
      if (!await ask('Убрать песню?', el('div', { textContent: `${t.title}${t.artist ? ` — ${t.artist}` : ''}` }), 'Убрать')) return;
      await lib.remove(t.id);
      tracks = tracks.filter(x => x !== t);
      if (current === t) { player.pause(); current = null; showNow(); }
      renderLibrary();
    };
    const li = el('li', { className: t === current ? 'playing' : '' }, pic,
      el('div', { className: 't' }, el('div', { textContent: t.title }), el('div', { className: 'a', textContent: [t.artist, t.kind === 'youtube' ? 'YouTube' : ''].filter(Boolean).join(' · ') })),
      del);
    li.onclick = () => select(t, true);
    return li;
  }));
}

async function addFiles(files) {
  const audio = [...files].filter(f => f.type.startsWith('audio/') || /\.(mp3|m4a|aac|ogg|opus|wav|flac|webm)$/i.test(f.name));
  if (!audio.length) return;
  $('drop-hint').hidden = false;
  $('drop-hint').textContent = `Добавляю ${audio.length}…`;
  let first = null;
  for (const f of audio) {
    const t = await lib.fromFile(f);
    await saveTrack(t);
    tracks.push(t);
    first ??= t;
  }
  $('drop-hint').textContent = 'Перетащите сюда аудиофайлы (mp3, m4a, ogg, wav, flac) или нажмите «Добавить песни». Песни хранятся только в этом браузере.';
  renderLibrary();
  if (!current) select(first, false);
  for (const t of audio.length ? tracks.slice(-audio.length) : []) ensureCover(t);
}

$('file-input').onchange = e => { addFiles(e.target.files); e.target.value = ''; };
$('lib-search').oninput = renderLibrary;
$('lib-filter').onchange = () => { renderLibrary(); makeOrder(); };
document.addEventListener('dragover', e => { e.preventDefault(); document.body.classList.add('dragging'); });
document.addEventListener('dragleave', e => { if (!e.relatedTarget) document.body.classList.remove('dragging'); });
document.addEventListener('drop', e => {
  e.preventDefault();
  document.body.classList.remove('dragging');
  if (document.querySelector('#view-video.active')) video.openFile(e.dataTransfer.files[0]);
  else addFiles(e.dataTransfer.files);
});

$('add-link').onclick = async () => {
  const input = el('input', { className: 'search', placeholder: 'https://www.youtube.com/watch?v=… или music.youtube.com/…' });
  const note = el('div', { className: 'small', textContent: 'Песня будет играть через плеер YouTube. Видео с текстом из неё сделать нельзя — для этого нужен аудиофайл.' });
  setTimeout(() => input.focus(), 50);
  if (!await ask('Ссылка на YouTube', [input, note], 'Добавить')) return;
  const id = lib.youtubeId(input.value);
  if (!id) { await ask('Не похоже на ссылку YouTube', el('div', { textContent: input.value }), ''); return; }
  const t = await lib.fromYoutube(id);
  await saveTrack(t);
  tracks.push(t);
  renderLibrary();
  select(t, true);
};

// ---------- Плейлисты из аккаунта Google (YouTube / YouTube Music) ----------
const ORIGIN = location.origin;
async function setupGoogle() {
  const input = el('input', { className: 'search', placeholder: '1234567890-abc….apps.googleusercontent.com', value: gyt.clientId() });
  const steps = el('ol', { className: 'steps' });
  steps.innerHTML = `
    <li>Откройте <a href="https://console.cloud.google.com/projectcreate" target="_blank">console.cloud.google.com/projectcreate</a>, имя проекта — <code>music-site</code> → «Create». Дождитесь, пока проект создастся, и выберите его вверху.</li>
    <li>Откройте <a href="https://console.cloud.google.com/apis/library/youtube.googleapis.com" target="_blank">страницу YouTube Data API v3</a> → «Enable».</li>
    <li>Откройте <a href="https://console.cloud.google.com/auth/overview" target="_blank">Google Auth Platform</a> → «Get started»: App name — <code>Music</code>, почта — ваша → Next → Audience: <b>External</b> → Next → почта ещё раз → Next → галочка → «Create».</li>
    <li>Слева «Audience» → внизу «Test users» → «Add users» → ваша почта Gmail → «Save».</li>
    <li>Слева «Clients» → «Create client» → Application type: <b>Web application</b> → в «Authorized JavaScript origins» нажмите «Add URI» и вставьте <code>${ORIGIN}</code> → «Create».</li>
    <li>Скопируйте <b>Client ID</b> (длинный, кончается на <code>.apps.googleusercontent.com</code>) и вставьте ниже.</li>`;
  const note = el('div', { className: 'small', textContent: 'Это делается один раз. При входе Google скажет «приложение не проверено» — это ваше же приложение: «Продолжить». Сайт только читает список плейлистов, ничего не меняет.' });
  if (!await ask('Подключить аккаунт Google', [steps, input, note], 'Сохранить')) return false;
  const id = input.value.trim();
  if (!/\.apps\.googleusercontent\.com$/.test(id)) { await ask('Это не Client ID', el('div', { textContent: 'Он должен заканчиваться на .apps.googleusercontent.com' }), ''); return false; }
  gyt.setClientId(id);
  return true;
}

$('add-google').onclick = async () => {
  if (!gyt.clientId() && !await setupGoogle()) return;
    let playlists;
  try {
    await gyt.signIn();
    playlists = await gyt.myPlaylists();
  } catch (e) {
    const again = el('button', { className: 'btn', type: 'button', textContent: 'Поменять Client ID' });
    again.onclick = () => { dlg.close(); setTimeout(async () => { if (await setupGoogle()) $('add-google').click(); }, 0); };
    await ask('Не получилось', [el('div', { textContent: e.message }), again], '');
    return;
  }
  const checks = el('div', { className: 'checks' }, ...playlists.map(p => el('label', {},
    (() => { const c = el('input', { type: 'checkbox', value: p.id }); c.dataset.title = p.title; return c; })(),
    el('span', { textContent: p.title }), el('span', { className: 'small', textContent: p.count != null ? `${p.count}` : '' }))));
  if (!await ask('Какие плейлисты добавить?', [checks, el('div', { className: 'small', textContent: 'Песни будут играть через плеер YouTube (нужен интернет). Видео с текстом из них сделать нельзя — для этого нужен аудиофайл.' })], 'Добавить')) return;
  const chosen = [...checks.querySelectorAll('input:checked')];
  if (!chosen.length) return;
  const hint = $('drop-hint');
  hint.hidden = false;
  let added = 0;
  const byVideo = new Map(tracks.filter(t => t.videoId).map(t => [t.videoId, t]));
  try {
    for (const c of chosen) {
      const name = c.dataset.title;
      hint.textContent = `«${name}»: загружаю список…`;
      const songs = await gyt.playlistSongs(c.value, n => { hint.textContent = `«${name}»: ${n} песен…`; });
      for (const s of songs) {
        let t = byVideo.get(s.videoId);
        if (!t) {
          t = { id: crypto.randomUUID(), kind: 'youtube', videoId: s.videoId, title: s.title, artist: s.artist, duration: null, cover: null, coverUrl: s.coverUrl, added: Date.now() + added, playlists: [] };
          tracks.push(t); byVideo.set(s.videoId, t); added++;
        }
        t.playlists = [...new Set([...(t.playlists || []), name])];
        await saveTrack(t);
      }
    }
  } catch (e) {
    await ask('Не всё добавилось', el('div', { textContent: e.message }), '');
  }
  hint.textContent = `Готово: новых песен — ${added}.`;
  setTimeout(() => { hint.hidden = tracks.length > 0; }, 4000);
  renderLibrary();
  if (chosen.length === 1) $('lib-filter').value = chosen[0].dataset.title;
  renderLibrary();
  makeOrder();
};

// ---------- Очередь ----------
function makeOrder() {
  const list = visible().slice();
  if (shuffle) {
    for (let i = list.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [list[i], list[j]] = [list[j], list[i]]; }
    const k = list.indexOf(current);
    if (k > 0) { list.splice(k, 1); list.unshift(current); }
  }
  order = list;
}
function step(dir) {
  if (!order.includes(current)) makeOrder();
  if (!order.length) return;
  let i = order.indexOf(current) + dir;
  if (i >= order.length) { if (repeat === 'off' && dir > 0) { player.pause(); return; } i = 0; }
  if (i < 0) i = order.length - 1;
  select(order[i], true);
}
$('p-next').onclick = () => step(1);
$('p-prev').onclick = () => { if (player.position() > 3000) player.seek(0); else step(-1); };
$('p-play').onclick = () => { if (current) player.toggle(); else if (tracks.length) select(visible()[0] || tracks[0], true); };
function showModes() {
  $('p-shuffle').classList.toggle('on', shuffle);
  $('p-repeat').classList.toggle('on', repeat !== 'off');
  $('p-repeat').textContent = repeat === 'one' ? '🔂' : '🔁';
  $('p-repeat').title = { off: 'Повтор выключен', all: 'Повторять все', one: 'Повторять эту' }[repeat];
}
$('p-shuffle').onclick = () => { shuffle = !shuffle; localStorage.setItem('shuffle', shuffle ? '1' : '0'); makeOrder(); showModes(); };
$('p-repeat').onclick = () => { repeat = { off: 'all', all: 'one', one: 'off' }[repeat]; localStorage.setItem('repeat', repeat); showModes(); };
showModes();
player.addEventListener('ended', () => { if (repeat === 'one') { player.seek(0); player.play(); } else step(1); });

let seeking = false;
$('p-progress').oninput = () => { seeking = true; $('p-pos').textContent = formatTime($('p-progress').value / 1000 * player.duration()); };
$('p-progress').onchange = () => { player.seek($('p-progress').value / 1000 * player.duration()); seeking = false; };
$('p-volume').value = localStorage.getItem('volume') ?? 1;
player.setVolume(+$('p-volume').value);
$('p-volume').oninput = () => { player.setVolume(+$('p-volume').value); localStorage.setItem('volume', $('p-volume').value); };
player.addEventListener('state', () => {
  $('p-play').textContent = player.playing ? '⏸' : '▶';
  const d = player.duration();
  $('p-dur').textContent = formatTime(d);
  if (!seeking) {
    $('p-pos').textContent = formatTime(player.position());
    $('p-progress').value = d ? Math.round(player.position() / d * 1000) : 0;
  }
  if (current && !current.duration && d) { current.duration = Math.round(d); saveTrack(current); }
});
document.addEventListener('keydown', e => {
  if (e.target.closest('input, textarea, dialog') || !document.querySelector('#view-music.active')) return;
  if (e.code === 'Space') { e.preventDefault(); $('p-play').click(); }
  if (e.code === 'ArrowRight') player.seek(player.position() + 5000);
  if (e.code === 'ArrowLeft') player.seek(Math.max(0, player.position() - 5000));
});

async function select(t, autoplay) {
  current = t;
  localStorage.setItem('last', t.id);
  if (!order.includes(t)) makeOrder();
  await player.load(t, autoplay);
  showNow();
  renderLibrary();
  ensureCover(t);
  if ('mediaSession' in navigator) {
    navigator.mediaSession.metadata = new MediaMetadata({ title: t.title, artist: t.artist, artwork: coverSrc(t) ? [{ src: coverSrc(t) }] : [] });
    navigator.mediaSession.setActionHandler('nexttrack', () => step(1));
    navigator.mediaSession.setActionHandler('previoustrack', () => step(-1));
  }
  if (!t.lyrics) {
    setLyricsStatus('Ищу текст…');
    await ensureLyrics(t);
    if (t === current) showLyrics();
  }
}

async function ensureLyrics(t) {
  if (t.lyrics !== undefined) return t.lyrics;
  const found = await findLyrics(t.title, t.artist, t.duration || null);
  t.lyrics = found || null;
  await saveTrack(t);
  return t.lyrics;
}

function showNow() {
  const t = current;
  const src = t ? coverSrc(t) : '';
  for (const id of ['now-cover', 'p-cover']) { $(id).src = src; $(id).style.display = src ? '' : 'none'; }
  $('now-title').textContent = t ? t.title : 'Ничего не играет';
  $('now-artist').textContent = t ? t.artist : '';
  $('p-title').textContent = t ? t.title : '—';
  $('p-artist').textContent = t ? t.artist : '';
  document.title = t ? `${t.title} — Music` : 'Music';
  showLyrics();
}

// ---------- Текст песни ----------
let rows = []; // [{el, inks:[{el,a,b}], timing}]
let lastIdx = -2;

function setLyricsStatus(s) { $('lyrics-status').textContent = s; }

function showLyrics() {
  const box = $('lyrics-box');
  lastIdx = -2;
  rows = [];
  const ly = current?.lyrics;
  if (!current) { box.replaceChildren(); setLyricsStatus(''); return; }
  if (!ly?.lines?.length) {
    box.replaceChildren(el('div', { className: 'small', textContent: 'Текст не найден. Нажмите «🔎 Найти текст» или «✎ Свой текст».' }));
    setLyricsStatus('');
    return;
  }
  setLyricsStatus(`Текст: ${ly.source || 'свой'}`);
  const lines = ly.lines;
  const timed = lines.some(l => l.time != null);
  const tempo = songTempo(lines);
  const inner = el('div', { className: 'inner' });
  lines.forEach((line, i) => {
    if (!line.text.trim()) return;
    const div = el('div', { className: 'lyric' });
    const inks = [];
    let p = 0;
    for (const [a, b] of words(line.text)) {
      if (a > p) div.append(line.text.slice(p, a));
      const ink = el('span', { className: 'ink', textContent: line.text.slice(a, b) });
      ink.style.width = '0';
      div.append(el('span', { className: 'w' }, line.text.slice(a, b), ink));
      inks.push({ el: ink, a, b });
      p = b;
    }
    if (p < line.text.length) div.append(line.text.slice(p));
    const next = lines.slice(i + 1).find(l => l.time != null)?.time ?? null;
    const row = { el: div, inks, line, timing: timed && line.time != null ? lineTiming(line, next, tempo) : null, index: i };
    if (timed) div.onclick = () => { if (line.time != null) { player.seek(line.time); if (!player.playing) player.play(); } };
    rows.push(row);
    inner.append(div);
  });
  box.replaceChildren(inner);
}

function tick() {
  requestAnimationFrame(tick);
  if (!rows.length || !document.querySelector('#view-music.active')) return;
  if (!rows[0].timing) return;
  const t = player.position();
  let idx = -1;
  for (let k = 0; k < rows.length; k++) if (rows[k].line.time <= t) idx = k; else break;
  if (idx !== lastIdx) {
    rows.forEach((r, k) => {
      r.el.classList.toggle('done', k < idx);
      r.el.classList.toggle('ahead', k > idx);
      if (k !== idx) for (const ink of r.inks) ink.el.style.width = k < idx ? '100%' : '0';
    });
    const box = $('lyrics-box');
    const target = rows[Math.max(0, idx)].el;
    box.firstChild.style.transform = `translateY(${Math.round(box.clientHeight * 0.3 - target.offsetTop)}px)`;
    lastIdx = idx;
  }
  if (idx >= 0) {
    const r = rows[idx];
    const pos = r.timing.at(t);
    for (const ink of r.inks) ink.el.style.width = `${Math.max(0, Math.min(1, (pos - ink.a) / (ink.b - ink.a))) * 100}%`;
  }
}
requestAnimationFrame(tick);
new ResizeObserver(() => { lastIdx = -2; }).observe($('lyrics-box'));

$('lyrics-find').onclick = async () => {
  if (!current) return;
  const input = el('input', { className: 'search', value: `${current.artist} ${current.title}`.trim() });
  const go = el('button', { className: 'btn', type: 'button', textContent: 'Искать' });
  const results = el('div', { className: 'results' });
  let chosen = null;
  const search = async () => {
    results.replaceChildren(el('div', { className: 'small', textContent: 'Ищу…' }));
    try {
      const list = await searchLyrics(input.value);
      if (!list.length) { results.replaceChildren(el('div', { className: 'small', textContent: 'Ничего не нашлось.' })); return; }
      results.replaceChildren(...list.map(o => {
        const b = el('button', { type: 'button', textContent: o.label });
        b.onclick = () => { chosen = o.get(); dlg.close('ok'); };
        return b;
      }));
    } catch { results.replaceChildren(el('div', { className: 'small', textContent: 'Не получилось — проверьте интернет.' })); }
  };
  go.onclick = search;
  input.onkeydown = e => { if (e.key === 'Enter') { e.preventDefault(); search(); } };
  search();
  await ask('Найти текст', [el('div', { className: 'row' }, input, go), results], '');
  if (dlg.returnValue === 'ok' && chosen) {
    current.lyrics = chosen;
    await saveTrack(current);
    showLyrics();
  }
};

$('lyrics-paste').onclick = async () => {
  if (!current) return;
  const area = el('textarea', { rows: 12, className: 'search', placeholder: '[00:12.30] Первая строка\n[00:15.80] Вторая строка\n\nили просто текст (тогда без закраски), или файл .lrc / .ttml' });
  const file = el('input', { type: 'file', accept: '.lrc,.ttml,.xml,.txt' });
  file.onchange = async () => { area.value = await file.files[0].text(); };
  if (!await ask('Свой текст', [area, file])) return;
  const s = area.value.trim();
  if (!s) return;
  let lines;
  if (s.startsWith('<')) lines = parseTtml(s) || plainLines(s.replace(/<[^>]+>/g, ' '));
  else if (/\[\d+:\d+/.test(s)) lines = parseLrc(s);
  else lines = plainLines(s);
  current.lyrics = { lines, source: 'свой' };
  await saveTrack(current);
  showLyrics();
};

$('to-video').onclick = () => {
  if (!current) return;
  showView('video');
  video.open(current);
};

load();
