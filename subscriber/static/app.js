"use strict";
// GNSS × VIO Monitor — 外部ライブラリなし（オフラインで動作）

const C = {
  text: "#eaf2ff", dim: "#8d9ab3", faint: "#55617a",
  cyan: "#4ff0ff", violet: "#8b7cff", mint: "#3df5a6", amber: "#ffc857", rose: "#ff5c7a",
};
const CONST_COLOR = { GPS: "#4fa8ff", QZSS: "#ff5c7a", Galileo: "#ffc857", BeiDou: "#3df5a6", GLONASS: "#b18cff", NavIC: "#ff9f5a", SBAS: "#9aa4b2" };
const CONST_PREFIX = { GPS: "G", QZSS: "J", Galileo: "E", BeiDou: "C", GLONASS: "R", NavIC: "I", SBAS: "S" };
const $ = (id) => document.getElementById(id);
const fmt = (v, d = 2) => (v === null || v === undefined || Number.isNaN(v) ? "—" : Number(v).toFixed(d));

// ------------------------------------------------------------------ state
const S = {
  gnss: null, gnssRecvT: 0, track: [], origin: null,
  vio: null, vioPath: [], lastVioPos: null, lastVioT: 0,
  image: null, imageRecvT: 0,
  stats: null, wsOk: false,
  series: { hacc: [], sats: [], vspd: [], rate: [] },
  raw: [], rawFilter: "all", rawQuery: "", paused: false, selected: null,
  lastSeq: {}, late: 0,
  dirty: { track: true, vio: true, sky: true, cn0: true, att: true, spark: true },
};
const SERIES_SPAN = 180; // 秒

function pushSeries(name, t, v) {
  const a = S.series[name];
  a.push([t, v]);
  while (a.length && t - a[0][0] > SERIES_SPAN) a.shift();
  S.dirty.spark = true;
}

// ------------------------------------------------------------------ websocket
function connect() {
  const ws = new WebSocket(`${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/ws`);
  ws.onopen = () => { S.wsOk = true; renderChips(); };
  ws.onclose = () => { S.wsOk = false; renderChips(); setTimeout(connect, 1500); };
  ws.onmessage = (e) => {
    const m = JSON.parse(e.data);
    if (m.msg === "hello") {
      S.stats = m.stats;
      (m.recent || []).forEach((ev) => addRaw(ev, true));
      Object.values(m.latest || {}).forEach(handleEvent);
      renderRawList();
      renderChips();
    } else if (m.msg === "event") {
      handleEvent(m.event);
      addRaw(m.event);
    } else if (m.msg === "stats") {
      S.stats = m;
      const total = Object.values(m.rates || {}).reduce((a, b) => a + b, 0);
      pushSeries("rate", Date.now() / 1000, total);
      renderChips();
    }
  };
}

// AWS IoT Core はメッセージの順番を保証しない。種類・端末ごとの通し番号（seq）より
// 古いものは「遅れて届いたもの」として画面の状態には反映しない（生データ一覧には出す）。
// 番号が大きく戻った場合や online の status が来た場合は、アプリが再起動したとみなす。
const SEQ_RESTART = 100;
function isLate(kind, p) {
  if (typeof p.seq !== "number") return false;
  const key = kind + "/" + p.device;
  const last = S.lastSeq[key];
  if (last != null && p.seq <= last && last - p.seq < SEQ_RESTART) {
    S.late++;
    return true;
  }
  S.lastSeq[key] = p.seq;
  return false;
}

function handleEvent(ev) {
  const p = ev.payload;
  if (typeof p !== "object" || p === null) return;
  if (ev.kind === "status" && p.online) {
    Object.keys(S.lastSeq).filter((k) => k.endsWith("/" + p.device)).forEach((k) => delete S.lastSeq[k]);
    return;
  }
  if (isLate(ev.kind, p)) return;
  if (ev.kind === "gnss") onGnss(p, ev);
  else if (ev.kind === "vio") onVio(p, ev);
  else if (ev.kind === "image") onImage(p, ev);
}

