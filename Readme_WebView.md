# Dokumentation: WebView-Integration & BeipMU-Bridge in RealmRunner

Dieses Dokument fasst die Architektur, Erkenntnisse, aufgetretenen Fallstricke und Lösungen bezüglich der Integration von WebViews und der BeipMU-Spezifikation (`webview.open`, `window.chrome.webview.hostObjects.client`) in **RealmRunner** zusammen.

---

## 1. Übersicht & Motivation

MUD-Server wie **GraphicMUD** können den Client über GMCP anweisen, dynamische WebViews in Teilbereichen der Anwendung (Docks an `top`, `bottom`, `left`, `right`, `floating` oder als separates Fenster `external`) zu öffnen:
- **Spezifikationen:** BeipMU WebView GMCP (`webview.open`, `webview.close`) sowie `mudstd.frame`.
- **Typische Anwendungsfälle:**
  - `channels` (`dock: top`): Xterm.js-basiertes Chat-/Kommunikationsterminal.
  - `rsrc` (`dock: top`, feste Höhe `59px`): Dynamische Ressourcen- und Vitalbalken via CSS Flexbox.
  - `left` (`dock: left`, Breite `428px`): Kachelkarten-Darstellung (`tilemap`) und Raumentitäten.
  - `right` (`dock: right`, Breite `428px`): Charakteransicht mit Tabs für Inventar, Quests und Fertigkeiten.

---

## 2. Die BeipMU WebView2-Bridge (`client`)

Webseiten, die für den BeipMU-Client geschrieben wurden, erwarten das WebView2-Host-Objekt:
```javascript
const client = window.chrome.webview.hostObjects.client;
```

### BeipMU API-Vertrag:
| Methode | Beschreibung |
| :--- | :--- |
| `SetOnGMCP(pkgPrefix, callback)` | Registriert einen Callback `(pkg, json) => {}`. Wichtig: `pkgPrefix` ist ein Präfix (z. B. fängt `"mudstd.resources"` sowohl `mudstd.resources.definitions` als auch `mudstd.resources.update` ab). |
| `SendGMCP(pkg, json)` | Sendet ein GMCP-Paket an den Server (z. B. `Core.Supports.Add`, `mudstd.window.report`). |
| `Send(text)` | Sendet einen Textbefehl (Benutzereingabe) an den Server. |
| `IsConnected()` | Liefert `true` / `false` (wird in JS häufig mit `await client.IsConnected()` aufgerufen). |
| `SetOnConnect(callback)` | Registriert einen Callback für den Verbindungsaufbau. Wird sofort ausgeführt, falls die Verbindung bereits steht. |
| `SetOnClose(callback)` | Informiert die Webseite, wenn der Frame/Tab geschlossen wird. |

---

## 3. Wichtige Erkenntnisse & Fallstricke

### A. Fehlender `Content-Type`-Header auf Webservern (WebKit vs. Chromium)
* **Problem:** Beim Laden von `http://eden-test.rpgframework.de:4080/webview/*.html` lieferte der interne HTTP-Server einen HTTP 200 Header ohne `Content-Type`:
  ```http
  HTTP/1.1 200 OK
  Date: Sun, 13 Sep 2026 19:01:51 GMT
  ```
  In Chromium / WebView2 (BeipMU auf Windows) funktionierte dies dank automatischem **MIME-Sniffing** (RFC 7231 / WHATWG Standard).
  Die in JavaFX verwendete **WebKit-Engine** führt jedoch bei HTTP-Antworten ohne `Content-Type` kein HTML-Sniffing durch, stuft den Datenstrom als unrenderbaren Download ein und bricht das Laden sofort mit folgendem Zustand ab:
  ```text
  LOAD STATE: CANCELLED (Loading stopped)
  ```
  Die WebView blieb dadurch vollständig leer (weiß).

