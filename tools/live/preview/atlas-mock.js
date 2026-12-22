/* Offline stand-in for the Java side of atlas.html. PlanetAtlas, PlanetNames and EntryBeacon paint their
 * geometry with GuiGraphics and queue text through AtlasType, which positions line0..line63 of atlas.html.
 * This file ports that drawing to a canvas behind the lines and writes the same inline styles AtlasType
 * writes, so the page can be judged with realistic geometry in a browser. It mirrors the Java; it is not
 * the Java. Planet portraits are stand-in images, star dust is static, and vanilla font widths are estimated.
 * The atlas-*.json fixtures load this file into atlas.html and call AtlasMock.load(doc, options):
 *   scene radar | file | hud · gui (GUI scale, 3) · index (selected body) · count (bodies, 0 = not synced)
 *   t (ms since open) · pick (ms since the selection) · since (dossier page age) — ?t= on the preview sets all three
 *   dossier · spread · hover (list row) · hot (mouse on the action) · hotSince (ms since hover began)
 *   portraitSrc + portraitCrop [sx,sy,sw,sh] · hud: tags [[name,x,y,color]] · beacon [x,y] · card · sighted */
(function () {
  var GOLD = 0xfffcea00, WHITE = 0xfffafafa, GRAY = 0xff8a8a8a, SOFT = 0xffb3b3b3, INK = 0xff141414,
    LINE = 0xff383838, RAISED = 0xff1f1f1f, MINT = 0xff00d872, ORBIT = 0.86, BODY = 0, TECH = 1, LABEL = 2;
  var FACES = ["", "font-family:\"AG Tech\";", "font-family:\"AG Label\";"];
  var NODES = [
    { name: "太阳", frame: "sol", dim: null, star: true, radius: 696000000, phase: 0, color: 0xfffcba00, land: false, d: 0 },
    { name: "朱砂星", frame: "cinnabar", dim: "afterglow:cinnabar", radius: 180000, phase: 2.35, color: 0xfffc6c00, land: true, d: 1 },
    { name: "主世界", frame: "earth", dim: "minecraft:overworld", radius: 6371000, phase: -0.55, color: 0xff24bafc, land: true, d: 2 },
    { name: "月球", frame: "moon", dim: "rocketnautics:moon", radius: 1737000, phase: -0.42, color: 0xffb3b3b3, land: true, d: 3 },
    { name: "铜绿星", frame: "verdigris", dim: "afterglow:verdigris", radius: 840000, phase: 0.9, color: 0xff06a2a2, land: true, d: 4 },
    { name: "暮林星", frame: "gloam", dim: "twilightforest:twilight_forest", radius: 1200000, phase: 3.6, color: 0xff904ef0, land: true, d: 5 },
    { name: "气态巨星", frame: "gas_giant", dim: null, star: false, radius: 58000000, phase: 4.6, color: 0xffb3b3b3, land: false, d: 6 },
    { name: "冰封星", frame: "ice_world", dim: null, star: false, radius: 2400000, phase: 5.5, color: 0xffb3b3b3, land: false, d: 7 }
  ];
  var g, k, W, H, lines, doc, S;
  function hex(c) { return "#" + ("000000" + (c & 0xffffff).toString(16)).slice(-6); }
  function rgba(c) { return "rgba(" + ((c >> 16) & 255) + "," + ((c >> 8) & 255) + "," + (c & 255) + "," + (((c >>> 24) & 255) / 255) + ")"; }
  function fill(x0, y0, x1, y1, c) {
    if (x1 < x0) { var t = x0; x0 = x1; x1 = t; } if (y1 < y0) { t = y0; y0 = y1; y1 = t; }
    g.fillStyle = rgba(c >>> 0); g.fillRect(x0 * S, y0 * S, (x1 - x0) * S, (y1 - y0) * S);
  }
  function fillGradient(x0, y0, x1, y1, c0, c1) {
    var gr = g.createLinearGradient(0, y0 * S, 0, y1 * S); gr.addColorStop(0, rgba(c0 >>> 0)); gr.addColorStop(1, rgba(c1 >>> 0));
    g.fillStyle = gr; g.fillRect(x0 * S, y0 * S, (x1 - x0) * S, (y1 - y0) * S);
  }
  function outline(x0, y0, x1, y1, c) { fill(x0, y0, x1, y0 + 1, c); fill(x0, y1 - 1, x1, y1, c); fill(x0, y0 + 1, x0 + 1, y1 - 1, c); fill(x1 - 1, y0 + 1, x1, y1 - 1, c); }
  function dot(x, y, r, c) {
    if (r < 2) { fill(x - r, y - r, x + r + 1, y + r + 1, c); return; }
    var rr = (r + .5) * (r + .5);
    for (var dy = -r; dy <= r; dy++) { var hw = Math.trunc(Math.sqrt(rr - dy * dy)); fill(x - hw, y + dy, x + hw + 1, y + dy + 1, c); }
  }
  function dim(c, f) { return (0xff000000 | (Math.trunc(((c >> 16) & 255) * f) << 16) | (Math.trunc(((c >> 8) & 255) * f) << 8) | Math.trunc((c & 255) * f)) >>> 0; }
  /* PlanetAtlas.body: a disc lit from (lx, ly); the hemisphere facing away from the star takes a dark shade. */
  function body(x, y, r, c, lx, ly) {
    dot(x, y, r, c); var l = Math.hypot(lx, ly); if (r < 2 || l < 1) return;
    lx /= l; ly /= l; var shade = dim(c, .5), rr = (r + .5) * (r + .5);
    for (var dy = -r; dy <= r; dy++) {
      var hw = Math.trunc(Math.sqrt(rr - dy * dy)), a = -hw, b = hw, edge = -dy * ly / lx;
      if (Math.abs(lx) < 1e-3) { if (dy * ly >= 0) continue; }
      else if (lx > 0) b = Math.min(hw, Math.ceil(edge) - 1); else a = Math.max(-hw, Math.floor(edge) + 1);
      if (b >= a) fill(x + a, y + dy, x + b + 1, y + dy + 1, shade);
    }
  }
  function unit(t) { return Math.max(0, Math.min(1, t)); }
  function out(t) { var u = 1 - unit(t); return 1 - u * u * u * u; }
  function expo(t) { var u = unit(t); return u >= 1 ? 1 : 1 - Math.pow(2, -10 * u); }
  function vw(s) { var w = 0; for (var i = 0; i < s.length; i++) { var c = s.charCodeAt(i); w += c > 0x2e80 ? 9 : c === 32 ? 4 : /[il!.,:;|']/.test(s[i]) ? 2 : /[tI]/.test(s[i]) ? 4 : 6; } return w; }
  function add(label, x, y, color, max, face, size, outline_, centered) {
    lines.push({ label: label, x: x, y: y, color: color, max: max > 0 ? Math.max(1, max) : 0, face: face || 0, size: size || 0, outline: !!outline_, centered: !!centered });
  }
  function text(s, x, y, c, max, face) { add(s, x, y, c, max || 0, face || BODY); }
  function center(s, x, y, c, max) { add(s, x, y, c, max || 0, BODY, 0, false, true); }
  /* AtlasType.render: same slots, same inline style strings. Chrome needs -webkit-text-stroke beside text-stroke. */
  function paint() {
    doc.body.setAttribute("style", "font-size:" + Math.round(9.4 / k) + "px;line-height:" + Math.round(11 / k) + "px;");
    for (var j = 0; j < 64; j++) doc.getElementById("line" + j).setAttribute("style", "display:none;");
    for (var i = 0; i < Math.min(lines.length, 64); i++) {
      var l = lines[i], span = vw(l.label) + 6;
      var clip = l.max > 0 && (!l.centered || span - 6 > l.max);
      var w = l.centered ? (clip ? l.max + 6 : span) : clip ? l.max : 0;
      var left = Math.round((l.centered ? l.x - w / 2 : l.x) / k), top = Math.round((l.y - 1) / k), width = Math.round(w / k);
      var h = hex(l.color), el = doc.getElementById("line" + i);
      el.textContent = l.label;
      el.setAttribute("style", "display:block;left:" + left + "px;top:" + (clip ? top - 2 : top) + "px;"
        + (l.outline ? "color:transparent;text-stroke:" + (1 / k).toFixed(2) + "px " + h + ";-webkit-text-stroke:" + (1 / k).toFixed(2) + "px " + h + ";" : "color:" + h + ";")
        + FACES[l.face]
        + (l.size > 0 ? "font-weight:bold;font-size:" + Math.round(l.size / k) + "px;line-height:" + Math.round((l.size + 3) / k) + "px;"
          : l.face === LABEL ? "font-size:" + Math.round(7.4 / k) + "px;letter-spacing:" + (.5 / k).toFixed(1) + "px;" : "")
        + (w > 0 ? "width:" + width + "px;" : "") + (l.centered ? "text-align:center;" : "")
        + (clip ? "padding:2px 0;overflow:hidden;text-overflow:ellipsis;" : ""));
    }
  }
  function km(m) { return Math.round(m / 1000).toLocaleString("en-US") + " km"; }

  /* ── PlanetAtlas ── */
  var o, nodes, index, left, right, top, bottom, width, height;
  function rings(cx, cy, r, tilt, mark) {
    if (r < 1) return;
    var size = Math.min(1536, Math.max(256, Math.trunc(2 * (Math.trunc((left + 8) / 2) - 16) * S)));
    var c = document.createElement("canvas"); c.width = c.height = size; var p = c.getContext("2d"), s = size * .5;
    p.translate(s, s);
    for (var i = 0; i < nodes.length; i++) {
      if (nodes[i].d === 0) continue;
      var rad = s * ORBIT * (.21 + .79 * i / Math.max(1, nodes.length - 1));
      var gr = p.createLinearGradient(0, -rad, 0, rad);
      if (i === index) {
        gr.addColorStop(0, rgba(0x00fcea00)); gr.addColorStop(1, rgba(0x30fcea00)); p.lineWidth = 5; p.strokeStyle = gr;
        p.beginPath(); p.arc(0, 0, rad, 0, 2 * Math.PI); p.stroke();
        gr = p.createLinearGradient(0, -rad, 0, rad); gr.addColorStop(0, rgba(0x60fcea00)); gr.addColorStop(1, rgba(0xf0fcea00)); p.lineWidth = 1.65;
      } else { gr.addColorStop(0, rgba(0x38626262)); gr.addColorStop(1, rgba(0xa08a8a8a)); p.lineWidth = 1.1; }
      p.strokeStyle = gr; p.beginPath(); p.arc(0, 0, rad, 0, 2 * Math.PI); p.stroke();
    }
    p.lineWidth = 1.2;
    for (var q = 0; q < 180; q++) {
      var a = 2 * Math.PI * q / 180, r0 = s * (q % 15 === 0 ? .915 : q % 5 === 0 ? .94 : .955), r1 = s * .975;
      p.strokeStyle = rgba(q % 15 === 0 ? 0xd0b3b3b3 : q % 5 === 0 ? 0x9a8a8a8a : 0x66626262);
      p.beginPath(); p.moveTo(r0 * Math.cos(a), r0 * Math.sin(a)); p.lineTo(r1 * Math.cos(a), r1 * Math.sin(a)); p.stroke();
    }
    p.strokeStyle = rgba(0x70484848); p.beginPath(); p.arc(0, 0, s * .99, 0, 2 * Math.PI); p.stroke();
    p.lineWidth = 3;
    var at = -mark * 180 / Math.PI, seg = [[-16, 8, 0x5afcea00], [-8, 16, GOLD], [8, 8, 0x5afcea00]];
    for (var m = 0; m < 3; m++) { /* Arc2D(start, extent) is counter-clockwise on screen; canvas arcs run clockwise */
      var a0 = at + seg[m][0], a1 = a0 + seg[m][1]; p.strokeStyle = rgba(seg[m][2]);
      p.beginPath(); p.arc(0, 0, s * .99, -a1 * Math.PI / 180, -a0 * Math.PI / 180); p.stroke();
    }
    var w = Math.round(r / ORBIT), h = Math.round(w * tilt);
    g.drawImage(c, (cx - w) * S, (cy - h) * S, 2 * w * S, 2 * h * S);
  }
  function radar() {
    var t = o.t, n = nodes[index], lift = 1 - Math.pow(1 - unit(t / 400), 3);
    var cx = Math.trunc((left + 8) / 2), cy = Math.trunc((top + bottom) / 2) + 6;
    var r = Math.min(Math.trunc((cx - 16) * ORBIT), Math.trunc((bottom - top - 42) * 0.85));
    var tilt = 0.96 - 0.49 * lift; r = Math.trunc(r * (0.48 + lift * 0.52));
    text(o.spread ? "ORBIT   /   展开示意" : "ORBIT   /   轨道示意", 18, top + 2, SOFT, 0, LABEL);
    fill(18, cy, left - 10, cy + 1, 0xff282828); fill(cx, top + 16, cx + 1, bottom - 12, 0xff282828);
    var sx = cx, sy = cy, bx = [], by = [];
    add(n.frame.toUpperCase(), 14 - Math.round(24 * (1 - expo(o.pick / 600))), bottom - 70, 0xff282828, left - 30, LABEL, 44, true);
    rings(cx, cy, r, tilt, o.spread ? -1.2 + index * 2.4 : n.phase);
    for (var i = 0; i < nodes.length; i++) {
      var a = nodes[i], radius = a.d === 0 ? 0 : r * (0.21 + 0.79 * i / Math.max(1, nodes.length - 1));
      var th = (o.spread ? -1.2 + i * 2.4 : a.phase) + (1 - lift) * 0.7;
      var x = cx + Math.trunc(radius * Math.cos(th)), base = cy + Math.trunc(radius * tilt * Math.sin(th));
      var y = Math.max(top + 27, base - Math.trunc(lift * (i === index ? 20 : 7)));
      fill(x, y, x + 1, base + 1, i === index ? GOLD : GRAY); dot(x, base, 1, a.land ? MINT : GRAY);
      var size = a.star ? 6 : i === index ? 4 : 3;
      if (a.star) {
        dot(x, y, size + 5, 0x14000000 | (a.color & 0xffffff)); dot(x, y, size + 3, 0x26000000 | (a.color & 0xffffff));
        dot(x, y, size + 1, 0x50000000 | (a.color & 0xffffff)); dot(x, y, size, a.color); dot(x, y, size - 3, 0xfffff4dc);
      } else { dot(x, y, size + 2, 0x30000000 | (a.color & 0xffffff)); body(x, y, size, a.color, cx - x, cy - y); }
      if (i === index) { sx = x; sy = y; } bx[i] = x; by[i] = base;
    }
    var tag0 = Math.max(18, Math.min(sx + 12, left - 85));
    var span = nodes.length > 1 ? Math.trunc(r * .79 / (nodes.length - 1)) : 0, settle = t - 400;
    if (span >= 14 && settle >= 0 && (settle >= 100 || (Math.trunc(settle / 25) & 1) === 1))
      outer: for (i = 0; i < nodes.length; i++) {
        if (nodes[i].d === 0) continue;
        x = cx + Math.trunc(r * (0.21 + 0.79 * i / Math.max(1, nodes.length - 1)));
        for (var b = 0; b < nodes.length; b++) if (Math.abs(bx[b] - x - 7) < 10 && Math.abs(by[b] - cy - 7) < 10) continue outer;
        if (x + 14 > tag0 && x < tag0 + 74 && cy + 12 > sy - 19 && cy + 3 < sy + 7) continue;
        text(("0" + (i + 1)).slice(-2), x + 2, cy + 3, i === index ? SOFT : 0xff626262, 0, TECH);
      }
    var pick = out(o.pick / 200), d = 9 + Math.round(8 * (1 - pick));
    var tag = Math.max(18, Math.min(sx + 12, left - 85)), reach = tag + Math.ceil(72 * pick);
    fill(tag, sy - 19, reach, sy - 5, GOLD); fill(tag, sy - 5, reach, sy + 7, 0xe6141414);
    if (pick > .55) { text(n.name, tag + 5, sy - 16, INK, 62); text("R  " + km(n.radius), tag + 5, sy - 3, SOFT, 62, TECH); }
    var since = o.pick, lit = since < 200 || since >= 300 || (Math.trunc((since - 200) / 25) & 1) === 1;
    if (lit) for (var kk = -1; kk <= 1; kk += 2) for (var j = -1; j <= 1; j += 2) {
      fill(sx + kk * d, sy + j * d, sx + kk * d + 1, sy + j * (d - 4), GOLD); fill(sx + kk * d, sy + j * d, sx + kk * (d - 4), sy + j * d + 1, GOLD);
    }
    var reach2 = Math.ceil((d - 7) * out((since - 200) / 120));
    if (reach2 > 0) { fill(sx - d, sy, sx - d + reach2, sy + 1, 0xccfcea00); fill(sx + d + 1 - reach2, sy, sx + d + 1, sy + 1, 0xccfcea00); fill(sx, sy - d, sx + 1, sy - d + reach2, 0xccfcea00); }
    var ping = o.pick / 300;
    if (ping < 1) { var s2 = 10 + Math.round(16 * out(ping)); outline(sx - s2, sy - s2, sx + s2 + 1, sy + s2 + 1, ((Math.trunc(0xb0 * (1 - ping)) << 24) | (GOLD & 0xffffff)) >>> 0); }
    text(o.spread ? "SPACE   /   还原方位" : "SPACE   /   展开轨道", 18, bottom - 11, GRAY, 0, LABEL);
    var lx0 = left - 10 - vw("可再入") - vw("仅观测") - 22;
    fill(lx0, top + 5, lx0 + 3, top + 8, MINT); text("可再入", lx0 + 6, top + 2, SOFT);
    var lx1 = lx0 + vw("可再入") + 14; fill(lx1, top + 5, lx1 + 3, top + 8, GRAY); text("仅观测", lx1 + 6, top + 2, GRAY);
    text("目标索引    " + (index + 1) + " / " + nodes.length, left, top + 2, SOFT, 0, TECH);
    var count = Math.max(1, Math.trunc((bottom - top - 43) / 20)), first = 0;
    first = Math.max(0, Math.min(Math.max(first, index - count + 1), Math.min(index, nodes.length - count)));
    for (i = first; i < Math.min(nodes.length, first + count); i++) {
      a = nodes[i]; y = top + 16 + (i - first) * 20;
      var inn = expo((t - 80 - 40 * (i - first)) / 400); if (inn <= 0) continue;
      var sel = i === index, on = sel && pick > .5, x0 = right - Math.ceil((right - left) * inn), hov = i === o.hover;
      fill(x0, y, right, y + 18, hov && !sel ? LINE : 0xff1f1f1f);
      if (sel) {
        var front = Math.max(x0, left + Math.ceil((right - left) * pick));
        fill(Math.max(x0, left), y, front, y + 18, WHITE);
        if (pick < 1 && front > left + 3) fill(front - 3, y, front, y + 18, GOLD);
        if (inn >= 1) fill(left, y, left + 2, y + 18, GOLD);
      }
      if (inn < .55) continue;
      text(("0" + (i + 1)).slice(-2), left + 6, y + 5, on ? INK : GRAY, 0, TECH);
      dot(left + 27, y + 9, 2, a.color);
      text(a.name, left + 36, y + 5, on ? INK : WHITE, right - left - 81);
      if (a.land && !on) fill(right - 37, y + 8, right - 34, y + 11, MINT);
      text(a.land ? "再入" : "观测", right - 31, y + 5, on ? INK : a.land ? SOFT : GRAY);
    }
    if (nodes.length > count) {
      var y0 = top + 16, hh = count * 20 - 2; fill(right + 3, y0, right + 5, y0 + hh, LINE);
      var t0 = y0 + Math.trunc(hh * first / nodes.length), t1 = y0 + Math.trunc(hh * (first + count) / nodes.length);
      fill(right + 3, t0, right + 5, Math.max(t1, t0 + 4), SOFT);
    }
  }
  function launch(enabled, hot, reveal, t) {
    var x0 = left, y0 = bottom - 22, x1 = right, y1 = bottom, cut = 6, f = enabled ? (hot ? 0xfffff35c : GOLD) : RAISED;
    var edge = x0 + Math.ceil((x1 - x0) * reveal);
    for (var y = y0; y < y1; y++) { var end = Math.min(edge, x1 - Math.max(0, y - (y1 - cut))); if (end > x0) fill(x0, y, end, y + 1, f); }
    if (!enabled) { outline(x0, y0, x1, y1, LINE); return; }
    if (reveal < 1) return;
    var hatch = x1 - 44;
    for (y = y0 + 3; y < y1 - 3; y++) { end = x1 - 24; for (var s = hatch - (((y) % 6) + 6) % 6; s < end; s += 6) if (s + 2 > hatch) fill(Math.max(s, hatch), y, Math.min(s + 2, end), y + 1, 0xffd6c600); }
    var sheen = (o.hotSince === undefined ? 1000 : o.hotSince) / 320;
    if (hot && sheen < 1) {
      var front = x0 + Math.trunc((x1 - x0 + 30) * sheen * sheen * (3 - 2 * sheen));
      for (y = y0; y < y1; y++) { var b = front - Math.trunc((y - y0) / 2); end = x1 - Math.max(0, y - (y1 - cut)); if (b > x0 && b - 14 < end) fill(Math.max(x0, b - 14), y, Math.min(b, end), y + 1, 0x73ffffff); }
    }
    var cy = Math.trunc((y0 + y1) / 2), ax = x1 - 10 + (hot ? 3 : 0); fill(ax - 9, cy, ax, cy + 1, INK);
    for (var i = 1; i <= 3; i++) { fill(ax - 1 - i, cy - i, ax - i, cy - i + 1, INK); fill(ax - 1 - i, cy + i, ax - i, cy + i + 1, INK); }
  }
  function dial(cx, cy, w, color, since) {
    var size = Math.min(1536, Math.max(256, Math.trunc(2 * (Math.trunc((left + 8) / 2) - 16) * S)));
    var c = document.createElement("canvas"); c.width = c.height = size; var p = c.getContext("2d"), s = size * .5;
    p.translate(s, s); p.lineWidth = 1.2;
    for (var q = 0; q < 120; q++) {
      var a = 2 * Math.PI * q / 120, r0 = s * (q % 10 === 0 ? .89 : q % 5 === 0 ? .92 : .94), r1 = s * .97;
      p.strokeStyle = rgba(q % 10 === 0 ? 0xd0b3b3b3 : q % 5 === 0 ? 0x9a8a8a8a : 0x66626262);
      p.beginPath(); p.moveTo(r0 * Math.cos(a), r0 * Math.sin(a)); p.lineTo(r1 * Math.cos(a), r1 * Math.sin(a)); p.stroke();
    }
    p.strokeStyle = rgba(0x60626262); p.beginPath(); p.arc(0, 0, s * .86, 0, 2 * Math.PI); p.stroke();
    p.lineWidth = 3; p.strokeStyle = rgba(color); p.beginPath(); p.arc(0, 0, s * .99, -66 * Math.PI / 180, -18 * Math.PI / 180); p.stroke();
    var kq = out(since / 300);
    g.save(); g.globalAlpha = kq; g.translate(cx * S, cy * S); g.rotate(-45 * (1 - kq) * Math.PI / 180);
    g.drawImage(c, -w * S, -w * S, 2 * w * S, 2 * w * S); g.restore();
  }
  function details(n) {
    var cx = Math.trunc((left + 10) / 2), cy = Math.trunc((top + bottom) / 2), bezel = Math.max(24, Math.min(cx - 14, Math.trunc((bottom - top - 16) / 2))), r = Math.max(14, Math.trunc(bezel * .86) - 6);
    var since = o.since === undefined ? 900 : o.since;
    if (!o.portrait) text("暂无轨道影像", cx - 30, cy, GRAY);
    if (o.portrait) { var img = o.portrait; g.save(); g.beginPath(); g.arc(cx * S, cy * S, r * S, 0, 2 * Math.PI); g.clip(); var cr = o.portraitCrop || [0, 0, img.width, img.height]; g.drawImage(img, cr[0], cr[1], cr[2], cr[3], (cx - r) * S, (cy - r) * S, 2 * r * S, 2 * r * S); g.restore(); }
    var color = n.color, w = right - left;
    dial(cx, cy, bezel, color, since);
    text("FIG. " + (index + 1) + "   /   " + n.frame, 18, top, SOFT, left - 26, TECH);
    fill(left, top + 1, left + 3, top + 1 + Math.ceil(21 * out(since / 200)), color);
    var sweep = since / 320;
    if (sweep < 1) { var x0 = left + 6, sp = w - 6, front = x0 + Math.trunc(sp * expo(sweep / .55)), tail = x0 + Math.trunc(sp * expo((sweep - .45) / .55)); if (front > tail) fill(tail, top + 1, front, top + 22, GOLD); }
    if (sweep >= .72) add(n.name, left + 10, top + 1, WHITE, w - 13, BODY, 18);
    text("//   OBSERVATION", left, top + 33, GRAY, w, LABEL);
    var step = Math.max(13, Math.min(32, Math.trunc((bottom - top - 77) / 6)));
    var labels = ["类型", "半径", "再入高度", "环境", "资源", "探索"];
    var values = [n.star ? "恒星" : n.land ? "可再入天体" : "观测天体", km(n.radius), n.land ? "1,200 格" : "—", "未登记", "未登记", !n.land ? "仅观测" : "未到访"];
    for (var j = 0; j < labels.length; j++) {
      var y = top + 52 + j * step; if (y + 12 > bottom - 24) break;
      var kq = out((since - 60 - 40 * j) / 300); if (kq <= 0) break;
      fill(left, y, left + Math.ceil(w * kq), y + 1, LINE); fill(left, y, left + Math.ceil(6 * kq), y + 1, SOFT);
      if (kq < .5) continue;
      text(labels[j], left + 2, y + Math.max(2, Math.trunc((step - 9) / 2)), GRAY, 43);
      text(values[j], left + 46, y + Math.max(2, Math.trunc((step - 9) / 2)), WHITE, w - 47, TECH);
    }
    text(n.dim || n.frame, 18, bottom - 12, GRAY, left - 28, TECH);
  }
  function atlas() {
    var t = o.t; right = width - 16; left = right - Math.min(227, Math.trunc(width * 2 / 5)); top = height < 265 ? 35 : 43; bottom = height - 27;
    var n = nodes[index];
    fillGradient(0, 0, width, height, 0xff141414, 0xff09090a);
    if (n) fillGradient(0, 0, left, height, 0x23000000 | (n.color & 0xffffff), 0x00141414);
    for (var x = 16; x < left - 7; x += 35) fill(x, top, x + 1, bottom, 0x0affffff);
    for (var y = top; y < bottom; y += 35) fill(16, y, left - 7, y + 1, 0x0affffff);
    for (x = 16; x < left - 7; x += 35) for (y = top; y < bottom; y += 35) { fill(x - 2, y, x + 3, y + 1, 0x24ffffff); fill(x, y - 2, x + 1, y + 3, 0x24ffffff); }
    var sec = t * .001;
    for (var i = 1; i <= 89; i++) {
      x = 16 + Math.trunc((i * 1013.43 + sec * (1 + i % 5) * .55) % Math.max(1, left - 25)); y = top + Math.trunc(i * i * 17.31 % Math.max(1, bottom - top));
      fill(x, y, x + 1, y + 1, ((Math.trunc(72 + 44 * Math.sin(sec * .83 + i)) << 24) | 0xd5e3f9) >>> 0);
    }
    var plate = Math.ceil((right - left + 11) * expo(t / 400));
    fill(right + 5 - plate, top - 2, right + 5, bottom + 4, 0xeb141414); fill(right + 5 - plate, top - 2, right + 6 - plate, bottom + 4, LINE);
    fill(0, 0, width, 35, 0xff141414); fill(0, bottom + 8, width, height, 0xed141414); fill(16, bottom + 8, right, bottom + 9, 0xff282828);
    if (t >= 100 || (Math.trunc(t / 25) & 1) === 1) { fill(16, 14, 47, 30, GOLD); text(o.dossier ? "02" : "01", 24, 18, INK, 0, TECH); }
    text(o.dossier ? "星球资料  /  ARCHIVE" : "行星导航  /  ATLAS", 56, 18, WHITE, 0, LABEL);
    var marks = [0xfffe1aab,0xff3bffb7,0xfffefb3c];
    for (i = 0; i < 3; i++) fill(right - 68 + i * 4, 18, right - 66 + i * 4, 26, marks[i]);
    outline(right - 52, 14, right, 30, LINE); text(o.dossier ? "< 返回" : "关闭  X", right - 42, 18, SOFT);
    var rule = 16 + Math.trunc((right - 16) * out(t / 400)); fill(16, 35, rule, 36, LINE); fill(16, 35, Math.min(rule, 47), 36, GOLD);
    if (!n) { text("星系数据尚未同步，同步后自动显示", 20, top, WHITE, width - 40); return; }
    if (o.dossier) details(n); else radar();
    var enabled = !o.dossier || n.land, reveal = expo((t - 120) / 400);
    launch(enabled, !!o.hot, reveal, t);
    if (reveal > .55) add(!o.dossier ? "ENTER   /   星球资料" : enabled ? "设置信标   /   输入 X Z" : "不可再入", left + 9, bottom - 17, enabled ? INK : GRAY, right - left - 58, BODY, 10);
    text(o.dossier ? "↑ ↓ / 滚轮  切换天体     ESC  返回星图     N  退出" : "↑ ↓ / 滚轮  切换天体     点击  选择     N / ESC  退出", 16, height - 17, GRAY, width - 100);
    text("BODIES  " + ("0" + nodes.length).slice(-2), right - 58, height - 17, SOFT, 58, TECH);
  }

  /* ── HUD: PlanetNames.draw (aim card, tags) and EntryBeacon's diamond ── */
  function hud() {
    var cardAge = o.card === undefined ? 400 : o.card;
    var title = "铜绿星   /   可再入", dist = "距中心  1,204 km", l = Math.trunc(width / 2) + 16, tp = Math.trunc(height / 2) - 32;
    var size = Math.min(width - l - 4, Math.max(vw(title), vw(dist)) + 14);
    var kq = cardAge / 160, u = 1 - Math.min(1, Math.max(0, kq)), reach = l + 2 + Math.ceil((size - 2) * (1 - u * u * u * u));
    fill(l, tp, reach, tp + 27, 0xd7141414); fill(l, tp, l + 2, tp + 27, 0xfffcea00);
    if (kq >= .6) { text(title, l + 6, tp + 4, 0xfffcea00, size - 10); text(dist, l + 6, tp + 15, 0xffb3b3b3, size - 10); }
    var tags = o.tags || [["朱砂星", 150, 70, 0xfffc6c00], ["月球", 470, 250, 0xffb3b3b3], ["暮林星", 90, 220, 0xff904ef0]];
    for (var i = 0; i < tags.length; i++) {
      var x = tags[i][1], y = tags[i][2], cap = Math.min(112, Math.trunc(width / 3)), pad = Math.trunc((Math.min(vw(tags[i][0]), cap) + 1) / 2) + 5, cy = y < 30 ? y + 20 : y - 20;
      fill(x - pad, cy - 7, x + pad, cy + 6, 0xd7141414); fill(x - pad, cy - 7, x - pad + 2, cy + 6, tags[i][3]);
      center(tags[i][0], x, cy - 4, 0xfffafafa, cap);
      var stem = cy < y ? cy + 6 : y + 5; fill(x, stem, x + 1, stem + 9, 0x8cfafafa);
    }
    var bxp = o.beacon ? o.beacon[0] : 250, byp = o.beacon ? o.beacon[1] : 230, t = o.sighted === undefined ? 600 : o.sighted, uu = 1 - Math.min(1, t / 220);
    var outer = 5 + Math.round(7 * uu * uu * uu), inner = outer - 1, below = byp < 31, top2 = below ? byp + 5 : byp - 18, lead = Math.ceil(14 * Math.min(1, Math.max(0, (t - 120) / 160)));
    if (lead > 0) { fill(bxp - 1, below ? top2 : top2 + 14 - lead, bxp + 2, below ? top2 + lead : top2 + 14, 0xc0141414); fill(bxp, below ? top2 : top2 + 14 - lead, bxp + 1, below ? top2 + lead : top2 + 14, 0xfffcea00); }
    for (i = -outer; i <= outer; i++) { var a = outer - Math.abs(i); fill(bxp - a - 1, byp + i, bxp + a + 2, byp + i + 1, 0xd0141414); }
    for (i = -inner; i <= inner; i++) { a = inner - Math.abs(i); fill(bxp - a - 1, byp + i, bxp - a + 1, byp + i + 1, 0xfffcea00); fill(bxp + a, byp + i, bxp + a + 2, byp + i + 1, 0xfffcea00); }
    if (t >= 280) {
      var label = "水平偏差 1,238 格", pd = Math.trunc((Math.min(vw(label), width - 12) + 1) / 2) + 4, cx = Math.max(pd, Math.min(bxp, width - pd)), ty = below ? byp + 18 : byp - 30;
      fill(cx - pd, ty, cx + pd, ty + 13, 0xe6141414); fill(cx - pd, ty, cx - pd + 2, ty + 13, 0xfffcea00); center(label, cx, ty + 3, 0xfffafafa, width - 12);
    }
  }

  function draw(d, opts) {
    doc = d; o = opts || {}; lines = [];
    var gui = o.gui || 3; S = gui; W = 1920; H = 1080; width = W / gui; height = H / gui; k = 1 / gui;
    nodes = NODES.slice(0, o.count === undefined ? NODES.length : o.count); index = o.index === undefined ? 4 : o.index;
    /* ?t= on the preview page sets the time since the atlas opened (and since the pick, which happens on open). */
    var q = /[?&]t=(\d+)/.exec(window.parent.location.search);
    if (o.t === undefined) o.t = q ? +q[1] : 1200; if (o.pick === undefined) o.pick = q ? +q[1] : 900;
    if (o.since === undefined && q) o.since = +q[1];
    var cv = doc.getElementById("mock");
    if (!cv) { cv = doc.createElement("canvas"); cv.id = "mock"; doc.body.insertBefore(cv, doc.body.firstChild); }
    cv.width = W; cv.height = H; cv.setAttribute("style", "position:fixed;left:0;top:0;width:" + W + "px;height:" + H + "px;z-index:-1;");
    g = cv.getContext("2d"); g.imageSmoothingEnabled = true; g.clearRect(0, 0, W, H);
    if (o.scene === "hud") hud(); else atlas();
    paint();
  }
  window.AtlasMock = {
    draw: draw,
    /* Loads the portrait first when the fixture names one. */
    load: function (d, opts) {
      if (!opts.portraitSrc) { draw(d, opts); return; }
      var img = new Image(); img.onload = function () { opts.portrait = img; draw(d, opts); }; img.src = opts.portraitSrc;
    }
  };
})();
