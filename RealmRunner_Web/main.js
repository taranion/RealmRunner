import { init, Terminal, FitAddon } from 'ghostty-web';
import { TelnetWebSocketClient } from './src/telnet.js';
import { TerminalQueryResponder } from './src/terminal-queries.js';

const STORAGE_SERVERS = 'realmrunner.recentServers';
const STORAGE_FONT_SIZE = 'realmrunner.fontSize';
const MAX_GMCP_LOG = 100;
const MAX_HISTORY = 100;

// ---------------- DOM Elements ----------------
const connectView = document.getElementById('connect-view');
const sessionView = document.getElementById('session-view');
const connectionForm = document.getElementById('connection-form');
const wsUrlInput = document.getElementById('ws-url');
const hostInput = document.getElementById('host');
const portInput = document.getElementById('port');
const pathInput = document.getElementById('path');
const tlsCheckbox = document.getElementById('use-tls');
const wsUrlPreview = document.getElementById('ws-url-preview');
const mixedContentWarning = document.getElementById('mixed-content-warning');
const connectError = document.getElementById('connect-error');
const recentSection = document.getElementById('recent-servers-section');
const recentList = document.getElementById('recent-servers-list');
const connectDiagnostics = document.getElementById('connect-diagnostics');

const statusDot = document.getElementById('status-dot');
const sessionTitle = document.getElementById('session-title');
const btnFontDec = document.getElementById('btn-font-dec');
const btnFontInc = document.getElementById('btn-font-inc');
const btnWakeLock = document.getElementById('btn-wakelock');
const btnDrawer = document.getElementById('btn-drawer');
const btnDrawerClose = document.getElementById('btn-drawer-close');
const btnReconnect = document.getElementById('btn-reconnect');
const btnDisconnect = document.getElementById('btn-disconnect');
const panelBadge = document.getElementById('panel-badge');

const terminalWrap = document.getElementById('terminal-wrap');
const terminalContainer = document.getElementById('terminal');
const sideDrawer = document.getElementById('side-drawer');
const drawerTabs = document.querySelectorAll('.drawer-tab');
const webviewList = document.getElementById('webview-list');
const gmcpLogEl = document.getElementById('gmcp-log');
const btnGmcpClear = document.getElementById('btn-gmcp-clear');
const sessionDiagnostics = document.getElementById('session-diagnostics');

const commandForm = document.getElementById('command-form');
const commandInput = document.getElementById('command-input');
const btnEchoMask = document.getElementById('btn-echo-mask');
const btnHistPrev = document.getElementById('btn-hist-prev');
const btnHistNext = document.getElementById('btn-hist-next');

// ---------------- App State ----------------
let term = null;
let fitAddon = null;
let termInitialized = false;
let resizeObserver = null;
let telnetClient = null;
let currentTarget = null;
let activeProtocol = '-';
let negotiatedOptions = [];
let gmcpCount = 0;
let gmcpEntries = [];
let openWebViews = new Map();
let commandHistory = [];
let historyIndex = -1;
let draftCommand = '';
let fontSize = loadFontSize();
let wakeLock = null;
let swStatus = 'Nicht registriert';
let mediaBaseUrl = '';
const activeAudio = new Map();
let lastAudioVolume = 1.0;
let serverSuppressEcho = false;
let manualEchoMask = null; // null = auto, true = force mask, false = force show
let recentOutputTail = '';

function measureTerminalMetrics() {
  const cols = term?.cols || 0;
  const rows = term?.rows || 0;
  const canvas = terminalContainer.querySelector('canvas');
  let pxWidth = 0;
  let pxHeight = 0;
  if (canvas) {
    const rect = canvas.getBoundingClientRect();
    pxWidth = Math.round(rect.width);
    pxHeight = Math.round(rect.height);
  }
  const cellWidth = cols > 0 && pxWidth > 0 ? Math.round(pxWidth / cols) : Math.round(fontSize * 0.6);
  const cellHeight = rows > 0 && pxHeight > 0 ? Math.round(pxHeight / rows) : Math.round(fontSize * 1.2);
  return {
    cols,
    rows,
    pxWidth,
    pxHeight,
    cellWidth,
    cellHeight,
    fontDesc: `${fontSize}px monospace`,
  };
}

const queryResponder = new TerminalQueryResponder({
  getMetrics: measureTerminalMetrics,
  onReply: (seq) => {
    if (telnetClient?.isOpen()) {
      telnetClient.sendRawText(seq);
    }
  },
});

const wasmGcSupported = detectWasmGc();
const isStandalone =
  window.matchMedia?.('(display-mode: standalone)').matches ||
  window.navigator.standalone === true;

