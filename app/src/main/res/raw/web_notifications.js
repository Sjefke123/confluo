// Android's web view has no notifications. This provides the standard Notification API and passes what the site
// itself wants to show as a notification to the Confluo inbox. It reads nothing else on the page.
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
  // Opening a chat from the inbox is the same as tapping the site's own notification.
  Object.defineProperty(window, 'confluoOpen', { value: (title) => { const n = shown.get(title); if (n) n.fire('click'); return !!n; } });
})();
