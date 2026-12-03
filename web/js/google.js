// Вход через Google и плейлисты YouTube / YouTube Music (официальный YouTube Data API, только чтение).
import { GOOGLE_CLIENT_ID } from './config.js';

const SCOPE = 'https://www.googleapis.com/auth/youtube.readonly';
const API = 'https://www.googleapis.com/youtube/v3';
let token = null, tokenUntil = 0, gisReady = null;

export function clientId() { return GOOGLE_CLIENT_ID || localStorage.getItem('googleClientId') || ''; }
export function setClientId(id) { localStorage.setItem('googleClientId', id.trim()); }

function loadGis() {
  if (!gisReady) gisReady = new Promise((ok, fail) => {
    const s = document.createElement('script');
    s.src = 'https://accounts.google.com/gsi/client';
    s.onload = ok;
    s.onerror = () => { gisReady = null; fail(new Error('Не загрузился вход Google — проверьте интернет.')); };
    document.head.appendChild(s);
  });
  return gisReady;
}

/** Войти (окно Google). Токен живёт час — потом попросит снова. */
export async function signIn() {
  if (token && Date.now() < tokenUntil) return token;
  await loadGis();
  return new Promise((ok, fail) => {
    const client = google.accounts.oauth2.initTokenClient({
      client_id: clientId(),
      scope: SCOPE,
      callback: r => {
        if (r.error || !r.access_token) { fail(new Error(r.error_description || r.error || 'Вход отменён.')); return; }
        token = r.access_token;
        tokenUntil = Date.now() + (r.expires_in - 60) * 1000;
        ok(token);
      },
      error_callback: e => fail(new Error(e.type === 'popup_closed' ? 'Окно входа закрыто.' : e.type === 'popup_failed_to_open' ? 'Браузер не открыл окно входа — разрешите всплывающие окна для сайта.' : (e.message || 'Вход не удался.'))),
    });
    client.requestAccessToken();
  });
}

async function api(path, params) {
  const r = await fetch(`${API}/${path}?${new URLSearchParams(params)}`, { headers: { Authorization: `Bearer ${token}` } });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) {
    const reason = j.error?.errors?.[0]?.reason || '';
    if (r.status === 401) { token = null; throw new Error('Вход устарел — войдите ещё раз.'); }
    if (reason === 'accessNotConfigured' || /has not been used|disabled/.test(j.error?.message || '')) throw new Error('В Google Cloud не включён «YouTube Data API v3» (шаг 2 инструкции).');
    if (reason === 'quotaExceeded') throw new Error('Google исчерпал лимит запросов на сегодня — попробуйте завтра.');
    throw new Error(j.error?.message || `Ошибка ${r.status}`);
  }
  return j;
}

async function* pages(path, params) {
  let pageToken = '';
  for (let i = 0; i < 100; i++) {
    const j = await api(path, { ...params, maxResults: '50', ...(pageToken ? { pageToken } : {}) });
    yield j;
    pageToken = j.nextPageToken;
    if (!pageToken) break;
  }
}

/** Мои плейлисты (созданные в YouTube Music тоже видны) + «Понравившиеся». */
export async function myPlaylists() {
  const out = [{ id: 'LL', title: 'Понравившиеся', count: null }];
  for await (const j of pages('playlists', { part: 'snippet,contentDetails', mine: 'true' })) {
    for (const p of j.items || []) out.push({ id: p.id, title: p.snippet.title, count: p.contentDetails?.itemCount ?? null });
  }
  return out;
}

const cleanTitle = t => t.replace(/\s*[([](official|lyric|audio|video|music video|hd|4k|visualizer)[^)\]]*[)\]]/gi, '').trim();

/** Песни плейлиста: {videoId, title, artist, coverUrl}. */
export async function playlistSongs(id, onCount) {
  const out = [];
  for await (const j of pages('playlistItems', { part: 'snippet,contentDetails,status', playlistId: id })) {
    for (const it of j.items || []) {
      const s = it.snippet, vid = it.contentDetails?.videoId || s.resourceId?.videoId;
      if (!vid || s.title === 'Deleted video' || s.title === 'Private video') continue;
      let title = cleanTitle(s.title), artist = (s.videoOwnerChannelTitle || '').replace(/\s*-\s*Topic$/, '').replace(/VEVO$/i, '').trim();
      const parts = title.split(/\s+[-–—]\s+/);
      const squash = x => x.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
      if (parts.length > 1 && (!artist || squash(parts[0]).includes(squash(artist)) || squash(artist).includes(squash(parts[0])))) {
        artist = parts[0]; title = parts.slice(1).join(' - ');
      }
      const th = s.thumbnails || {};
      out.push({ videoId: vid, title, artist, coverUrl: (th.maxres || th.standard || th.high || th.medium || th.default)?.url || `https://i.ytimg.com/vi/${vid}/hqdefault.jpg` });
    }
    onCount?.(out.length);
  }
  return out;
}
