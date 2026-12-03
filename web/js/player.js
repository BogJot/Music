// Плеер: свои файлы (через <audio>, с разбором звука для полосок) и видео YouTube (встроенный плеер).

export class Player extends EventTarget {
  constructor() {
    super();
    this.audio = new Audio();
    this.audio.preload = 'auto';
    this.track = null;
    this.kind = null;
    this.volume = 1;
    this.yt = null;
    this.ytReady = null;
    this.url = null;
    for (const e of ['play', 'pause', 'ended', 'timeupdate', 'loadedmetadata']) {
      this.audio.addEventListener(e, () => { if (this.kind === 'file') this.emit(e === 'ended' ? 'ended' : 'state'); });
    }
    setInterval(() => { if (this.kind === 'youtube') this.emit('state'); }, 250);
  }
  emit(type) { this.dispatchEvent(new Event(type)); }

  /** Разбор звука для полосок (создаётся при первом нажатии — так требует браузер). */
  analyser() {
    if (!this.ctx) {
      this.ctx = new AudioContext();
      this.source = this.ctx.createMediaElementSource(this.audio);
      this.an = this.ctx.createAnalyser();
      this.an.fftSize = 2048;
      this.an.smoothingTimeConstant = 0.75;
      this.source.connect(this.an);
      this.an.connect(this.ctx.destination);
    }
    if (this.ctx.state === 'suspended') this.ctx.resume();
    return this.an;
  }

  async loadYoutubeApi() {
    if (!this.ytReady) this.ytReady = new Promise(ok => {
      window.onYouTubeIframeAPIReady = ok;
      const s = document.createElement('script');
      s.src = 'https://www.youtube.com/iframe_api';
      document.head.appendChild(s);
    });
    await this.ytReady;
  }

  async load(track, autoplay = true) {
    this.pause();
    this.track = track;
    this.kind = track.kind;
    document.getElementById('yt-holder').classList.toggle('show', track.kind === 'youtube');
    if (track.kind === 'file') {
      if (this.url) URL.revokeObjectURL(this.url);
      this.url = URL.createObjectURL(track.blob);
      this.audio.src = this.url;
      this.audio.volume = this.volume;
      if (autoplay) { this.analyser(); await this.audio.play().catch(() => {}); }
    } else {
      await this.loadYoutubeApi();
      if (!this.yt) {
        await new Promise(ok => {
          this.yt = new YT.Player('yt', {
            videoId: track.videoId,
            playerVars: { autoplay: autoplay ? 1 : 0, playsinline: 1, rel: 0 },
            events: {
              onReady: () => { this.yt.setVolume(this.volume * 100); ok(); },
              onError: () => this.emit('ended'), // видео нельзя встроить или удалено — следующая
              onStateChange: e => { if (e.data === YT.PlayerState.ENDED) this.emit('ended'); else this.emit('state'); },
            },
          });
        });
      } else if (autoplay) this.yt.loadVideoById(track.videoId); else this.yt.cueVideoById(track.videoId);
    }
    this.emit('state');
  }

  get playing() {
    if (this.kind === 'file') return !this.audio.paused;
    if (this.kind === 'youtube' && this.yt?.getPlayerState) return this.yt.getPlayerState() === 1;
    return false;
  }
  play() {
    if (this.kind === 'file') { this.analyser(); this.audio.play(); }
    else this.yt?.playVideo?.();
    this.emit('state');
  }
  pause() {
    if (this.kind === 'file') this.audio.pause();
    else if (this.kind === 'youtube') this.yt?.pauseVideo?.();
  }
  toggle() { this.playing ? this.pause() : this.play(); }
  /** Позиция, мс. */
  position() {
    if (this.kind === 'file') return this.audio.currentTime * 1000;
    if (this.kind === 'youtube' && this.yt?.getCurrentTime) return this.yt.getCurrentTime() * 1000;
    return 0;
  }
  duration() {
    if (this.kind === 'file') return Number.isFinite(this.audio.duration) ? this.audio.duration * 1000 : (this.track?.duration || 0);
    if (this.kind === 'youtube' && this.yt?.getDuration) return this.yt.getDuration() * 1000;
    return 0;
  }
  seek(ms) {
    if (this.kind === 'file') this.audio.currentTime = ms / 1000;
    else this.yt?.seekTo?.(ms / 1000, true);
    this.emit('state');
  }
  setVolume(v) {
    this.volume = v;
    this.audio.volume = v;
    this.yt?.setVolume?.(v * 100);
  }
}

export function formatTime(ms) {
  if (!Number.isFinite(ms) || ms < 0) ms = 0;
  const s = Math.floor(ms / 1000);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}