// ---------------- Init ----------------
tlsCheckbox.checked = true;
applyUrlParams();
updatePortPlaceholder();
updateUrlPreview();
renderRecentServers();
registerServiceWorker();
renderDiagnostics(connectDiagnostics);
setupViewportTracking();
setupEventListeners();

// Auto-connect if requested via query params (?url=wss://...&autoconnect=1 or ?host=...&autoconnect=1)
const initialParams = new URLSearchParams(window.location.search);
if ((initialParams.get('url') || initialParams.get('host')) && initialParams.get('autoconnect') === '1') {
  startConnection(readFormTarget());
}

// ---------------- Diagnostics & PWA ----------------
function detectWasmGc() {
  try {
    if (typeof WebAssembly !== 'object' || typeof WebAssembly.validate !== 'function') {
      return false;
    }
    // Minimal WasmGC module: (module (type (struct)))
    const bytes = new Uint8Array([0x00, 0x61, 0x73, 0x6d, 0x01, 0x00, 0x00, 0x00, 0x01, 0x03, 0x01, 0x5f, 0x00]);
    return WebAssembly.validate(bytes);
  } catch {
    return false;
  }
}

async function registerServiceWorker() {
  if (!('serviceWorker' in navigator)) {
    swStatus = 'Nicht unterstützt';
    renderAllDiagnostics();
    return;
  }
  if (!window.isSecureContext) {
    swStatus = 'Inaktiv (HTTPS erforderlich)';
    renderAllDiagnostics();
    return;
  }
  try {
    const reg = await navigator.serviceWorker.register('./sw.js', { scope: './' });
    swStatus = reg.active ? 'Aktiv (Offline-Cache bereit)' : 'Registriert (lädt Cache …)';
    reg.addEventListener('updatefound', () => {
      const installing = reg.installing;
      if (!installing) return;
      installing.addEventListener('statechange', () => {
        if (installing.state === 'activated') {
          swStatus = 'Aktiv (Offline-Cache bereit)';
          renderAllDiagnostics();
        }
      });
    });
  } catch (err) {
    swStatus = `Fehler: ${err.message}`;
  }
  renderAllDiagnostics();
}

function renderAllDiagnostics() {
  renderDiagnostics(connectDiagnostics);
  renderDiagnostics(sessionDiagnostics);
}

function renderDiagnostics(targetEl) {
  if (!targetEl) return;
  const rows = [
    ['Modus', isStandalone ? 'PWA Standalone' : 'Browser-Tab', isStandalone ? 'diag-ok' : 'diag-warn'],
    ['Secure Context', window.isSecureContext ? 'Ja (HTTPS/localhost)' : 'Nein (HTTP LAN)', window.isSecureContext ? 'diag-ok' : 'diag-warn'],
    ['Service Worker', swStatus, swStatus.startsWith('Aktiv') ? 'diag-ok' : 'diag-warn'],
    ['Standard-WASM', typeof WebAssembly === 'object' ? 'OK (ghostty-web)' : 'Fehlt', typeof WebAssembly === 'object' ? 'diag-ok' : 'diag-bad'],
    ['WasmGC', wasmGcSupported ? 'Unterstützt (RealmRunner_WASM möglich)' : 'Nicht unterstützt', wasmGcSupported ? 'diag-ok' : 'diag-warn'],
    ['Wake Lock API', 'wakeLock' in navigator ? (wakeLock ? 'Aktiv' : 'Verfügbar') : 'Nicht verfügbar', 'wakeLock' in navigator ? 'diag-ok' : 'diag-warn'],
    ['Viewport', `${window.innerWidth}×${window.innerHeight} (vv: ${Math.round(window.visualViewport?.height ?? window.innerHeight)})`, ''],
  ];

  if (targetEl === sessionDiagnostics) {
    rows.push(['WebSocket', telnetClient?.isOpen() ? `Verbunden (${activeProtocol})` : 'Getrennt', telnetClient?.isOpen() ? 'diag-ok' : 'diag-bad']);
    rows.push(['Terminal', term ? `${term.cols}×${term.rows} (${fontSize}px)` : '-', '']);
    rows.push(['Telnet-Optionen', negotiatedOptions.length ? negotiatedOptions.join(', ') : '(keine)', '']);
    rows.push(['GMCP-Pakete', String(gmcpCount), '']);
    rows.push(['WebViews', String(openWebViews.size), '']);
  }

  targetEl.innerHTML = rows
    .map(([label, val, cls]) => `<dt>${escapeHtml(label)}</dt><dd class="${cls}">${escapeHtml(val)}</dd>`)
    .join('');
}

