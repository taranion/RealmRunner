// Picks the visitor's system. Without JavaScript the page shows all of them.
(() => {
  const ua = navigator.userAgent;
  const os = /Windows/.test(ua) ? 'windows'
    : /Macintosh/.test(ua) ? 'macos'
    : /Linux|X11/.test(ua) && !/Android/.test(ua) ? 'linux'
    : null;

  const names = { linux: 'Linux', windows: 'Windows', macos: 'macOS' };
  const button = document.querySelector('[data-os-button]');
  if (button && os && button.dataset.osButton.split(' ').includes(os)) {
    button.textContent = button.dataset.osLabel.replace('%s', names[os]);
  }

  const tabs = [...document.querySelectorAll('[data-os-tab]')];
  if (!tabs.length) return;
  document.documentElement.classList.add('js');
  const show = (id) => {
    tabs.forEach((t) => t.setAttribute('aria-pressed', String(t.dataset.osTab === id)));
    document.querySelectorAll('[data-os-panel]').forEach((p) => { p.hidden = p.dataset.osPanel !== id; });
  };
  tabs.forEach((t) => t.addEventListener('click', () => show(t.dataset.osTab)));
  show(tabs.some((t) => t.dataset.osTab === os) ? os : tabs[0].dataset.osTab);
})();
