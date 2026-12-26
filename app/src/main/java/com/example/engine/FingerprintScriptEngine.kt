package com.example.engine

import com.example.data.model.BrowserProfile
import com.example.data.model.MediaDevicesMode
import com.example.data.model.OsPreset
import com.example.data.model.VpnNode
import com.example.data.model.WebRtcMode
import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates real-time anti-detect JavaScript injection payloads, consistent HTTP Client Hints,
 * human-like keystroke simulation scripts, and the local phantom://diagnostics inspection page.
 */
object FingerprintScriptEngine {

    fun buildRequestHeaders(
        profile: BrowserProfile,
        activeVpn: VpnNode?
    ): Map<String, String> {
        val fp = profile.fingerprintConfig
        val net = profile.networkConfig
        val os = profile.osPresetEnum
        val effectiveLanguage = if (net.autoGeoSync && activeVpn != null) {
            activeVpn.language
        } else {
            net.language
        }

        val headers = mutableMapOf(
            "Accept-Language" to effectiveLanguage,
            "DNT" to "1",
            "Sec-GPC" to "1"
        )

        if (fp.clientHintsSync) {
            val isMobile = if (os == OsPreset.ANDROID) "?1" else "?0"
            headers["Sec-CH-UA"] = "\"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\", \"Google Chrome\";v=\"131\""
            headers["Sec-CH-UA-Mobile"] = isMobile
            headers["Sec-CH-UA-Platform"] = os.secChPlatform
            headers["Sec-CH-UA-Full-Version-List"] =
                "\"Chromium\";v=\"131.0.6778.135\", \"Not_A Brand\";v=\"24.0.0.0\", \"Google Chrome\";v=\"131.0.6778.135\""
        }
        return headers
    }