// ---------------- Viewport & Virtual Keyboard (iPadOS) ----------------
function setupViewportTracking() {
  const applyViewport = () => {
    const vv = window.visualViewport;
    const height = vv ? Math.round(vv.height) : window.innerHeight;
    const offsetTop = vv ? Math.round(vv.offsetTop) : 0;
    document.documentElement.style.setProperty('--app-height', `${height}px`);
    document.documentElement.style.setProperty('--app-offset-top', `${offsetTop}px`);
    scheduleFit();
  };

  if (window.visualViewport) {
    window.visualViewport.addEventListener('resize', applyViewport);
    window.visualViewport.addEventListener('scroll', applyViewport);
  }
  window.addEventListener('resize', applyViewport);
  window.addEventListener('orientationchange', () => setTimeout(applyViewport, 150));
  applyViewport();
}

let fitTimer = null;
function scheduleFit() {
  if (!fitAddon || !term || sessionView.classList.contains('hidden')) return;
  if (fitTimer) cancelAnimationFrame(fitTimer);
  fitTimer = requestAnimationFrame(() => {
    fitTimer = requestAnimationFrame(() => {
      try {
        fitAddon.fit();
        if (telnetClient) {
          telnetClient.setWindowSize(term.cols, term.rows);
        }
        renderDiagnostics(sessionDiagnostics);
      } catch {
        // Ignore fit errors while hidden/initializing
      }
    });
  });
}

// ---------------- Connection Form & Recent Servers ----------------
function defaultPortFor(tls) {
  return tls ? 443 : 80;
}

function normalizePath(raw) {
  const trimmed = (raw || '/').trim();
  if (!trimmed) return '/';
  return trimmed.startsWith('/') ? trimmed : `/${trimmed}`;
}

function parseWsUrl(rawInput) {
  let raw = (rawInput || '').trim();
  if (!raw) return null;
  if (!/^[a-zA-Z][a-zA-Z0-9+.-]*:\/\//.test(raw)) {
    raw = `wss://${raw}`;
  }
  let parsed;
  try {
    parsed = new URL(raw);
  } catch {
    return null;
  }
  if (parsed.protocol !== 'ws:' && parsed.protocol !== 'wss:') {
    return null;
  }
  if (!parsed.hostname) {
    return null;
  }
  const tls = parsed.protocol === 'wss:';
  const defPort = defaultPortFor(tls);
  const port = parsed.port ? Number.parseInt(parsed.port, 10) : defPort;
  if (!Number.isFinite(port) || port < 1 || port > 65535) {
    return null;
  }
  const path = `${parsed.pathname || '/'}${parsed.search || ''}`;
  const isDefaultPort = port === defPort;
  const displayHost = isDefaultPort ? parsed.hostname : `${parsed.hostname}:${port}`;
  const url = `${parsed.protocol}//${displayHost}${path}`;
  return { host: parsed.hostname, port, path, tls, url, displayHost, isDefaultPort };
}

function buildTargetFromFields() {
  const host = hostInput.value.trim();
  const tls = tlsCheckbox.checked;
  const defPort = defaultPortFor(tls);
  const rawPort = portInput.value.trim();
  const port = rawPort ? Number.parseInt(rawPort, 10) : defPort;
  const path = normalizePath(pathInput.value);
  if (!host || !Number.isFinite(port) || port < 1 || port > 65535) {
    return null;
  }
  const scheme = tls ? 'wss:' : 'ws:';
  const isDefaultPort = port === defPort;
  const displayHost = isDefaultPort ? host : `${host}:${port}`;
  const url = `${scheme}//${displayHost}${path}`;
  return { host, port, path, tls, url, displayHost, isDefaultPort };
}

function updatePortPlaceholder() {
  portInput.placeholder = String(defaultPortFor(tlsCheckbox.checked));
}

function syncFieldsFromTarget(target) {
  hostInput.value = target.host;
  portInput.value = target.isDefaultPort ? '' : String(target.port);
  pathInput.value = target.path || '/';
  tlsCheckbox.checked = target.tls;
  updatePortPlaceholder();
}

function applyUrlParams() {
  const params = new URLSearchParams(window.location.search);
  const urlParam = params.get('url');
  const host = params.get('host');
  const port = params.get('port');
  const path = params.get('path');
  const tls = params.get('tls');

  if (urlParam) {
    const target = parseWsUrl(urlParam);
    if (target) {
      wsUrlInput.value = target.url;
      syncFieldsFromTarget(target);
      return;
    }
    wsUrlInput.value = urlParam;
    return;
  }

  if (host) {
    hostInput.value = host;
    const isTls = tls !== null ? (tls === '1' || tls === 'true') : true;
    tlsCheckbox.checked = isTls;
    portInput.value = port || '';
    pathInput.value = normalizePath(path);
    const target = buildTargetFromFields();
    if (target) {
      wsUrlInput.value = target.url;
    }
    return;
  }

  const recent = loadRecentServers();
  if (recent.length > 0) {
    const target = recent[0].url ? parseWsUrl(recent[0].url) : null;
    if (target) {
      wsUrlInput.value = target.url;
      syncFieldsFromTarget(target);
    } else {
      hostInput.value = recent[0].host || '';
      portInput.value = recent[0].port ? String(recent[0].port) : '';
      pathInput.value = recent[0].path || '/';
      tlsCheckbox.checked = !!recent[0].tls;
      const built = buildTargetFromFields();
      if (built) wsUrlInput.value = built.url;
    }
  }
}