* **Lösung auf Server-Seite ([`WebServerImpl.java`](file:///home/prelle/git/GraphicMUD/core/src/main/java/com/graphicmud/web/WebServerImpl.java)):**
  Vor `sendResponseHeaders(200, ...)` muss der MIME-Type gesetzt werden:
  ```java
  String mimeType = Files.probeContentType(filePath);
  if (mimeType == null) {
      if (name.endsWith(".html")) mimeType = "text/html; charset=UTF-8";
      else if (name.endsWith(".css")) mimeType = "text/css; charset=UTF-8";
      else if (name.endsWith(".js")) mimeType = "application/javascript; charset=UTF-8";
      // ...
  }
  response.getResponseHeaders().set("Content-Type", mimeType);
  ```

* **Resiliente Lösung auf Client-Seite ([`FrameManager.java`](file:///home/prelle/git/RealmRunner/RealmRunner_JFX/src/main/java/org/prelle/mudclient/jfx/frame/FrameManager.java)):**
  Falls der Server älter ist und keinen `Content-Type` sendet, fängt `FrameManager` den Zustand `CANCELLED` automatisch ab:
  1. Lädt den HTML-Inhalt asynchron per `HttpClient`.
  2. Injiziert einen `<base href="...">`-Tag in den Header, damit relative Pfade zu CSS-, JS- und Bild-Dateien weiterhin funktionieren.
  3. Übergibt den Inhalt explizit als HTML über `webView.getEngine().loadContent(html, "text/html")`.

---

### B. Timing & Race Conditions bei Script-Ausführung (Proxy-Warteschlange)
* **Problem:** Inline-Skripte in `<head>` oder im `<body>` werden synchron während des HTML-Parsings ausgeführt. Zu diesem Zeitpunkt ist `Worker.State.SUCCEEDED` von JavaFX noch nicht erreicht, und Java-Objekte können noch nicht an `window` gebunden sein. Ein direkter Zugriff auf `client.SetOnGMCP(...)` würde mit `TypeError: Cannot read properties of undefined` abstürzen.
* **Lösung:**
  Vorab wird ein schlanker JavaScript-Proxy in den Kopf der HTML-Seite injiziert:
  ```javascript
  const queue = [];
  window.chrome.webview.hostObjects.client = new Proxy({}, {
      get(target, prop) {
          if (window.__realmrunner_bridge && typeof window.__realmrunner_bridge[prop] === 'function') {
              return function(...args) { return window.__realmrunner_bridge[prop](...args); };
          }
          if (prop === 'IsConnected') {
              return async function() { return window.__realmrunner_bridge ? window.__realmrunner_bridge.IsConnected() : true; };
          }
          return function(...args) {
              queue.push({prop, args});
          };
      }
  });
  window.__realmrunner_flush_queue = function() {
      while (queue.length > 0) {
          const item = queue.shift();
          if (window.__realmrunner_bridge && typeof window.__realmrunner_bridge[item.prop] === 'function') {
              window.__realmrunner_bridge[item.prop](...item.args);
          }
      }
  };
  ```
  Sobald JavaFX `documentProperty()` meldet oder der Ladevorgang abgeschlossen ist, wird die echte Java-Bridge (`__realmrunner_bridge`) gebunden und `__realmrunner_flush_queue()` aufgerufen. Keine Registrierung geht verloren.

---

### C. Java-to-JavaScript Varargs-Falle bei `JSObject.call`
* **Problem:** In Java deklariert `JSObject` die Methode als:
  ```java
  public Object call(String methodName, Object... args);
  ```
  Wenn man eine JS-Funktion über ihren Prototyp aufruft (`function.call(null, pkg, json)`), verleitet folgender Java-Code zu einem subtilen Fehler:
  ```java
  // FALSCH:
  function.call("call", null, args); // 'args' ist Object[] -> wird als 1 Array-Parameter statt n Argumente übergeben!
  ```
* **Lösung ([`BeipMUWebviewBridge.java`](file:///home/prelle/git/RealmRunner/RealmRunner_JFX/src/main/java/org/prelle/mudclient/jfx/frame/BeipMUWebviewBridge.java)):**
  Ein neues Array erzeugen, dessen Index 0 `null` (der `this`-Kontext für `call`) ist:
  ```java
  Object[] callArgs = new Object[args.length + 1];
  callArgs[0] = null;
  System.arraycopy(args, 0, callArgs, 1, args.length);
  function.call("call", callArgs);
  ```

---

### D. Methodenüberladung im JavaFX WebEngine-Bridge-Dispatcher
* **Problem:** WebKit / WebEngine hat bei der Reflektion von Methoden aus Java nach JavaScript Probleme mit überladenen Methodennamen unterschiedlicher Parameteranzahl (z. B. `Send(String)` vs. `Send(String, boolean)`). WebKit wählt die erste gefundene Methode; stimmt die Argumentenanzahl nicht exakt überein, schlägt der Aufruf in JS fehl.
* **Lösung:** In der Bridge-Klasse keine überladenen Methodennamen mit unterschiedlicher Parameterzahl für exportierte JS-Methoden verwenden.

---

## 4. GMCP Routing-Architektur

```
MUD-Server
    │  ▲
    │  │  Telnet GMCP Subnegotiation (IAC SB GMCP ... IAC SE)
    ▼  │
GMCPClient (MUDClient-Base)
  - Inbound:  onReceiveFromRemote -> GMCPCommandEvent(cmd)
  - Outbound: send(pkg, json)
    │  ▲
    ▼  │
MUDSessionUserInterfaceJFX
  - processGMCP(cmd) -> frameManager.dispatchGMCP(pkg, json)
    │
    ▼
FrameManager
  - activeBridges.values().forEach(bridge -> bridge.onGMCPReceived(pkg, json))
    │
    ▼
BeipMUWebviewBridge
  - Präfix-Matching (z.B. "mudstd.resources" matcht "mudstd.resources.definitions")
  - Platform.runLater(() -> callback.call("call", [null, pkg, json]))
    │
    ▼
JavaScript im WebView:
  OnGMCP(pkg, json) -> DOM / Canvas / Xterm Aktualisierung
```

---

## 5. Layout & Multi-Dock Dimensionierung

In [`MUDDockPane.java`](file:///home/prelle/git/RealmRunner/RealmRunner_JFX/src/main/java/org/prelle/mudclient/jfx/frame/MUDDockPane.java):
1. **Dimensionen beim Abspalten:**
   - Server senden bei `dock: top` / `bottom` meist nur `height` (z. B. `height: 59`), `width` ist `null`.
   - Server senden bei `dock: left` / `right` meist nur `width` (z. B. `width: 428`), `height` ist `null`.
   - Alle Breiten-/Höhenfelder sind als `Integer` modelliert, um NullPointerExceptions beim Unboxing zu verhindern.
2. **Gleichzeitige Docks:**
   - Mehrere Frames an derselben Kante (z. B. `channels` und `rsrc` beide an `TOP`) werden innerhalb derselben vertikalen SplitPane untereinander dargestellt, statt sich gegenseitig zu verdecken.
   - Mit `SplitPane.setResizableWithParent(node, false)` behalten feste Höhen (wie `59px`) ihre exakte Pixelgröße bei Fensteränderungen bei.
3. **Kapselung:**
   - Sämtliche Server-Frames leben isoliert im "Play"-Tab einer Session.
   - Die äußeren Client-Spalten (`bxLeft` mit Karte, `bxRight` mit Effekten) bleiben außerhalb des internen Dock-Systems dauerhaft erhalten.