// ------------------------------------------------------------------ GNSS
function onGnss(p, ev) {
  S.gnss = p; S.gnssRecvT = ev.recv_t;
  const f = p.fix;
  const usedSet = new Set((p.sats || []).filter((s) => s.used).map((s) => s.c + s.svid));
  const seenSet = new Set((p.sats || []).map((s) => s.c + s.svid));
  $("sats").textContent = `${usedSet.size}/${seenSet.size}`;
  $("ttff").textContent = p.ttff_ms != null ? fmt(p.ttff_ms / 1000, 1) : "—";
  if (f) {
    $("lat").textContent = `${f.lat.toFixed(7)}°`;
    $("lon").textContent = `${f.lon.toFixed(7)}°`;
    $("hacc").textContent = fmt(f.hacc, 1);
    $("alt").textContent = fmt(f.alt, 1);
    $("spd").textContent = f.speed != null ? fmt(f.speed * 3.6, 1) : "—";
    // 端末が変わった・1km 以上飛んだら原点を取り直す
    if (S.origin && (S.origin.device !== p.device || Math.abs(f.lat - S.origin.lat) > 0.01 || Math.abs(f.lon - S.origin.lon) > 0.01)) {
      S.origin = null; S.track = [];
    }
    if (!S.origin) S.origin = { lat: f.lat, lon: f.lon, device: p.device };
    const e = (f.lon - S.origin.lon) * Math.cos((S.origin.lat * Math.PI) / 180) * 111320;
    const n = (f.lat - S.origin.lat) * 110540;
    const last = S.track[S.track.length - 1];
    if (!last || last.time !== f.time) S.track.push({ e, n, acc: f.hacc || 0, time: f.time });
    if (S.track.length > 5000) S.track.shift();
    pushSeries("hacc", ev.recv_t, f.hacc);
  }
  pushSeries("sats", ev.recv_t, usedSet.size);
  renderConstTable(p.sats || []);
  S.dirty.track = S.dirty.sky = S.dirty.cn0 = true;
}

function renderConstTable(sats) {
  const by = {};
  sats.forEach((s) => {
    const o = (by[s.c] ||= { seen: new Set(), used: new Set(), l5: 0, cn0: [] });
    o.seen.add(s.svid);
    if (s.used) o.used.add(s.svid);
    if (s.band === "L5" && s.used) o.l5++;
    if (s.cn0 > 0) o.cn0.push(s.cn0);
  });
  const rows = Object.entries(by).sort((a, b) => b[1].seen.size - a[1].seen.size);
  $("const").innerHTML = rows.map(([c, o]) => {
    const avg = o.cn0.length ? o.cn0.reduce((a, b) => a + b, 0) / o.cn0.length : 0;
    const col = CONST_COLOR[c] || C.dim;
    return `<tr><td><span class="sw" style="background:${col}"></span>${c}</td>
      <td class="n">${o.used.size}/${o.seen.size}</td><td class="n">L5 ${o.l5}</td>
      <td style="width:38%"><div class="bar"><div style="width:${Math.min(100, (avg / 50) * 100)}%;background:${col}"></div></div></td>
      <td class="n">${avg.toFixed(0)}</td></tr>`;
  }).join("");
}

// ------------------------------------------------------------------ VIO
function onVio(p, ev) {
  S.vio = p;
  const [x, y, z] = p.pos || [0, 0, 0];
  $("vx").textContent = fmt(x); $("vy").textContent = fmt(y); $("vz").textContent = fmt(z);
  $("vdist").textContent = fmt(p.dist); $("vfeat").textContent = p.features ?? 0; $("vfps").textContent = fmt(p.fps, 0);
  const st = $("vio-state");
  st.textContent = p.tracking + (p.failure ? ` · ${p.failure}` : "");
  st.className = "badge " + (p.tracking === "TRACKING" ? "ok" : "warn");
  // 原点リセット・アプリ再起動・端末の切り替えを検出したら軌跡を描き直す。
  // 遅れて届いたメッセージは handleEvent で除いてあるので、累積距離が減るのは原点リセットのときだけ
  const L = S.lastVio;
  if (L && (p.device !== L.device || p.seq < L.seq || p.dist + 0.05 < L.dist)) { S.vioPath = []; S.lastVioPos = null; }
  const last = S.vioPath[S.vioPath.length - 1];
  // 10 cm 以上動いたら 1 点。2 万点（約 2 km 分）を超えたら古い点から捨てる
  if (!last || Math.hypot(x - last.x, z - last.z) > 0.1) S.vioPath.push({ x, z });
  if (S.vioPath.length > 20000) S.vioPath.shift();
  if (S.lastVioPos) {
    const dt = (p.t - S.lastVioT) / 1000;
    if (dt > 0 && dt < 2) {
      const v = Math.hypot(x - S.lastVioPos[0], y - S.lastVioPos[1], z - S.lastVioPos[2]) / dt;
      pushSeries("vspd", ev.recv_t, v);
    }
  }
  S.lastVio = p; S.lastVioPos = [x, y, z]; S.lastVioT = p.t;
  S.dirty.vio = S.dirty.att = true;
}