function readFormTarget() {
  const fromUrl = parseWsUrl(wsUrlInput.value);
  if (fromUrl) {
    syncFieldsFromTarget(fromUrl);
    return fromUrl;
  }
  const fromFields = buildTargetFromFields();
  if (fromFields) {
    wsUrlInput.value = fromFields.url;
    return fromFields;
  }
  return null;
}

function updateUrlPreview() {
  const target = parseWsUrl(wsUrlInput.value) || buildTargetFromFields();
  if (target) {
    wsUrlPreview.textContent = target.url;
    const isMixed = window.location.protocol === 'https:' && !target.tls;
    mixedContentWarning.classList.toggle('hidden', !isMixed);
  } else {
    wsUrlPreview.textContent = wsUrlInput.value.trim() || 'wss://…';
    const isMixed = window.location.protocol === 'https:' && !tlsCheckbox.checked;
    mixedContentWarning.classList.toggle('hidden', !isMixed);
  }
}

function loadRecentServers() {
  try {
    const raw = localStorage.getItem(STORAGE_SERVERS);
    const list = raw ? JSON.parse(raw) : [];
    return Array.isArray(list) ? list : [];
  } catch {
    return [];
  }
}

function saveRecentServer(target) {
  const list = loadRecentServers().filter((item) => item.url !== target.url);
  list.unshift({
    name: target.name || undefined,
    host: target.host,
    port: target.port,
    path: target.path,
    tls: target.tls,
    url: target.url,
    displayHost: target.displayHost,
  });
  try {
    localStorage.setItem(STORAGE_SERVERS, JSON.stringify(list.slice(0, 8)));
  } catch {
    // Ignore storage quota errors
  }
  renderRecentServers();
}

function removeRecentServer(url) {
  const list = loadRecentServers().filter((item) => item.url !== url);
  try {
    localStorage.setItem(STORAGE_SERVERS, JSON.stringify(list));
  } catch {
    // Ignore
  }
  renderRecentServers();
}

function renderRecentServers() {
  const list = loadRecentServers();
  if (list.length === 0) {
    recentSection.classList.add('hidden');
    return;
  }
  recentSection.classList.remove('hidden');
  recentList.innerHTML = '';
  for (const item of list) {
    const parsed = item.url ? parseWsUrl(item.url) : null;
    const label = item.name || parsed?.displayHost || item.displayHost || item.host;
    const shownUrl = parsed?.url || item.url;

    const btn = document.createElement('div');
    btn.className = 'recent-item';
    btn.setAttribute('role', 'button');
    btn.tabIndex = 0;

    const info = document.createElement('div');
    info.innerHTML = `${escapeHtml(label)}<small>${escapeHtml(shownUrl)}</small>`;

    const removeBtn = document.createElement('button');
    removeBtn.type = 'button';
    removeBtn.className = 'recent-remove';
    removeBtn.title = 'Entfernen';
    removeBtn.textContent = '×';
    removeBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      removeRecentServer(item.url);
    });

    const connectToItem = () => {
      const target = parsed || buildTargetFromFields();
      if (!target) return;
      wsUrlInput.value = target.url;
      syncFieldsFromTarget(target);
      updateUrlPreview();
      startConnection(target);
    };

    btn.addEventListener('click', connectToItem);
    btn.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        connectToItem();
      }
    });

    btn.appendChild(info);
    btn.appendChild(removeBtn);
    recentList.appendChild(btn);
  }
}

// ---------------- Terminal & Session ----------------
async function ensureTerminal() {
  if (termInitialized) return;
  await init();

  term = new Terminal({
    cursorBlink: true,
    fontSize,
    fontFamily: 'ui-monospace, SFMono-Regular, Menlo, Monaco, "Courier New", monospace',
    theme: {
      background: '#0d1117',
      foreground: '#e6edf3',
      cursor: '#58a6ff',
      selectionBackground: 'rgba(88, 166, 255, 0.35)',
    },
    scrollback: 10000,
  });

  fitAddon = new FitAddon();
  term.loadAddon(fitAddon);
  term.open(terminalContainer);

  // Hardware keyboard support when terminal itself is focused
  term.onData((data) => {
    if (telnetClient?.isOpen()) {
      telnetClient.sendRawText(data);
    }
  });

  term.onResize((size) => {
    if (telnetClient) {
      telnetClient.setWindowSize(size.cols, size.rows);
    }
  });

  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(() => scheduleFit());
    resizeObserver.observe(terminalWrap);
  }

  termInitialized = true;
}

