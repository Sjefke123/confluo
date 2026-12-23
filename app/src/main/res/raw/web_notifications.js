// Android's web view has no notifications. This provides the standard Notification API and passes what the site
// itself wants to show as a notification to the Confluo inbox. It also tells whether the microphone or camera is in
// use, so that a call can go on in the background. It reads nothing else on the page.
(() => {
  if (window.top !== window || !window.confluo) return;
  const shown = new Map();
  const post = (title, options, notification) => {
    title = String(title || '');
    if (notification) {
      shown.delete(title);
      shown.set(title, notification);
      if (shown.size > 100) shown.delete(shown.keys().next().value);
    }
    window.confluo.postMessage(JSON.stringify({ title, body: String((options && options.body) || '') }));
  };
  class ConfluoNotification extends EventTarget {
    constructor(title, options = {}) {
      super();
      this.title = String(title);
      this.body = String(options.body || '');
      this.tag = String(options.tag || '');
      this.icon = String(options.icon || '');
      this.data = options.data === undefined ? null : options.data;
      this.silent = !!options.silent;
      this.onclick = this.onclose = this.onerror = this.onshow = null;
      post(title, options, this);
      setTimeout(() => this.fire('show'), 0);
    }
    fire(type) {
      const event = new Event(type, { cancelable: true });
      this.dispatchEvent(event);
      if (typeof this['on' + type] === 'function') this['on' + type](event);
    }
    close() { setTimeout(() => this.fire('close'), 0); }
    static get permission() { return 'granted'; }
    static get maxActions() { return 0; }
    static requestPermission(callback) {
      if (callback) callback('granted');
      return Promise.resolve('granted');
    }
  }
  Object.defineProperty(window, 'Notification', { value: ConfluoNotification, writable: true, configurable: true });
  if (window.ServiceWorkerRegistration) {
    ServiceWorkerRegistration.prototype.showNotification = function (title, options) { post(title, options); return Promise.resolve(); };
    ServiceWorkerRegistration.prototype.getNotifications = () => Promise.resolve([]);
  }
  if (navigator.permissions) {
    const query = navigator.permissions.query.bind(navigator.permissions);
    navigator.permissions.query = (d) => d && d.name === 'notifications'
      ? Promise.resolve(Object.assign(new EventTarget(), { name: 'notifications', state: 'granted', onchange: null })) : query(d);
  }
  if (navigator.mediaDevices && window.MediaStreamTrack) {
    const live = new Set();
    let timer = 0, last = '0,0';
    const report = () => {
      clearTimeout(timer);
      timer = setTimeout(() => {
        const count = (kind) => [...live].filter((t) => t.kind === kind).length;
        const now = count('audio') + ',' + count('video');
        if (now === last) return;
        last = now;
        window.confluo.postMessage(JSON.stringify({ type: 'capture', audio: count('audio') > 0, video: count('video') > 0 }));
      }, 200);
    };
    const add = (track) => {
      live.add(track);
      track.addEventListener('ended', () => { live.delete(track); report(); });
      report();
    };
    const getUserMedia = MediaDevices.prototype.getUserMedia;
    MediaDevices.prototype.getUserMedia = async function (constraints) {
      const stream = await getUserMedia.call(this, constraints);
      stream.getTracks().forEach(add);
      return stream;
    };
    const { stop, clone } = MediaStreamTrack.prototype;
    MediaStreamTrack.prototype.stop = function () { stop.call(this); if (live.delete(this)) report(); };
    MediaStreamTrack.prototype.clone = function () { const copy = clone.call(this); if (live.has(this)) add(copy); return copy; };
  }
  // Android's web view cannot save files that exist only inside the page, so remember them for confluoSave.
  const blobs = new Map(), names = new Map();
  const { createObjectURL, revokeObjectURL } = URL;
  URL.createObjectURL = function (object) {
    const url = createObjectURL.call(URL, object);
    if (object instanceof Blob) blobs.set(url, object);
    return url;
  };
  URL.revokeObjectURL = function (url) {
    revokeObjectURL.call(URL, url);
    // Sites clean up right after the tap, before the download was handled.
    if (blobs.has(url)) setTimeout(() => { blobs.delete(url); names.delete(url); }, 15000);
  };
  const note = (link) => { if (link && link.download && /^(blob|data):/.test(link.href)) names.set(link.href, link.download); };
  document.addEventListener('click', (e) => note(e.target && e.target.closest && e.target.closest('a[download]')), true);
  const { click } = HTMLElement.prototype;
  HTMLAnchorElement.prototype.click = function () { note(this); return click.call(this); };
  const { dispatchEvent } = EventTarget.prototype;
  HTMLAnchorElement.prototype.dispatchEvent = function (event) { if (event && event.type === 'click') note(this); return dispatchEvent.call(this, event); };
  Object.defineProperty(window, 'confluoSave', { value: async (url, id) => {
    const send = (part) => window.confluo.postMessage(JSON.stringify(Object.assign({ type: 'file', id }, part)));
    try {
      const name = names.get(url) || '';
      const blob = blobs.get(url) || await (await fetch(url)).blob();
      const size = 384 * 1024;
      for (let at = 0; at === 0 || at < blob.size; at += size) {
        const data = await new Promise((resolve, reject) => {
          const reader = new FileReader();
          reader.onload = () => resolve(reader.result.slice(reader.result.indexOf(',') + 1));
          reader.onerror = () => reject(reader.error);
          reader.readAsDataURL(blob.slice(at, at + size));
        });
        send({ name, mime: blob.type, data: blob.size ? data : '', last: at + size >= blob.size });
      }
    } catch (e) { send({ failed: true }); }
  } });
  // A page that was reloaded or left has no call any more.
  window.confluo.postMessage(JSON.stringify({ type: 'capture', audio: false, video: false }));
  // Opening a chat from the inbox is the same as tapping the site's own notification.
  Object.defineProperty(window, 'confluoOpen', { value: (title) => { const n = shown.get(title); if (n) n.fire('click'); return !!n; } });
})();
