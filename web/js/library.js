// Моя музыка: песни хранятся в этом браузере (IndexedDB).

const DB = 'music', STORE = 'tracks';
let dbp = null;
function db() {
  if (!dbp) dbp = new Promise((ok, fail) => {
    const r = indexedDB.open(DB, 1);
    r.onupgradeneeded = () => r.result.createObjectStore(STORE, { keyPath: 'id' });
    r.onsuccess = () => ok(r.result);
    r.onerror = () => fail(r.error);
  });
  return dbp;
}
async function tx(mode, fn) {
  const d = await db();
  return new Promise((ok, fail) => {
    const t = d.transaction(STORE, mode);
    const res = fn(t.objectStore(STORE));
    t.oncomplete = () => ok(res?.result ?? res);
    t.onerror = () => fail(t.error);
  });
}
export const all = async () => (await tx('readonly', s => s.getAll())).sort((a, b) => a.added - b.added);
export const put = track => tx('readwrite', s => s.put(track));
export const remove = id => tx('readwrite', s => s.delete(id));

// ---------- Теги mp3 (ID3v2): название, исполнитель, обложка ----------

function syncsafe(b, o) { return (b[o] << 21) | (b[o + 1] << 14) | (b[o + 2] << 7) | b[o + 3]; }
function decodeText(bytes) {
  const enc = bytes[0];
  const body = bytes.subarray(1);
  const label = enc === 1 ? 'utf-16' : enc === 2 ? 'utf-16be' : enc === 3 ? 'utf-8' : 'latin1';
  return new TextDecoder(label).decode(body).replace(/\0+$/, '').split('\0')[0].trim();
}

export async function readTags(file) {
  const out = {};
  try {
    const head = new Uint8Array(await file.slice(0, 10).arrayBuffer());
    if (head[0] !== 0x49 || head[1] !== 0x44 || head[2] !== 0x33) return out;
    const ver = head[3];
    const size = syncsafe(head, 6);
    const b = new Uint8Array(await file.slice(10, 10 + size).arrayBuffer());
    let p = 0;
    while (p + 10 <= b.length) {
      const id = String.fromCharCode(b[p], b[p + 1], b[p + 2], b[p + 3]);
      if (!/^[A-Z0-9]{4}$/.test(id)) break;
      const len = ver === 4 ? syncsafe(b, p + 4) : (b[p + 4] << 24) | (b[p + 5] << 16) | (b[p + 6] << 8) | b[p + 7];
      const data = b.subarray(p + 10, p + 10 + len);
      if (id === 'TIT2') out.title = decodeText(data);
      if (id === 'TPE1') out.artist = decodeText(data);
      if (id === 'APIC' && !out.cover) {
        const enc = data[0];
        let q = 1;
        while (q < data.length && data[q] !== 0) q++;
        const mime = new TextDecoder('latin1').decode(data.subarray(1, q)) || 'image/jpeg';
        q += 2; // ноль после типа и вид картинки
        if (enc === 1 || enc === 2) { while (q + 1 < data.length && !(data[q] === 0 && data[q + 1] === 0)) q += 2; q += 2; }
        else { while (q < data.length && data[q] !== 0) q++; q++; }
        out.cover = new Blob([data.subarray(q)], { type: mime.includes('/') ? mime : `image/${mime.toLowerCase()}` });
      }
      p += 10 + len;
    }
  } catch { /* без тегов */ }
  return out;
}

/** Длина аудиофайла (мс). */
export function durationOf(blob) {
  return new Promise(ok => {
    const a = new Audio();
    const url = URL.createObjectURL(blob);
    a.preload = 'metadata';
    a.onloadedmetadata = () => { ok(Number.isFinite(a.duration) ? Math.round(a.duration * 1000) : null); URL.revokeObjectURL(url); };
    a.onerror = () => { ok(null); URL.revokeObjectURL(url); };
    a.src = url;
  });
}

/** Песня из файла: теги или «Исполнитель - Название» из имени файла. */
export async function fromFile(file) {
  const tags = await readTags(file);
  const base = file.name.replace(/\.[^.]+$/, '').replace(/_/g, ' ');
  const dash = base.split(/\s+[-–—]\s+/);
  return {
    id: crypto.randomUUID(),
    kind: 'file',
    title: tags.title || (dash.length > 1 ? dash.slice(1).join(' - ') : base),
    artist: tags.artist || (dash.length > 1 ? dash[0] : ''),
    duration: await durationOf(file),
    blob: file,
    cover: tags.cover || null,
    added: Date.now(),
  };
}

/** Номер видео из ссылки YouTube (youtube.com/watch?v=…, youtu.be/…, music.youtube.com/…). */
export function youtubeId(link) {
  try {
    const u = new URL(link.trim());
    if (u.hostname.endsWith('youtu.be')) return u.pathname.slice(1).split('/')[0] || null;
    if (u.hostname.endsWith('youtube.com')) {
      if (u.searchParams.get('v')) return u.searchParams.get('v');
      const m = /\/(?:shorts|embed|live)\/([\w-]{6,})/.exec(u.pathname);
      if (m) return m[1];
    }
  } catch { /* не ссылка */ }
  return /^[\w-]{11}$/.test(link.trim()) ? link.trim() : null;
}

/** Песня по ссылке YouTube: название — со страницы видео (через noembed), иначе как ввели. */
export async function fromYoutube(id) {
  let title = 'Видео YouTube', artist = '';
  try {
    const r = await fetch(`https://noembed.com/embed?url=${encodeURIComponent(`https://www.youtube.com/watch?v=${id}`)}`);
    const j = await r.json();
    if (j.title) {
      const t = j.title.replace(/\s*[([](official|lyric|audio|video|music video|hd|4k)[^)\]]*[)\]]/gi, '').trim();
      const parts = t.split(/\s+[-–—]\s+/);
      if (parts.length > 1) { artist = parts[0]; title = parts.slice(1).join(' - '); }
      else { title = t; artist = (j.author_name || '').replace(/\s*-\s*Topic$/, '').replace(/VEVO$/i, ''); }
    }
  } catch { /* без названия */ }
  return { id: crypto.randomUUID(), kind: 'youtube', videoId: id, title, artist, duration: null, cover: null, coverUrl: `https://i.ytimg.com/vi/${id}/hqdefault.jpg`, added: Date.now() };
}