function setConnectionStatus(state, label) {
  statusDot.className = `status-dot ${state}`;
  sessionTitle.textContent = label;
  btnReconnect.classList.toggle('hidden', state !== 'disconnected');
  renderDiagnostics(sessionDiagnostics);
}

function showConnectError(message) {
  connectError.textContent = message;
  connectError.classList.remove('hidden');
}

function clearConnectError() {
  connectError.classList.add('hidden');
  connectError.textContent = '';
}

function applyEchoMask() {
  const looksLikePassword = /(passw(?:or[dt]|d)?|passphrase|pin\s*:|geheim)/i.test(recentOutputTail);
  const shouldMask = manualEchoMask !== null
    ? manualEchoMask
    : (serverSuppressEcho && looksLikePassword);

  commandInput.type = shouldMask ? 'password' : 'text';
  commandInput.placeholder = shouldMask ? 'Passwort eingeben …' : 'Befehl eingeben …';
  btnEchoMask.classList.toggle('hidden', !serverSuppressEcho);
  btnEchoMask.classList.toggle('active', shouldMask);
  btnEchoMask.textContent = shouldMask ? '🔒' : '👁';
}

function stripAnsi(text) {
  return text.replace(/\x1b\[[0-9;?]*[ -/]*[@-~]/g, '').replace(/\x1b\][^\x07\x1b]*(?:\x07|\x1b\\)/g, '');
}

async function startConnection(target) {
  clearConnectError();
  if (!target || !target.url) {
    showConnectError('Bitte gib eine gültige WebSocket-URL (ws:// oder wss://) an.');
    return;
  }

  currentTarget = target;
  saveRecentServer(target);
  gmcpCount = 0;
  gmcpEntries = [];
  negotiatedOptions = [];
  activeProtocol = '-';
  serverSuppressEcho = false;
  manualEchoMask = null;
  recentOutputTail = '';
  queryResponder.reset();
  applyEchoMask();
  clearWebViews();
  renderGmcpLog();
  updatePanelBadge();

  connectView.classList.add('hidden');
  sessionView.classList.remove('hidden');
  setConnectionStatus('connecting', `Verbinde mit ${target.displayHost} …`);

  try {
    await ensureTerminal();
  } catch (err) {
    termInitialized = false;
    sessionView.classList.add('hidden');
    connectView.classList.remove('hidden');
    showConnectError(`Terminal (ghostty-web) konnte nicht geladen werden: ${err.message}`);
    return;
  }

  term.clear();
  scheduleFit();
  term.writeln(`\x1b[90m[RealmRunner] Verbinde mit ${target.url} …\x1b[0m`);

  if (!telnetClient) {
    telnetClient = new TelnetWebSocketClient({
      onOpen: ({ protocol }) => {
        activeProtocol = protocol;
        setConnectionStatus('connected', currentTarget.displayHost);
        term.writeln(`\x1b[32m[Verbunden · Subprotocol: ${protocol}]\x1b[0m`);
        telnetClient.setWindowSize(term.cols, term.rows);
        scheduleFit();
      },
      onText: (text) => {
        const filtered = queryResponder.process(text);
        if (filtered) {
          term.write(filtered);
          const plain = stripAnsi(filtered);
          if (plain) {
            recentOutputTail = (recentOutputTail + plain).slice(-160);
            if (serverSuppressEcho) applyEchoMask();
          }
        }
      },
      onStatus: (msg) => {
        term.writeln(`\x1b[33m[${msg}]\x1b[0m`);
      },
      onEchoChange: (suppressLocalEcho) => {
        serverSuppressEcho = suppressLocalEcho;
        if (!suppressLocalEcho) manualEchoMask = null;
        applyEchoMask();
      },
      onOptionsChange: (opts) => {
        negotiatedOptions = opts;
        renderDiagnostics(sessionDiagnostics);
      },
      onGmcp: (packet) => handleGmcpPacket(packet),
      onError: (err) => {
        term.writeln(`\r\n\x1b[31m[Fehler] ${err.message}\x1b[0m`);
      },
      onClose: ({ code, reason, manual }) => {
        serverSuppressEcho = false;
        manualEchoMask = null;
        applyEchoMask();
        setConnectionStatus('disconnected', `${currentTarget.displayHost} (getrennt)`);
        if (manual) {
          term.writeln('\r\n\x1b[90m[Verbindung getrennt]\x1b[0m');
        } else {
          const detail = reason ? ` – ${reason}` : '';
          term.writeln(`\r\n\x1b[33m[Verbindung geschlossen (Code ${code})${detail}]\x1b[0m`);
        }
      },
    });
  }

  telnetClient.setWindowSize(term.cols, term.rows);
  telnetClient.connect(target.url, { useSubprotocol: true });
}