    fun buildStealthInjectionScript(
        profile: BrowserProfile,
        activeVpn: VpnNode?,
        adBlockEngine: AdBlockEngine
    ): String {
        val fp = profile.fingerprintConfig
        val net = profile.networkConfig
        val os = profile.osPresetEnum

        val effectiveTimezone = if (net.autoGeoSync && activeVpn != null) activeVpn.timezone else net.timezone
        val effectiveLangRaw = if (net.autoGeoSync && activeVpn != null) activeVpn.language else net.language
        val primaryLang = effectiveLangRaw.substringBefore(",").substringBefore(";").ifBlank { "en-US" }
        val langArrayJson = JSONArray(listOf(primaryLang, primaryLang.substringBefore("-"))).toString()
        val effectiveLat = if (net.autoGeoSync && activeVpn != null) activeVpn.latitude else net.latitude
        val effectiveLon = if (net.autoGeoSync && activeVpn != null) activeVpn.longitude else net.longitude
        val vpnRelayIp = activeVpn?.exitIp?.ifBlank { activeVpn.endpoint.substringBefore(":") } ?: "104.28.0.1"
        val fontsJson = JSONArray(os.osFonts).toString()
        val isMobileBool = os == OsPreset.ANDROID

        val sb = StringBuilder()
        sb.appendLine("(function(){")
        sb.appendLine("  if (window.__phantomStealthApplied === '${profile.id}_${fp.noiseSeed}') return;")
        sb.appendLine("  window.__phantomStealthApplied = '${profile.id}_${fp.noiseSeed}';")
        sb.appendLine("  const def = (obj, prop, getter) => { try { Object.defineProperty(obj, prop, { get: getter, configurable: true }); } catch(e) {} };")

        // 1. User-Agent, OS Platform & Hardware Concurrency / Device Memory
        sb.appendLine("  def(navigator, 'userAgent', () => ${JSONObject.quote(fp.userAgent)});")
        sb.appendLine("  def(navigator, 'appVersion', () => ${JSONObject.quote(fp.userAgent.removePrefix("Mozilla/"))});")
        sb.appendLine("  def(navigator, 'platform', () => ${JSONObject.quote(os.platformString)});")
        sb.appendLine("  def(navigator, 'hardwareConcurrency', () => ${fp.hardwareConcurrency});")
        sb.appendLine("  def(navigator, 'deviceMemory', () => ${fp.deviceMemoryGb});")
        sb.appendLine("  def(navigator, 'webdriver', () => false);")
        sb.appendLine("  def(navigator, 'language', () => ${JSONObject.quote(primaryLang)});")
        sb.appendLine("  def(navigator, 'languages', () => Object.freeze($langArrayJson));")

        // 2. Client Hints (navigator.userAgentData) consistency
        if (fp.clientHintsSync) {
            val platformName = os.secChPlatform.trim('"')
            sb.appendLine("""
              const chData = {
                brands: [
                  { brand: 'Chromium', version: '131' },
                  { brand: 'Not_A Brand', version: '24' },
                  { brand: 'Google Chrome', version: '131' }
                ],
                mobile: $isMobileBool,
                platform: ${JSONObject.quote(platformName)},
                getHighEntropyValues: async (hints) => ({
                  architecture: ${if (isMobileBool) "'arm'" else "'x86'"},
                  bitness: '64',
                  brands: [
                    { brand: 'Chromium', version: '131' },
                    { brand: 'Google Chrome', version: '131' }
                  ],
                  fullVersionList: [
                    { brand: 'Chromium', version: '131.0.6778.135' },
                    { brand: 'Google Chrome', version: '131.0.6778.135' }
                  ],
                  mobile: $isMobileBool,
                  model: ${if (isMobileBool) "'Pixel 9 Pro'" else "''"},
                  platform: ${JSONObject.quote(platformName)},
                  platformVersion: ${if (os == OsPreset.WINDOWS) "'15.0.0'" else if (os == OsPreset.MACOS) "'14.5.0'" else "'6.8.0'"}
                })
              };
              def(navigator, 'userAgentData', () => chData);
            """.trimIndent())
        }

        // 3. Screen Resolution, Color Depth & Pixel Ratio
        sb.appendLine("  def(window.screen, 'width', () => ${fp.screenWidth});")
        sb.appendLine("  def(window.screen, 'height', () => ${fp.screenHeight});")
        sb.appendLine("  def(window.screen, 'availWidth', () => ${fp.screenWidth});")
        sb.appendLine("  def(window.screen, 'availHeight', () => ${(fp.screenHeight - 40).coerceAtLeast(320)});")
        sb.appendLine("  def(window.screen, 'colorDepth', () => ${fp.colorDepth});")
        sb.appendLine("  def(window.screen, 'pixelDepth', () => ${fp.colorDepth});")
        sb.appendLine("  def(window, 'devicePixelRatio', () => ${fp.pixelRatio});")

        // 4. Deterministic Canvas 2D Noise Spoofing
        if (fp.canvasNoiseEnabled) {
            val delta = ((fp.noiseSeed % 5L) + 1L).toInt()
            sb.appendLine("""
              try {
                const origGetImageData = CanvasRenderingContext2D.prototype.getImageData;
                CanvasRenderingContext2D.prototype.getImageData = function(sx, sy, sw, sh) {
                  const img = origGetImageData.apply(this, arguments);
                  for (let i = 0; i < img.data.length; i += 64) {
                    img.data[i] = (img.data[i] + $delta) & 255;
                  }
                  return img;
                };
                const origToDataURL = HTMLCanvasElement.prototype.toDataURL;
                HTMLCanvasElement.prototype.toDataURL = function() {
                  try {
                    const ctx = this.getContext('2d');
                    if (ctx && this.width > 0 && this.height > 0) {
                      ctx.fillStyle = 'rgba(0,0,0,0.004)';
                      ctx.fillRect(0, 0, 1, 1);
                    }
                  } catch(e) {}
                  return origToDataURL.apply(this, arguments);
                };
              } catch(e) {}
            """.trimIndent())
        }

        // 5. WebGL Vendor & Renderer Spoofing
        if (fp.webglSpoofEnabled) {
            sb.appendLine("""
              const patchWebGL = (proto) => {
                if (!proto || !proto.getParameter) return;
                const orig = proto.getParameter;
                proto.getParameter = function(param) {
                  if (param === 37445) return ${JSONObject.quote(fp.webglVendor)};
                  if (param === 37446) return ${JSONObject.quote(fp.webglRenderer)};
                  return orig.apply(this, arguments);
                };
              };
              if (window.WebGLRenderingContext) patchWebGL(WebGLRenderingContext.prototype);
              if (window.WebGL2RenderingContext) patchWebGL(WebGL2RenderingContext.prototype);
            """.trimIndent())
        }

        // 6. AudioContext Fingerprint Masking
        if (fp.audioMaskEnabled) {
            val audioShift = ((fp.noiseSeed % 97L) + 1L) * 1e-7
            sb.appendLine("""
              try {
                if (window.AudioBuffer && AudioBuffer.prototype.getChannelData) {
                  const origChannel = AudioBuffer.prototype.getChannelData;
                  AudioBuffer.prototype.getChannelData = function() {
                    const data = origChannel.apply(this, arguments);
                    for (let i = 0; i < data.length; i += 100) {
                      data[i] = data[i] + $audioShift;
                    }
                    return data;
                  };
                }
              } catch(e) {}
            """.trimIndent())
        }

        // 7. Font & Plugin Enumeration Control
        if (fp.fontControlEnabled) {
            sb.appendLine("  window.__phantomAllowedFonts = $fontsJson;")
            sb.appendLine("""
              try {
                if (document.fonts && document.fonts.check) {
                  const origCheck = document.fonts.check.bind(document.fonts);
                  document.fonts.check = function(font) {
                    return window.__phantomAllowedFonts.some(f => font.toLowerCase().includes(f.toLowerCase())) ? origCheck(font) : false;
                  };
                }
              } catch(e) {}
            """.trimIndent())
        }
        if (fp.pluginControlEnabled) {
            sb.appendLine("""
              const fakePlugins = [
                { name: 'PDF Viewer', filename: 'internal-pdf-viewer', description: 'Portable Document Format' },
                { name: 'Chrome PDF Viewer', filename: 'internal-pdf-viewer', description: 'Portable Document Format' }
              ];
              def(navigator, 'plugins', () => fakePlugins);
              def(navigator, 'mimeTypes', () => [{ type: 'application/pdf', suffixes: 'pdf' }]);
            """.trimIndent())
        }

        // 8. MediaDevices Spoofing
        when (fp.mediaDevicesMode) {
            MediaDevicesMode.HIDDEN -> {
                sb.appendLine("""
                  if (navigator.mediaDevices) {
                    navigator.mediaDevices.enumerateDevices = async () => [];
                  }
                """.trimIndent())
            }
            MediaDevicesMode.SPOOFED -> {
                sb.appendLine("""
                  if (navigator.mediaDevices) {
                    navigator.mediaDevices.enumerateDevices = async () => [
                      { deviceId: 'phantom-mic-01', kind: 'audioinput', label: 'Default Audio Input', groupId: 'grp-audio-1' },
                      { deviceId: 'phantom-cam-01', kind: 'videoinput', label: 'HD Virtual Camera', groupId: 'grp-video-1' },
                      { deviceId: 'phantom-spk-01', kind: 'audiooutput', label: 'Default Speakers', groupId: 'grp-audio-1' }
                    ];
                  }
                """.trimIndent())
            }
            MediaDevicesMode.REAL -> Unit
        }

        // 9. Battery & Sensor API Blocking / Spoofing
        if (fp.blockBatterySensors) {
            sb.appendLine("""
              try {
                navigator.getBattery = async () => ({
                  charging: true, chargingTime: 0, dischargingTime: Infinity, level: 1.0,
                  addEventListener: () => {}, removeEventListener: () => {}
                });
                const blockEvents = ['devicemotion', 'deviceorientation', 'deviceorientationabsolute'];
                const origAdd = window.addEventListener.bind(window);
                window.addEventListener = function(type, listener, opts) {
                  if (blockEvents.includes(type)) return;
                  return origAdd(type, listener, opts);
                };
                if ('Accelerometer' in window) window.Accelerometer = undefined;
                if ('Gyroscope' in window) window.Gyroscope = undefined;
              } catch(e) {}
            """.trimIndent())
        }

        // 10. WebRTC Leak Protection
        when (net.webrtcMode) {
            WebRtcMode.DISABLED -> {
                sb.appendLine("""
                  try {
                    window.RTCPeerConnection = undefined;
                    window.webkitRTCPeerConnection = undefined;
                    window.mozRTCPeerConnection = undefined;
                  } catch(e) {}
                """.trimIndent())
            }
            WebRtcMode.VPN_RELAY -> {
                sb.appendLine("""
                  try {
                    const OrigRTC = window.RTCPeerConnection || window.webkitRTCPeerConnection;
                    if (OrigRTC) {
                      const MaskedRTC = function(cfg, constraints) {
                        const pc = new OrigRTC({ ...(cfg || {}), iceTransportPolicy: 'relay' }, constraints);
                        const origOnIce = Object.getOwnPropertyDescriptor(OrigRTC.prototype, 'onicecandidate');
                        pc.__phantomRelayIp = ${JSONObject.quote(vpnRelayIp)};
                        return pc;
                      };
                      MaskedRTC.prototype = OrigRTC.prototype;
                      window.RTCPeerConnection = MaskedRTC;
                      window.webkitRTCPeerConnection = MaskedRTC;
                    }
                  } catch(e) {}
                """.trimIndent())
            }
            WebRtcMode.STANDARD -> Unit
        }

        // 11. Timezone & Geolocation Auto-Sync
        sb.appendLine("""
          try {
            const origResolved = Intl.DateTimeFormat.prototype.resolvedOptions;
            Intl.DateTimeFormat.prototype.resolvedOptions = function() {
              const res = origResolved.apply(this, arguments);
              res.timeZone = ${JSONObject.quote(effectiveTimezone)};
              return res;
            };
          } catch(e) {}
          try {
            if (navigator.geolocation) {
              const spoofPos = () => ({
                coords: {
                  latitude: $effectiveLat,
                  longitude: $effectiveLon,
                  accuracy: 25,
                  altitude: null,
                  altitudeAccuracy: null,
                  heading: null,
                  speed: null
                },
                timestamp: Date.now()
              });
              navigator.geolocation.getCurrentPosition = (ok) => { if (ok) ok(spoofPos()); };
              navigator.geolocation.watchPosition = (ok) => { if (ok) ok(spoofPos()); return 1; };
            }
          } catch(e) {}
        """.trimIndent())

        // 12. Cosmetic Ad Blocker
        if (profile.adBlockEnabled) {
            sb.appendLine(adBlockEngine.cosmeticFilterScript())
        }

        // 13. Per-Profile Custom Extensions (JS + CSS)
        profile.extensionList.filter { it.enabled }.forEach { ext ->
            if (ext.css.isNotBlank()) {
                sb.appendLine("""
                  try {
                    const st = document.createElement('style');
                    st.setAttribute('data-phantom-ext', ${JSONObject.quote(ext.id)});
                    st.textContent = ${JSONObject.quote(ext.css)};
                    (document.head || document.documentElement).appendChild(st);
                  } catch(e) {}
                """.trimIndent())
            }
            if (ext.script.isNotBlank()) {
                sb.appendLine("try { ${ext.script} } catch(e) {}")
            }
        }

        sb.appendLine("})();")
        return sb.toString()
    }