// ------------------------------------------------------------------ Camera
const film = [];
function onImage(p, ev) {
  if (!ev.image_url) return;
  S.image = p; S.imageRecvT = ev.recv_t;
  $("cam-info").textContent = `#${p.seq} · ${p.w}×${p.h} · ${(p.jpeg_bytes || 0) > 0 ? (p.jpeg_bytes / 1024).toFixed(1) + " KB" : ""}`;
  const img = new Image();
  img.onload = () => {
    const rot = ((p.rot || 0) % 360 + 360) % 360;
    const swap = rot === 90 || rot === 270;
    const off = document.createElement("canvas");
    off.width = swap ? img.height : img.width;
    off.height = swap ? img.width : img.height;
    const g = off.getContext("2d");
    g.translate(off.width / 2, off.height / 2);
    g.rotate((rot * Math.PI) / 180);
    g.drawImage(img, -img.width / 2, -img.height / 2);
    drawCamera(off);
    const url = off.toDataURL("image/jpeg", 0.85);
    film.unshift(url);
    if (film.length > 6) film.pop();
    $("film").innerHTML = film.map((u) => `<img src="${u}" alt="">`).join("");
  };
  img.src = ev.image_url;
}

function drawCamera(src) {
  const cv = $("cv-cam");
  const { g, w, h } = fit(cv);
  g.fillStyle = "#000"; g.fillRect(0, 0, w, h);
  const s = Math.max(w / src.width, h / src.height);
  const dw = src.width * s, dh = src.height * s;
  g.drawImage(src, (w - dw) / 2, (h - dh) / 2, dw, dh);
  // HUD 枠
  g.strokeStyle = "rgba(79,240,255,.55)"; g.lineWidth = 2;
  const m = 14, L = 22;
  [[m, m, 1, 1], [w - m, m, -1, 1], [m, h - m, 1, -1], [w - m, h - m, -1, -1]].forEach(([x, y, sx, sy]) => {
    g.beginPath(); g.moveTo(x, y + sy * L); g.lineTo(x, y); g.lineTo(x + sx * L, y); g.stroke();
  });
}

// ------------------------------------------------------------------ canvas helpers
function fit(cv) {
  const dpr = window.devicePixelRatio || 1;
  const w = cv.clientWidth, h = cv.clientHeight;
  if (cv.width !== Math.round(w * dpr) || cv.height !== Math.round(h * dpr)) {
    cv.width = Math.round(w * dpr); cv.height = Math.round(h * dpr);
  }
  const g = cv.getContext("2d");
  g.setTransform(dpr, 0, 0, dpr, 0, 0);
  g.clearRect(0, 0, w, h);
  return { g, w, h };
}

function niceStep(span) {
  const raw = span / 6;
  const p = Math.pow(10, Math.floor(Math.log10(raw)));
  const n = raw / p;
  return (n < 1.5 ? 1 : n < 3.5 ? 2 : n < 7.5 ? 5 : 10) * p;
}