function disconnectToHome() {
  if (telnetClient) {
    telnetClient.disconnect();
  }
  stopAllAudio();
  releaseWakeLock();
  clearWebViews();
  sideDrawer.classList.add('hidden');
  sessionView.classList.add('hidden');
  connectView.classList.remove('hidden');
  renderDiagnostics(connectDiagnostics);
}

// ---------------- Commands & History ----------------
function sendCommand(rawCmd, { recordHistory = true, echoInTerminal = false } = {}) {
  const cmd = rawCmd ?? '';
  if (!telnetClient?.isOpen()) {
    term?.writeln('\x1b[33m[Nicht verbunden]\x1b[0m');
    return;
  }

  const isPassword = commandInput.type === 'password';
  if (recordHistory && cmd && !isPassword) {
    if (commandHistory[0] !== cmd) {
      commandHistory.unshift(cmd);
      if (commandHistory.length > MAX_HISTORY) commandHistory.pop();
    }
  }
  historyIndex = -1;
  draftCommand = '';

  if (echoInTerminal && !isPassword) {
    term.writeln(`\x1b[90m> ${cmd}\x1b[0m`);
  }

  telnetClient.sendLine(cmd);
}

function navigateHistory(delta) {
  if (commandHistory.length === 0) return;
  if (historyIndex === -1 && delta > 0) {
    draftCommand = commandInput.value;
    historyIndex = 0;
  } else {
    const next = historyIndex + delta;
    if (next < -1) return;
    if (next >= commandHistory.length) return;
    historyIndex = next;
  }

  commandInput.value = historyIndex === -1 ? draftCommand : commandHistory[historyIndex];
  // Move caret to end
  const len = commandInput.value.length;
  commandInput.setSelectionRange(len, len);
}

// ---------------- GMCP, WebViews & Media ----------------
function handleGmcpPacket({ pkg, data, raw }) {
  gmcpCount++;
  const time = new Date().toLocaleTimeString('de-DE', { hour12: false });
  gmcpEntries.unshift({ pkg, raw: raw || (data !== null ? JSON.stringify(data) : ''), time });
  if (gmcpEntries.length > MAX_GMCP_LOG) gmcpEntries.pop();

  // Route known packages
  if (pkg === 'Client.Media.Default' || pkg === 'client.media.default') {
    if (data && typeof data === 'object' && data.url) {
      mediaBaseUrl = data.url;
    }
  } else if (pkg === 'Client.Media.Play' || pkg === 'client.media.play') {
    playClientMedia(data);
  } else if (pkg === 'Client.Media.Stop' || pkg === 'client.media.stop') {
    stopClientMedia(data);
  } else if (pkg === 'webview.open' || pkg === 'mudstd.frame.open') {
    openServerWebView(data);
  } else if (pkg === 'webview.close' || pkg === 'mudstd.frame.close') {
    closeServerWebView(data);
  }

  // Broadcast to open iframe WebViews via postMessage
  for (const [, entry] of openWebViews) {
    try {
      entry.iframe.contentWindow?.postMessage(
        { source: 'realmrunner', type: 'gmcp', pkg, data, raw },
        '*'
      );
    } catch {
      // Ignore cross-origin restrictions
    }
  }

  renderGmcpLog();
  updatePanelBadge();
  renderDiagnostics(sessionDiagnostics);
}

function renderGmcpLog() {
  if (gmcpEntries.length === 0) {
    gmcpLogEl.innerHTML = '<p class="empty-hint">Warte auf GMCP-Pakete …</p>';
    return;
  }
  gmcpLogEl.innerHTML = gmcpEntries
    .map((entry) => {
      const formatted = tryPrettyJson(entry.raw);
      return `<div class="gmcp-entry"><div class="gmcp-pkg"><span>${escapeHtml(entry.pkg)}</span><span class="gmcp-time">${entry.time}</span></div><pre class="gmcp-json">${escapeHtml(formatted)}</pre></div>`;
    })
    .join('');
}

function tryPrettyJson(raw) {
  if (!raw) return '(leer)';
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
}