    /**
     * Human-like typing simulation script with randomized inter-keystroke timing (45-160ms).
     */
    fun buildHumanTypingScript(text: String, minDelayMs: Int = 48, maxDelayMs: Int = 155): String {
        val safeText = JSONObject.quote(text)
        return """
            (function() {
              const text = $safeText;
              const el = document.activeElement && (
                document.activeElement.tagName === 'INPUT' ||
                document.activeElement.tagName === 'TEXTAREA' ||
                document.activeElement.isContentEditable
              ) ? document.activeElement : document.querySelector('input:not([type="hidden"]), textarea, [contenteditable="true"]');
              if (!el) return 'NO_INPUT_FOCUSED';
              el.focus();
              let i = 0;
              function typeNext() {
                if (i >= text.length) return;
                const ch = text[i++];
                el.dispatchEvent(new KeyboardEvent('keydown', { key: ch, bubbles: true }));
                if (el.isContentEditable) {
                  el.textContent += ch;
                } else {
                  el.value = (el.value || '') + ch;
                }
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new KeyboardEvent('keyup', { key: ch, bubbles: true }));
                const jitter = Math.floor($minDelayMs + Math.random() * (${maxDelayMs - minDelayMs}));
                const pause = (ch === ' ' || ch === '.' || ch === ',') ? jitter + 85 : jitter;
                setTimeout(typeNext, pause);
              }
              typeNext();
              return 'TYPING_STARTED:' + text.length;
            })();
        """.trimIndent()
    }