/** 平面プロット（ENU / VIO 共通）。pts: [{x,y}]、上が北(+y)。 */
function drawPlane(cv, pts, opt) {
  const { g, w, h } = fit(cv);
  let minX = 0, maxX = 0, minY = 0, maxY = 0;
  pts.forEach((p) => { minX = Math.min(minX, p.x); maxX = Math.max(maxX, p.x); minY = Math.min(minY, p.y); maxY = Math.max(maxY, p.y); });
  const span = Math.max(opt.minSpan, (maxX - minX) * 1.25, (maxY - minY) * 1.25 * (w / h));
  const scale = w / span;
  const cx = (minX + maxX) / 2, cy = (minY + maxY) / 2;
  const X = (x) => w / 2 + (x - cx) * scale;
  const Y = (y) => h / 2 - (y - cy) * scale;

  // 背景グロー
  const bg = g.createRadialGradient(w / 2, h / 2, 0, w / 2, h / 2, Math.max(w, h) * 0.7);
  bg.addColorStop(0, "rgba(79,240,255,0.06)"); bg.addColorStop(1, "rgba(0,0,0,0)");
  g.fillStyle = bg; g.fillRect(0, 0, w, h);

  // グリッド
  const step = niceStep(span);
  g.lineWidth = 1;
  g.font = "10px " + getComputedStyle(document.body).getPropertyValue("--mono");
  for (let v = Math.floor((cx - span) / step) * step; v < cx + span; v += step) {
    const px = X(v); if (px < 0 || px > w) continue;
    g.strokeStyle = Math.abs(v) < 1e-9 ? "rgba(255,255,255,.14)" : "rgba(255,255,255,.05)";
    g.beginPath(); g.moveTo(px, 0); g.lineTo(px, h); g.stroke();
  }
  for (let v = Math.floor((cy - span) / step) * step; v < cy + span; v += step) {
    const py = Y(v); if (py < 0 || py > h) continue;
    g.strokeStyle = Math.abs(v) < 1e-9 ? "rgba(255,255,255,.14)" : "rgba(255,255,255,.05)";
    g.beginPath(); g.moveTo(0, py); g.lineTo(w, py); g.stroke();
  }
  // 原点
  g.strokeStyle = C.dim; g.beginPath(); g.arc(X(0), Y(0), 5, 0, Math.PI * 2); g.stroke();

  // 精度円
  if (opt.acc && pts.length) {
    const p = pts[pts.length - 1];
    const r = p.acc * scale;
    const gr = g.createRadialGradient(X(p.x), Y(p.y), 0, X(p.x), Y(p.y), r);
    gr.addColorStop(0, "rgba(61,245,166,.18)"); gr.addColorStop(1, "rgba(61,245,166,.04)");
    g.fillStyle = gr; g.beginPath(); g.arc(X(p.x), Y(p.y), r, 0, Math.PI * 2); g.fill();
    g.strokeStyle = "rgba(61,245,166,.45)"; g.setLineDash([4, 4]); g.stroke(); g.setLineDash([]);
  }

  // 軌跡
  if (pts.length > 1) {
    const a = pts[0], b = pts[pts.length - 1];
    const grad = g.createLinearGradient(X(a.x), Y(a.y), X(b.x), Y(b.y));
    grad.addColorStop(0, opt.c0); grad.addColorStop(1, opt.c1);
    g.lineJoin = "round"; g.lineCap = "round";
    g.strokeStyle = grad;
    g.globalAlpha = 0.15; g.lineWidth = 10; trace(); g.stroke();
    g.globalAlpha = 1; g.lineWidth = 2.5; trace(); g.stroke();
    function trace() { g.beginPath(); pts.forEach((p, i) => (i ? g.lineTo(X(p.x), Y(p.y)) : g.moveTo(X(p.x), Y(p.y)))); }
    if (opt.dots) { g.fillStyle = "rgba(255,255,255,.35)"; pts.forEach((p) => { g.beginPath(); g.arc(X(p.x), Y(p.y), 1.4, 0, 7); g.fill(); }); }
  }

  // 現在位置
  if (pts.length) {
    const p = pts[pts.length - 1], px = X(p.x), py = Y(p.y);
    if (opt.heading != null) {
      const a = (opt.heading - 90) * Math.PI / 180;
      const R = 46;
      const fg = g.createRadialGradient(px, py, 0, px, py, R);
      fg.addColorStop(0, hexA(opt.c1, 0.5)); fg.addColorStop(1, hexA(opt.c1, 0));
      g.fillStyle = fg; g.beginPath(); g.moveTo(px, py); g.arc(px, py, R, a - 0.5, a + 0.5); g.closePath(); g.fill();
    }
    g.fillStyle = hexA(opt.c1, 0.3); g.beginPath(); g.arc(px, py, 11, 0, 7); g.fill();
    g.fillStyle = opt.c1; g.beginPath(); g.arc(px, py, 5.5, 0, 7); g.fill();
    g.fillStyle = "#fff"; g.beginPath(); g.arc(px, py, 2, 0, 7); g.fill();
  }

  // スケールバー
  const barPx = step * scale;
  g.strokeStyle = C.dim; g.lineWidth = 2;
  g.beginPath(); g.moveTo(14, h - 16); g.lineTo(14 + barPx, h - 16); g.stroke();
  g.fillStyle = C.dim;
  g.fillText(step >= 1 ? `${step} m` : `${Math.round(step * 100)} cm`, 14, h - 22);
  // 方位
  g.fillStyle = C.faint; g.textAlign = "right";
  g.fillText(opt.northLabel, w - 12, 18);
  g.textAlign = "left";
  if (!pts.length) { g.fillStyle = C.faint; g.textAlign = "center"; g.fillText(opt.empty, w / 2, h / 2 + 24); g.textAlign = "left"; }
}