function openServerWebView(data) {
  if (!data || typeof data !== 'object' || !data.url) return;
  const id = data.id || data.name || data.url;
  const title = data.title || data.name || id;
  if (openWebViews.has(id)) {
    openWebViews.get(id).iframe.src = data.url;
    return;
  }

  if (openWebViews.size === 0) {
    webviewList.innerHTML = '';
  }

  const card = document.createElement('div');
  card.className = 'webview-card';

  const header = document.createElement('div');
  header.className = 'webview-card-header';
  const titleSpan = document.createElement('span');
  titleSpan.textContent = title;
  const closeBtn = document.createElement('button');
  closeBtn.type = 'button';
  closeBtn.className = 'mini-btn';
  closeBtn.textContent = '×';
  closeBtn.addEventListener('click', () => closeServerWebView({ id }));
  header.appendChild(titleSpan);
  header.appendChild(closeBtn);

  const iframe = document.createElement('iframe');
  iframe.src = data.url;
  iframe.setAttribute('sandbox', 'allow-scripts allow-same-origin allow-forms');
  iframe.setAttribute('referrerpolicy', 'no-referrer');

  card.appendChild(header);
  card.appendChild(iframe);
  webviewList.appendChild(card);
  openWebViews.set(id, { card, iframe });

  updatePanelBadge();
  // Surface WebView tab automatically when server opens one
  sideDrawer.classList.remove('hidden');
  activateDrawerTab('webviews');
  scheduleFit();
}

function closeServerWebView(data) {
  const id = typeof data === 'string' ? data : data?.id || data?.name;
  if (!id) return;
  const entry = openWebViews.get(id);
  if (entry) {
    entry.card.remove();
    openWebViews.delete(id);
  }
  if (openWebViews.size === 0) {
    webviewList.innerHTML = '<p class="empty-hint">Noch keine WebViews vom Server geöffnet (<code>webview.open</code> / <code>mudstd.frame</code>).</p>';
  }
  updatePanelBadge();
}

function clearWebViews() {
  openWebViews.clear();
  webviewList.innerHTML = '<p class="empty-hint">Noch keine WebViews vom Server geöffnet (<code>webview.open</code> / <code>mudstd.frame</code>).</p>';
}

function updatePanelBadge() {
  const total = openWebViews.size > 0 ? openWebViews.size : gmcpCount;
  if (total > 0) {
    panelBadge.textContent = total > 99 ? '99+' : String(total);
    panelBadge.classList.remove('hidden');
  } else {
    panelBadge.classList.add('hidden');
  }
}

// postMessage bridge from embedded WebView iframes -> MUD server
window.addEventListener('message', (event) => {
  const msg = event.data;
  if (!msg || typeof msg !== 'object') return;
  if (msg.type === 'sendGmcp' && msg.pkg) {
    telnetClient?.sendGmcp(msg.pkg, msg.data);
  } else if (msg.type === 'sendText' && typeof msg.text === 'string') {
    sendCommand(msg.text, { recordHistory: false });
  }
});

// Client.Media HTML5 Audio
function playClientMedia(data) {
  if (!data || typeof data !== 'object' || !data.name) return;
  const base = data.url || mediaBaseUrl;
  const fullUrl = base ? new URL(data.name, base).toString() : data.name;
  const key = data.key || fullUrl;

  try {
    const audio = new Audio(fullUrl);
    audio.volume = typeof data.volume === 'number' ? Math.max(0, Math.min(1, data.volume / 100)) : lastAudioVolume;
    audio.loop = Number(data.loops) === -1;
    activeAudio.set(key, audio);
    audio.addEventListener('ended', () => activeAudio.delete(key));
    audio.play().catch(() => {
      // Autoplay may be blocked on iPadOS until first user gesture
    });
  } catch {
    // Ignore invalid media URL
  }
}

function stopClientMedia(data) {
  if (!data || (!data.key && !data.name)) {
    stopAllAudio();
    return;
  }
  const key = data.key || data.name;
  const audio = activeAudio.get(key);
  if (audio) {
    audio.pause();
    audio.currentTime = 0;
    activeAudio.delete(key);
  }
}

function stopAllAudio() {
  for (const audio of activeAudio.values()) {
    audio.pause();
  }
  activeAudio.clear();
}

// ---------------- Wake Lock & Font Size ----------------
function loadFontSize() {
  const stored = Number.parseInt(localStorage.getItem(STORAGE_FONT_SIZE) || '', 10);
  if (Number.isFinite(stored) && stored >= 10 && stored <= 24) return stored;
  return window.innerWidth >= 768 ? 14 : 12;
}