    /**
     * Built-in local diagnostics page (phantom://diagnostics) to inspect active anti-detect telemetry live.
     */
    fun buildDiagnosticsHtml(profile: BrowserProfile, activeVpn: VpnNode?): String {
        val vpnLabel = activeVpn?.let { "${it.flagEmoji} ${it.locationName} (${it.pingMs} ms · ${it.provider.badge})" }
            ?: "Direct Connection"
        return """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>Phantom Stealth Diagnostics</title>
<style>
  body { background:#090C10; color:#EDF2F7; font-family:-apple-system,BlinkMacSystemFont,sans-serif; margin:0; padding:18px; }
  h1 { font-size:20px; margin:0 0 4px; color:#00E5B4; letter-spacing:-0.3px; }
  .sub { color:#94A3B8; font-size:12px; margin-bottom:16px; }
  .card { background:#10151C; border:1px solid #1E293B; border-radius:14px; padding:14px; margin-bottom:12px; }
  .k { color:#64748B; font-size:11px; text-transform:uppercase; letter-spacing:0.6px; }
  .v { color:#EDF2F7; font-family:monospace; font-size:12px; word-break:break-all; margin-top:4px; }
  .ok { color:#00E5B4; }
  .pill { display:inline-block; background:#09312A; color:#00E5B4; border:1px solid #00B892; border-radius:999px; padding:3px 10px; font-size:11px; font-family:monospace; margin-bottom:14px; }
</style>
</head>
<body>
  <h1>Phantom Fingerprint Inspector</h1>
  <div class="sub">Live WebView runtime verification · Profile: ${profile.name.replace("<", "&lt;")}</div>
  <div class="pill">VPN: ${vpnLabel.replace("<", "&lt;")}</div>
  <div id="results"></div>
  <script>
    async function runAudit() {
      const rows = [];
      rows.push(['User-Agent', navigator.userAgent]);
      rows.push(['Platform / WebDriver', navigator.platform + ' · webdriver=' + navigator.webdriver]);
      rows.push(['CPU / Device Memory', navigator.hardwareConcurrency + ' cores · ' + navigator.deviceMemory + ' GB']);
      rows.push(['Screen / Depth / DPR', screen.width + 'x' + screen.height + ' · ' + screen.colorDepth + '-bit · DPR ' + window.devicePixelRatio]);
      rows.push(['Timezone / Languages', Intl.DateTimeFormat().resolvedOptions().timeZone + ' · ' + JSON.stringify(navigator.languages)]);
      try {
        const c = document.createElement('canvas'); c.width = 160; c.height = 36;
        const ctx = c.getContext('2d'); ctx.fillStyle='#00E5B4'; ctx.fillRect(4,4,80,20);
        ctx.fillStyle='#fff'; ctx.font='14px sans-serif'; ctx.fillText('PhantomFP', 8, 22);
        const url = c.toDataURL();
        let hash = 0; for (let i = 0; i < url.length; i++) hash = ((hash << 5) - hash + url.charCodeAt(i)) | 0;
        rows.push(['Canvas 2D Hash', '0x' + (hash >>> 0).toString(16).toUpperCase()]);
      } catch(e) { rows.push(['Canvas 2D', 'Protected']); }
      try {
        const gl = document.createElement('canvas').getContext('webgl');
        const dbg = gl && gl.getExtension('WEBGL_debug_renderer_info');
        const vendor = gl ? gl.getParameter(dbg ? dbg.UNMASKED_VENDOR_WEBGL : 37445) : 'N/A';
        const renderer = gl ? gl.getParameter(dbg ? dbg.UNMASKED_RENDERER_WEBGL : 37446) : 'N/A';
        rows.push(['WebGL GPU', vendor + ' / ' + renderer]);
      } catch(e) { rows.push(['WebGL GPU', 'Masked']); }
      try {
        const ch = navigator.userAgentData ? await navigator.userAgentData.getHighEntropyValues(['platform', 'model']) : null;
        rows.push(['Client Hints (Sec-CH-UA)', ch ? (ch.platform + ' · mobile=' + ch.mobile) : 'N/A']);
      } catch(e) {}
      try {
        const devs = navigator.mediaDevices ? await navigator.mediaDevices.enumerateDevices() : [];
        rows.push(['Media Devices', devs.length === 0 ? 'Hidden (0 devices)' : devs.map(d => d.kind + ': ' + d.label).join(' | ')]);
      } catch(e) {}
      try {
        const bat = navigator.getBattery ? await navigator.getBattery() : null;
        rows.push(['Battery & Sensors', bat ? ('Spoofed ' + Math.round(bat.level * 100) + '% · charging=' + bat.charging) : 'Blocked']);
      } catch(e) {}
      rows.push(['WebRTC Leak Shield', typeof window.RTCPeerConnection === 'undefined' ? 'Strictly Disabled (0 leaks)' : 'VPN Relay Mode Active']);
      try {
        navigator.geolocation.getCurrentPosition(p => {
          rows.push(['Geolocation Sync', p.coords.latitude.toFixed(4) + ', ' + p.coords.longitude.toFixed(4)]);
          render(rows);
        }, () => render(rows));
      } catch(e) { render(rows); }
    }
    function render(rows) {
      const root = document.getElementById('results');
      root.innerHTML = rows.map(([k, v]) => '<div class="card"><div class="k">' + k + '</div><div class="v ok">' + String(v).replace(/</g,'&lt;') + '</div></div>').join('');
    }
    setTimeout(runAudit, 120);
  </script>
</body>
</html>
        """.trimIndent()
    }
}