function hexA(hex, a) {
  const n = parseInt(hex.slice(1), 16);
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${a})`;
}

// ------------------------------------------------------------------ sky / cn0 / attitude
let sweep = 0;
function drawSky() {
  const cv = $("cv-sky");
  const { g, w, h } = fit(cv);
  const cx = w / 2, cy = h / 2, R = Math.min(w, h) / 2 - 18;
  const glow = g.createRadialGradient(cx, cy, 0, cx, cy, R * 1.1);
  glow.addColorStop(0, "rgba(79,240,255,.16)"); glow.addColorStop(1, "rgba(79,240,255,0)");
  g.fillStyle = glow; g.beginPath(); g.arc(cx, cy, R * 1.1, 0, 7); g.fill();
  // スイープ
  sweep = (sweep + 1.2) % 360;
  const a0 = (sweep - 90) * Math.PI / 180;
  const sg = g.createConicGradient ? g.createConicGradient(a0 - 1, cx, cy) : null;
  if (sg) {
    sg.addColorStop(0, "rgba(79,240,255,0)"); sg.addColorStop(1 / (2 * Math.PI), "rgba(79,240,255,.22)"); sg.addColorStop(1 / (2 * Math.PI) + 0.001, "rgba(79,240,255,0)");
    g.fillStyle = sg; g.beginPath(); g.moveTo(cx, cy); g.arc(cx, cy, R, a0 - 1, a0); g.closePath(); g.fill();
  }
  g.strokeStyle = "rgba(255,255,255,.12)"; g.lineWidth = 1;
  [1, 2 / 3, 1 / 3].forEach((f) => { g.beginPath(); g.arc(cx, cy, R * f, 0, 7); g.stroke(); });
  g.beginPath(); g.moveTo(cx - R, cy); g.lineTo(cx + R, cy); g.moveTo(cx, cy - R); g.lineTo(cx, cy + R); g.stroke();
  g.fillStyle = C.dim; g.font = "bold 10px sans-serif"; g.textAlign = "center"; g.textBaseline = "middle";
  [["N", 0, -1], ["E", 1, 0], ["S", 0, 1], ["W", -1, 0]].forEach(([t, dx, dy]) => g.fillText(t, cx + dx * (R + 10), cy + dy * (R + 10)));
  g.fillStyle = C.faint; g.font = "9px sans-serif";
  g.fillText("60°", cx + 4, cy - R / 3 - 6); g.fillText("30°", cx + 4, cy - 2 * R / 3 - 6);

  const sats = (S.gnss && S.gnss.sats) || [];
  const merged = {};
  sats.forEach((s) => {
    const k = s.c + s.svid;
    const o = (merged[k] ||= { ...s, l5: false, usedAny: false });
    if (s.cn0 > o.cn0) Object.assign(o, { cn0: s.cn0, az: s.az, el: s.el });
    o.l5 ||= s.band === "L5"; o.usedAny ||= s.used;
  });
  const showLabels = Object.values(merged).filter((s) => s.usedAny).length <= 20 || R > 180;
  Object.values(merged).forEach((s) => {
    if (s.el == null || s.el < 0 || (s.az === 0 && s.el === 0)) return;
    const r = R * (90 - s.el) / 90, a = s.az * Math.PI / 180;
    const x = cx + r * Math.sin(a), y = cy - r * Math.cos(a);
    const col = CONST_COLOR[s.c] || C.dim;
    const d = 3.5 + Math.max(0, Math.min(40, (s.cn0 || 0) - 10)) / 40 * 4;
    if (s.usedAny) { g.fillStyle = hexA(col, 0.25); g.beginPath(); g.arc(x, y, d * 2.3, 0, 7); g.fill(); }
    g.fillStyle = s.usedAny ? col : hexA(col, 0.35); g.beginPath(); g.arc(x, y, d, 0, 7); g.fill();
    if (s.l5) { g.strokeStyle = "rgba(255,255,255,.85)"; g.lineWidth = 1.2; g.beginPath(); g.arc(x, y, d + 3, 0, 7); g.stroke(); }
    if (s.usedAny && showLabels) { g.fillStyle = C.dim; g.font = "9px " + "monospace"; g.fillText((CONST_PREFIX[s.c] || "?") + s.svid, x, y + d + 9); }
  });
  g.textAlign = "left"; g.textBaseline = "alphabetic";
}

function drawCn0() {
  const cv = $("cv-cn0");
  const { g, w, h } = fit(cv);
  const sats = ((S.gnss && S.gnss.sats) || []).filter((s) => s.cn0 > 0).sort((a, b) => b.cn0 - a.cn0).slice(0, 28);
  const lh = 14, ch = h - lh;
  g.strokeStyle = "rgba(255,255,255,.06)"; g.fillStyle = C.faint; g.font = "9px monospace";
  [20, 30, 40].forEach((v) => { const y = ch * (1 - v / 50); g.beginPath(); g.moveTo(22, y); g.lineTo(w, y); g.stroke(); g.fillText(v, 0, y + 3); });
  if (!sats.length) return;
  const slot = (w - 24) / sats.length, bw = slot * 0.58;
  sats.forEach((s, i) => {
    const bh = ch * Math.min(50, s.cn0) / 50, x = 24 + i * slot + (slot - bw) / 2;
    const col = CONST_COLOR[s.c] || C.dim;
    const gr = g.createLinearGradient(0, ch - bh, 0, ch);
    gr.addColorStop(0, col); gr.addColorStop(1, hexA(col, s.used ? 0.3 : 0.08));
    g.fillStyle = gr; roundRect(g, x, ch - bh, bw, bh, bw / 2); g.fill();
    if (s.band === "L5") { g.fillStyle = "#fff"; g.beginPath(); g.arc(x + bw / 2, ch - bh - 5, 1.8, 0, 7); g.fill(); }
    if (slot >= 22 || i % 2 === 0) { g.fillStyle = C.faint; g.textAlign = "center"; g.fillText((CONST_PREFIX[s.c] || "?") + s.svid, x + bw / 2, h - 2); g.textAlign = "left"; }
  });
}

function roundRect(g, x, y, w, h, r) {
  r = Math.min(r, w / 2, h / 2);
  g.beginPath(); g.moveTo(x + r, y); g.arcTo(x + w, y, x + w, y + h, r); g.arcTo(x + w, y + h, x, y + h, r);
  g.arcTo(x, y + h, x, y, r); g.arcTo(x, y, x + w, y, r); g.closePath();
}

function drawAttitude() {
  const cv = $("cv-att");
  const { g, w, h } = fit(cv);
  const ypr = (S.vio && S.vio.ypr) || [0, 0, 0];
  const items = [["YAW", ypr[0], 180, C.cyan], ["PITCH", ypr[1], 90, C.violet], ["ROLL", ypr[2], 180, C.amber]];
  const cw = w / 3, R = Math.min(cw, h * 1.4) / 2 - 10;
  items.forEach(([label, v, range, col], i) => {
    const cx = cw * i + cw / 2, cy = h * 0.62;
    g.lineCap = "round"; g.lineWidth = 6;
    g.strokeStyle = "rgba(255,255,255,.1)"; g.beginPath(); g.arc(cx, cy, R, Math.PI * 0.75, Math.PI * 2.25); g.stroke();
    const f = Math.max(-1, Math.min(1, (v || 0) / range));
    const top = Math.PI * 1.5;
    g.strokeStyle = col; g.beginPath();
    if (f >= 0) g.arc(cx, cy, R, top, top + f * Math.PI * 0.75); else g.arc(cx, cy, R, top + f * Math.PI * 0.75, top);
    g.stroke();
    g.fillStyle = C.text; g.font = "bold 15px monospace"; g.textAlign = "center";
    g.fillText(`${v >= 0 ? "+" : ""}${(v || 0).toFixed(0)}°`, cx, cy + 4);
    g.fillStyle = C.dim; g.font = "9px sans-serif"; g.fillText(label, cx, cy + 18);
    g.textAlign = "left";
  });
}

function drawSpark(id, data, col, opts = {}) {
  const cv = $(id);
  const { g, w, h } = fit(cv);
  if (data.length < 2) { g.fillStyle = C.faint; g.font = "10px sans-serif"; g.fillText("データ待ち…", 4, h / 2); return; }
  const now = Date.now() / 1000;
  const t0 = now - SERIES_SPAN;
  let max = opts.max ?? Math.max(...data.map((d) => d[1]), 0.001) * 1.15;
  let min = opts.min ?? 0;
  const X = (t) => ((t - t0) / SERIES_SPAN) * (w - 34);
  const Y = (v) => h - 4 - ((v - min) / (max - min)) * (h - 10);
  const gr = g.createLinearGradient(0, 0, 0, h);
  gr.addColorStop(0, hexA(col, 0.35)); gr.addColorStop(1, hexA(col, 0));
  g.beginPath(); data.forEach(([t, v], i) => (i ? g.lineTo(X(t), Y(v)) : g.moveTo(X(t), Y(v))));
  g.lineTo(X(data[data.length - 1][0]), h); g.lineTo(X(data[0][0]), h); g.closePath(); g.fillStyle = gr; g.fill();
  g.beginPath(); data.forEach(([t, v], i) => (i ? g.lineTo(X(t), Y(v)) : g.moveTo(X(t), Y(v))));
  g.strokeStyle = col; g.lineWidth = 1.8; g.stroke();
  const [lt, lv] = data[data.length - 1];
  g.fillStyle = col; g.beginPath(); g.arc(X(lt), Y(lv), 3, 0, 7); g.fill();
  g.fillStyle = C.text; g.font = "bold 11px monospace"; g.fillText(lv.toFixed(opts.d ?? 1), w - 32, Y(lv) + 4);
}

// ------------------------------------------------------------------ chips
function renderChips() {
  setChip("chip-ws", S.wsOk ? "ok" : "bad", S.wsOk ? "connected" : "reconnecting…");
  const st = S.stats;
  if (!st) return;
  setChip("chip-mqtt", st.mqtt_connected ? "ok" : "bad", st.broker);
  const devs = Object.values(st.devices || {});
  const on = devs.filter((d) => d.online);
  const recent = S.gnssRecvT && Date.now() / 1000 - Math.max(S.gnssRecvT, S.imageRecvT) < 5;
  if (on.length) setChip("chip-dev", recent ? "ok" : "warn", on.map((d) => `${d.device} (${d.model || ""})`).join(", "));
  else setChip("chip-dev", "bad", devs.length ? `${devs.map((d) => d.device).join(", ")} offline` : "未接続");
  $("kbps").textContent = `${st.kbps_in.toFixed(0)} kbps`;
  $("session").textContent = `data/${st.session}  ${(st.bytes_saved / 1048576).toFixed(1)} MB`;
  $("session").parentElement.title = st.session_path;
  const c = st.counts || {};
  $("counts").textContent = `gnss ${c.gnss || 0} · vio ${c.vio || 0} · image ${c.image || 0} · status ${c.status || 0}` +
    (S.late ? ` · 順番の入れ替わり ${S.late}（表示から除外）` : "");
}
function setChip(id, cls, text) {
  const el = $(id);
  el.className = "chip " + cls;
  el.querySelector(".v").textContent = text;
}

// ------------------------------------------------------------------ raw stream
const MAX_RAW = 600;
function addRaw(ev, bulk) {
  if (S.paused) return;
  S.raw.push(ev);
  if (S.raw.length > MAX_RAW) S.raw.shift();
  if (!bulk) rawDirty = true;
}
let rawDirty = false;

function rawMatches(ev) {
  if (S.rawFilter !== "all" && ev.kind !== S.rawFilter) return false;
  if (!S.rawQuery) return true;
  return (ev.topic + JSON.stringify(ev.payload)).toLowerCase().includes(S.rawQuery);
}

function preview(ev) {
  const p = ev.payload;
  if (typeof p !== "object" || !p) return String(p);
  if (ev.kind === "gnss") return p.fix ? `lat ${p.fix.lat.toFixed(6)} lon ${p.fix.lon.toFixed(6)} ±${fmt(p.fix.hacc, 1)}m · sats ${(p.sats || []).length}` : `no fix · sats ${(p.sats || []).length}`;
  if (ev.kind === "vio") return `${p.tracking} pos [${(p.pos || []).map((v) => fmt(v)).join(", ")}] ypr [${(p.ypr || []).map((v) => fmt(v, 0)).join(", ")}]`;
  if (ev.kind === "image") return `#${p.seq} ${p.w}×${p.h} rot ${p.rot} · ${p.jpeg_b64}`;
  if (ev.kind === "status") return `${p.online ? "ONLINE" : "OFFLINE"} ${p.model || ""} app ${p.app || ""}`;
  return JSON.stringify(p).slice(0, 160);
}