function setFontSize(nextSize) {
  fontSize = Math.max(10, Math.min(24, nextSize));
  try {
    localStorage.setItem(STORAGE_FONT_SIZE, String(fontSize));
  } catch {
    // Ignore
  }
  if (term) {
    term.options.fontSize = fontSize;
    scheduleFit();
  }
}

async function toggleWakeLock() {
  if (!('wakeLock' in navigator)) {
    term?.writeln('\x1b[33m[Wake Lock wird von dieser iPadOS-/Browser-Version nicht unterstützt]\x1b[0m');
    return;
  }
  if (wakeLock) {
    await releaseWakeLock();
    return;
  }
  try {
    wakeLock = await navigator.wakeLock.request('screen');
    btnWakeLock.classList.add('active');
    wakeLock.addEventListener('release', () => {
      wakeLock = null;
      btnWakeLock.classList.remove('active');
      renderDiagnostics(sessionDiagnostics);
    });
    renderDiagnostics(sessionDiagnostics);
  } catch {
    term?.writeln('\x1b[33m[Wake Lock konnte nicht aktiviert werden]\x1b[0m');
  }
}

async function releaseWakeLock() {
  if (wakeLock) {
    try {
      await wakeLock.release();
    } catch {
      // Ignore
    }
    wakeLock = null;
  }
  btnWakeLock.classList.remove('active');
}

function activateDrawerTab(tabName) {
  for (const tab of drawerTabs) {
    tab.classList.toggle('active', tab.dataset.tab === tabName);
  }
  document.getElementById('tab-webviews').classList.toggle('active', tabName === 'webviews');
  document.getElementById('tab-gmcp').classList.toggle('active', tabName === 'gmcp');
  document.getElementById('tab-diag').classList.toggle('active', tabName === 'diag');
  if (tabName === 'diag') renderDiagnostics(sessionDiagnostics);
}

// ---------------- Event Listeners ----------------
function setupEventListeners() {
  wsUrlInput.addEventListener('input', () => {
    clearConnectError();
    const target = parseWsUrl(wsUrlInput.value);
    if (target) {
      syncFieldsFromTarget(target);
    }
    updateUrlPreview();
  });

  [hostInput, portInput, pathInput, tlsCheckbox].forEach((el) => {
    const syncFromFields = () => {
      clearConnectError();
      updatePortPlaceholder();
      const target = buildTargetFromFields();
      if (target) {
        wsUrlInput.value = target.url;
      }
      updateUrlPreview();
    };
    el.addEventListener('input', syncFromFields);
    el.addEventListener('change', syncFromFields);
  });

  connectionForm.addEventListener('submit', (e) => {
    e.preventDefault();
    startConnection(readFormTarget());
  });

  btnFontDec.addEventListener('click', () => setFontSize(fontSize - 1));
  btnFontInc.addEventListener('click', () => setFontSize(fontSize + 1));
  btnWakeLock.addEventListener('click', toggleWakeLock);

  btnDrawer.addEventListener('click', () => {
    sideDrawer.classList.toggle('hidden');
    if (!sideDrawer.classList.contains('hidden')) {
      renderDiagnostics(sessionDiagnostics);
    }
    scheduleFit();
  });

  btnDrawerClose.addEventListener('click', () => {
    sideDrawer.classList.add('hidden');
    scheduleFit();
  });

  for (const tab of drawerTabs) {
    tab.addEventListener('click', () => activateDrawerTab(tab.dataset.tab));
  }

  btnGmcpClear.addEventListener('click', () => {
    gmcpEntries = [];
    renderGmcpLog();
  });

  btnReconnect.addEventListener('click', () => {
    if (currentTarget) startConnection(currentTarget);
  });

  btnDisconnect.addEventListener('click', disconnectToHome);

  btnEchoMask.addEventListener('click', () => {
    const currentlyMasked = commandInput.type === 'password';
    manualEchoMask = !currentlyMasked;
    applyEchoMask();
    commandInput.focus();
  });

  commandForm.addEventListener('submit', (e) => {
    e.preventDefault();
    const cmd = commandInput.value;
    commandInput.value = '';
    sendCommand(cmd, { recordHistory: true, echoInTerminal: false });
    manualEchoMask = null;
  });

  commandInput.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowUp') {
      e.preventDefault();
      navigateHistory(1);
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      navigateHistory(-1);
    }
  });

  btnHistPrev.addEventListener('click', () => navigateHistory(1));
  btnHistNext.addEventListener('click', () => navigateHistory(-1));

  document.querySelectorAll('.quick-btn[data-cmd]').forEach((btn) => {
    btn.addEventListener('click', () => {
      sendCommand(btn.dataset.cmd, { recordHistory: true, echoInTerminal: true });
    });
  });
}

function escapeHtml(text) {
  return String(text)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}