function renderRawList() {
  const list = $("raw-list");
  const items = S.raw.filter(rawMatches).slice(-250).reverse();
  list.innerHTML = items.map((ev) => {
    const t = new Date(ev.recv_t * 1000);
    const ts = t.toLocaleTimeString("ja-JP", { hour12: false }) + "." + String(t.getMilliseconds()).padStart(3, "0");
    const sel = S.selected === ev ? " sel" : "";
    return `<div class="row${sel}" data-i="${S.raw.indexOf(ev)}"><span class="t">${ts}</span><span class="k k-${["gnss", "vio", "image", "status"].includes(ev.kind) ? ev.kind : "other"}">${ev.kind.toUpperCase()}</span><span class="p">${esc(preview(ev))}</span><span class="s">${fmtSize(ev.size)}</span></div>`;
  }).join("");
}
function fmtSize(n) { return n >= 1024 ? (n / 1024).toFixed(1) + "K" : n + "B"; }
function esc(s) { return s.replace(/[&<>]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;" }[c])); }

function showRaw(ev) {
  S.selected = ev;
  const t = new Date(ev.recv_t * 1000);
  const lag = ev.payload && ev.payload.t ? ` · 遅延 ${(ev.recv_t * 1000 - ev.payload.t).toFixed(0)} ms` : "";
  $("raw-meta").innerHTML = `<b style="color:var(--text)">${esc(ev.topic)}</b> · ${fmtSize(ev.size)} · ${t.toLocaleString("ja-JP")}${lag}` +
    (ev.image_url ? ` · <a href="${ev.image_url}" target="_blank" style="color:var(--cyan)">JPEG を開く</a>` : "");
  $("raw-json").innerHTML = highlight(JSON.stringify(ev.payload, null, 2));
  renderRawList();
}

function highlight(json) {
  return esc(json).replace(/("(\\u[a-fA-F0-9]{4}|\\[^u]|[^\\"])*"(\s*:)?|\b(true|false)\b|\bnull\b|-?\d+(?:\.\d*)?(?:[eE][+\-]?\d+)?)/g, (m) => {
    let cls = "j-num";
    if (/^"/.test(m)) cls = /:$/.test(m) ? "j-key" : "j-str";
    else if (/true|false/.test(m)) cls = "j-bool";
    else if (/null/.test(m)) cls = "j-null";
    return `<span class="${cls}">${m}</span>`;
  });
}

$("raw-list").addEventListener("click", (e) => {
  const row = e.target.closest(".row");
  if (row) showRaw(S.raw[+row.dataset.i]);
});
$("filters").addEventListener("click", (e) => {
  const b = e.target.closest("button"); if (!b) return;
  S.rawFilter = b.dataset.k;
  document.querySelectorAll("#filters button").forEach((x) => x.classList.toggle("on", x === b));
  renderRawList();
});
$("q").addEventListener("input", (e) => { S.rawQuery = e.target.value.trim().toLowerCase(); renderRawList(); });
$("pause").addEventListener("click", (e) => {
  S.paused = !S.paused;
  e.target.classList.toggle("on", S.paused);
  e.target.textContent = S.paused ? "▶ 再開" : "⏸ 一時停止";
});
$("film").addEventListener("click", (e) => {
  if (e.target.tagName === "IMG") { $("lightbox-img").src = e.target.src; $("lightbox").classList.add("on"); }
});
$("lightbox").addEventListener("click", () => $("lightbox").classList.remove("on"));

// ------------------------------------------------------------------ render loop
let lastRaw = 0;
function frame(ts) {
  if (S.dirty.track) {
    drawPlane($("cv-track"), S.track.map((p) => ({ x: p.e, y: p.n, acc: p.acc })), {
      minSpan: 20, c0: C.violet, c1: C.mint, acc: true, dots: true,
      heading: S.gnss && S.gnss.fix && S.gnss.fix.bearing != null && S.gnss.fix.speed > 0.5 ? S.gnss.fix.bearing : null,
      northLabel: "↑ N（東西南北）", empty: "GNSS の測位待ち…",
    });
    S.dirty.track = false;
  }
  if (S.dirty.vio) {
    // VIO: x 右, z 手前 → 上から見て上が -z
    drawPlane($("cv-vio"), S.vioPath.map((p) => ({ x: p.x, y: -p.z })), {
      minSpan: 3, c0: C.violet, c1: C.cyan, heading: S.vio && S.vio.ypr ? S.vio.ypr[0] : null,
      northLabel: "↑ 開始時の正面方向", empty: "VIO データ待ち…",
    });
    S.dirty.vio = false;
  }
  if (S.dirty.att) { drawAttitude(); S.dirty.att = false; }
  drawSky(); // スイープアニメーションのため毎フレーム
  if (S.dirty.cn0) { drawCn0(); S.dirty.cn0 = false; }
  if (S.dirty.spark) {
    drawSpark("sp-hacc", S.series.hacc, C.mint);
    drawSpark("sp-sats", S.series.sats, C.violet, { d: 0 });
    drawSpark("sp-vspd", S.series.vspd, C.cyan, { d: 2 });
    drawSpark("sp-rate", S.series.rate, C.amber, { d: 1 });
    S.dirty.spark = false;
  }
  if (rawDirty && ts - lastRaw > 250) { renderRawList(); rawDirty = false; lastRaw = ts; }
  // 鮮度表示
  const now = Date.now() / 1000;
  $("age").textContent = S.gnssRecvT ? Math.max(0, now - S.gnssRecvT).toFixed(0) : "—";
  $("cam-live").classList.toggle("on", S.imageRecvT && now - S.imageRecvT < 3);
  requestAnimationFrame(frame);
}
window.addEventListener("resize", () => Object.keys(S.dirty).forEach((k) => (S.dirty[k] = true)));
setInterval(() => (S.dirty.spark = true), 1000);
connect();
requestAnimationFrame(frame);
