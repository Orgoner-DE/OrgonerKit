// SPDX-License-Identifier: AGPL-3.0-only
// 3D-Ansicht: Druckplatte, Modelle, Werkzeuge und die Schichtvorschau. Zeichnet nur, wenn sich etwas aendert.
import * as THREE from 'three';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import { MeshBVH, acceleratedRaycast } from 'three-mesh-bvh';
import { isPhone } from './core.js';
THREE.Mesh.prototype.raycast = acceleratedRaycast;
const V = (x = 0, y = 0, z = 0) => new THREE.Vector3(x, y, z);

/** Punkte um die eigene Mitte legen (x/y Mitte, z unten), damit Drehen und Skalieren am Ort bleiben. */
export function centre(p) {
  const lo = [Infinity, Infinity, Infinity], hi = [-Infinity, -Infinity, -Infinity];
  for (let i = 0; i < p.length; i += 3) for (let c = 0; c < 3; c++) { const v = p[i + c]; if (v < lo[c]) lo[c] = v; if (v > hi[c]) hi[c] = v; }
  const m = lo.map((v, c) => (v + hi[c]) / 2); for (let i = 0; i < p.length; i += 3) { p[i] -= m[0]; p[i + 1] -= m[1]; p[i + 2] -= m[2]; }
  return m;
}
export class View {
  constructor(canvas, cb) {
    this.cb = cb; this.canvas = canvas; this.items = new Map(); this.selected = null; this.mode = 'edit'; this.bed = [180, 180, 180]; this.pickFace = false;
    this.r = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: false, powerPreference: 'high-performance', preserveDrawingBuffer: false });
    this.r.setPixelRatio(Math.min(devicePixelRatio, isPhone() ? 2 : 2)); this.r.setClearColor(0x0b0d14);
    this.scene = new THREE.Scene(); this.cam = new THREE.PerspectiveCamera(38, 1, 1, 4000); this.cam.up.set(0, 0, 1);
    this.ctl = new OrbitControls(this.cam, canvas); Object.assign(this.ctl, { enableDamping: false, maxPolarAngle: Math.PI * 0.495, minDistance: 15, maxDistance: 1800, zoomToCursor: true, screenSpacePanning: false });
    this.ctl.addEventListener('change', () => this.draw());
    this.scene.add(new THREE.HemisphereLight(0xeaf2ff, 0x30344a, 1.55)); const sun = new THREE.DirectionalLight(0xffffff, 1.9); sun.position.set(-0.5, -0.9, 1.4); this.scene.add(sun); const fill = new THREE.DirectionalLight(0x9fc4ff, 0.55); fill.position.set(1, 0.6, 0.35); this.scene.add(fill);
    this.plate = new THREE.Group(); this.objs = new THREE.Group(); this.paths = new THREE.Group(); this.sel = new THREE.LineSegments(new THREE.BufferGeometry(), new THREE.LineBasicMaterial({ color: 0xff2e97 })); this.sel.visible = false; this.sel.frustumCulled = false;
    this.scene.add(this.plate, this.objs, this.paths, this.sel);
    this.ray = new THREE.Raycaster(); this.ray.firstHitOnly = true; this.#events(); new ResizeObserver(() => this.resize()).observe(canvas.parentElement); this.resize();
    canvas.addEventListener('webglcontextlost', (e) => e.preventDefault()); canvas.addEventListener('webglcontextrestored', () => this.draw());
  }
  resize() { const { clientWidth: w, clientHeight: hh } = this.canvas.parentElement; if (!w || !hh) return; this.r.setSize(w, hh, false); this.cam.aspect = w / hh; this.cam.updateProjectionMatrix(); this.draw(); }
  draw() { if (this.queued) return; this.queued = true; requestAnimationFrame(() => { this.queued = false; this.r.render(this.scene, this.cam); }); }
  // ---- Platte
  setBed(w, d, hgt, exclude = []) {
    this.bed = [w, d, hgt]; for (const c of [...this.plate.children]) { c.geometry?.dispose(); this.plate.remove(c); }
    const slab = new THREE.Mesh(new THREE.PlaneGeometry(w, d), new THREE.MeshBasicMaterial({ color: 0x141926, polygonOffset: true, polygonOffsetFactor: 2, polygonOffsetUnits: 2 })); slab.position.set(w / 2, d / 2, -0.05); this.plate.add(slab);
    const line = (pts, color, opacity = 1) => { const g = new THREE.BufferGeometry().setAttribute('position', new THREE.Float32BufferAttribute(pts, 3)); this.plate.add(new THREE.LineSegments(g, new THREE.LineBasicMaterial({ color, transparent: opacity < 1, opacity }))); };
    const fine = [], bold = []; for (let i = 0; i <= Math.floor(w / 10); i++) (i % 5 ? fine : bold).push(i * 10, 0, 0, i * 10, d, 0); for (let i = 0; i <= Math.floor(d / 10); i++) (i % 5 ? fine : bold).push(0, i * 10, 0, w, i * 10, 0);
    line(fine, 0x19e3ff, 0.1); line(bold, 0x19e3ff, 0.24); line([0, 0, 0, w, 0, 0, w, 0, 0, w, d, 0, w, d, 0, 0, d, 0, 0, d, 0, 0, 0, 0], 0x19e3ff, 0.75);
    // Bauraumgrenze: nur sichtbar, wenn ein Modell hinausragt
    const cage = [], cs = [[0, 0], [w, 0], [w, d], [0, d]]; cs.forEach(([x, y], i) => { const [u, v] = cs[(i + 1) % 4]; cage.push(x, y, 0, x, y, hgt, x, y, hgt, u, v, hgt); }); line(cage, 0xff5a5a, 0.8); this.cage = this.plate.children.at(-1); this.cage.visible = false;
    for (const poly of exclude) { const s = new THREE.Shape(poly.map((p) => new THREE.Vector2(p[0], p[1]))); const m = new THREE.Mesh(new THREE.ShapeGeometry(s), new THREE.MeshBasicMaterial({ color: 0xff4d4d, transparent: true, opacity: 0.25, depthWrite: false })); m.position.z = 0.02; this.plate.add(m); }
    const c = document.createElement('canvas'); c.width = 512; c.height = 64; const g = c.getContext('2d'); g.font = '600 40px "Chakra Petch", sans-serif'; g.fillStyle = 'rgba(140,220,240,.8)'; g.textAlign = 'center'; g.fillText('VORNE', 256, 46);
    const tex = new THREE.CanvasTexture(c); const lab = new THREE.Mesh(new THREE.PlaneGeometry(w * 0.5, w * 0.0625), new THREE.MeshBasicMaterial({ map: tex, transparent: true, depthWrite: false })); lab.position.set(w / 2, -w * 0.045, 0); this.plate.add(lab); this.home();
  }
  setLimit(on) { if (this.cage && this.cage.visible !== on) { this.cage.visible = on; this.draw(); } }
  /** Kamera so stellen, dass die ganze Platte (und etwas Hoehe) ins Bild passt. */
  home() {
    const [w, d] = this.bed, tall = this.cam.aspect < 1, dir = V(tall ? -0.16 : -0.32, -0.78, tall ? 0.78 : 0.62).normalize(), t = V(w / 2, d / 2, tall ? 0 : 14), pts = [[0, 0, 0], [w, 0, 0], [w, d, 0], [0, d, 0], [w / 2, -w * 0.08, 0], [w * 0.2, d, w * 0.25], [w * 0.8, d, w * 0.25]].map((p) => V(...p)); let s = Math.max(w, d) * 0.8;
    for (let i = 0; i < 60; i++) { this.cam.position.copy(t).addScaledVector(dir, s); this.cam.lookAt(t); this.cam.updateMatrixWorld(); if (pts.every((p) => { const q = p.clone().project(this.cam); return Math.abs(q.x) < 0.93 && Math.abs(q.y) < 0.88 && q.z < 1; })) break; s *= 1.05; }
    this.ctl.target.copy(t); this.ctl.update(); this.draw();
  }
  // ---- Modelle
  sync(objects, colors) {
    const seen = new Set();
    for (const o of objects) {
      seen.add(o.id); let m = this.items.get(o.id);
      if (!m || m.userData.src !== o.positions) {
        if (m) { this.objs.remove(m); m.geometry.dispose(); }
        const g = new THREE.BufferGeometry().setAttribute('position', new THREE.BufferAttribute(o.positions, 3)); g.computeVertexNormals(); g.computeBoundingBox(); 
        // indirect: die Reihenfolge der Dreiecke bleibt erhalten, damit exakt das geladene Modell gesliced wird
        g.boundsTree = new MeshBVH(g, { indirect: true });
        m = new THREE.Mesh(g, new THREE.MeshStandardMaterial({ roughness: 0.62, metalness: 0.04, side: THREE.DoubleSide })); m.userData = { id: o.id, src: o.positions }; this.items.set(o.id, m); this.objs.add(m);
      }
      m.position.fromArray(o.pos); m.quaternion.fromArray(o.quat); m.scale.fromArray(o.scale); m.material.color.set(colors[o.filament] ?? '#cccccc'); m.material.emissive.set(o.bad ? 0x7a1020 : 0); m.updateMatrixWorld();
    }
    for (const [id, m] of this.items) if (!seen.has(id)) { this.objs.remove(m); m.geometry.dispose(); m.material.dispose(); this.items.delete(id); }
    this.select(this.selected); this.draw();
  }
  select(id) {
    this.selected = this.items.has(id) ? id : null; const m = this.items.get(this.selected); this.sel.visible = !!m && this.mode === 'edit';
    if (m) { const b = this.box(m.userData.id), a = b.min, c = b.max, L = [c.x - a.x, c.y - a.y, c.z - a.z].map((v) => Math.min(v * 0.25, 12)), p = []; for (const x of [0, 1]) for (const y of [0, 1]) for (const z of [0, 1]) { const q = [x ? c.x : a.x, y ? c.y : a.y, z ? c.z : a.z]; for (let k = 0; k < 3; k++) { const r = q.slice(); r[k] += ([x, y, z][k] ? -1 : 1) * L[k]; p.push(...q, ...r); } } this.sel.geometry.dispose(); this.sel.geometry = new THREE.BufferGeometry().setAttribute('position', new THREE.Float32BufferAttribute(p, 3)); }
    this.draw();
  }
  box(id) { const m = this.items.get(id); return new THREE.Box3().setFromObject(m, true); }
  /** Unterste Stelle nach Drehen/Skalieren auf die Platte setzen; liefert die Hoehe z. */
  static drop(o) {
    const M = new THREE.Matrix4().compose(V(), new THREE.Quaternion().fromArray(o.quat), V(...o.scale)).elements, p = o.positions; let lo = Infinity;
    for (let i = 0; i < p.length; i += 3) { const z = M[2] * p[i] + M[6] * p[i + 1] + M[10] * p[i + 2]; if (z < lo) lo = z; } return -lo;
  }
  static extent(o) {
    const M = View.matrix(o), p = o.positions, lo = [Infinity, Infinity, Infinity], hi = [-Infinity, -Infinity, -Infinity];
    for (let i = 0; i < p.length; i += 3) for (let c = 0; c < 3; c++) { const v = M[c] * p[i] + M[c + 4] * p[i + 1] + M[c + 8] * p[i + 2] + M[c + 12]; if (v < lo[c]) lo[c] = v; if (v > hi[c]) hi[c] = v; } return { lo, hi };
  }
  static matrix(o) { return new THREE.Matrix4().compose(V(...o.pos), new THREE.Quaternion().fromArray(o.quat), V(...o.scale)).elements; }
  static world(o) {
    const M = View.matrix(o), p = o.positions, out = new Float32Array(p.length), flip = o.scale[0] * o.scale[1] * o.scale[2] < 0;
    for (let i = 0; i < p.length; i += 9) for (let v = 0; v < 3; v++) { const s = i + (flip ? [0, 2, 1][v] : v) * 3, d = i + v * 3; for (let c = 0; c < 3; c++) out[d + c] = M[c] * p[s] + M[c + 4] * p[s + 1] + M[c + 8] * p[s + 2] + M[c + 12]; out[d + 2] = Math.max(0, out[d + 2]); } return out;
  }
  static turn(o, axis, deg) { const q = new THREE.Quaternion().setFromAxisAngle(V(axis === 'x', axis === 'y', axis === 'z'), (deg * Math.PI) / 180); return q.multiply(new THREE.Quaternion().fromArray(o.quat)).normalize().toArray(); }
  static lay(o, n) { const q = new THREE.Quaternion().setFromUnitVectors(V(...n).normalize(), V(0, 0, -1)); return q.multiply(new THREE.Quaternion().fromArray(o.quat)).normalize().toArray(); }
  /** Beste Lage: viel Auflage, wenig Ueberhang, niedrig. */
  static orient(o) {
    const M = new THREE.Matrix4().compose(V(), new THREE.Quaternion().fromArray(o.quat), V(...o.scale)).elements, p = o.positions, n = p.length / 9, step = Math.max(1, Math.floor(n / 60000)), N = [], A = [], pts = [], bins = new Map(), T = (i) => [0, 1, 2].map((c) => M[c] * p[i] + M[c + 4] * p[i + 1] + M[c + 8] * p[i + 2]);
    for (let t = 0; t < n; t += step) { const a = T(t * 9), b = T(t * 9 + 3), c = T(t * 9 + 6), u = [b[0] - a[0], b[1] - a[1], b[2] - a[2]], v = [c[0] - a[0], c[1] - a[1], c[2] - a[2]], x = [u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]], l = Math.hypot(...x); if (l < 1e-9) continue; const nn = x.map((q) => q / l); N.push(nn); A.push(l / 2); pts.push(a, b, c); const key = nn.map((q) => Math.round(q * 12)).join(); const e = bins.get(key) ?? { n: [0, 0, 0], a: 0 }; e.a += l / 2; for (let k = 0; k < 3; k++) e.n[k] += nn[k] * l; bins.set(key, e); }
    const cand = [...bins.values()].sort((a, b) => b.a - a.a).slice(0, 24).map((e) => { const l = Math.hypot(...e.n) || 1; return e.n.map((q) => q / l); }); cand.push([0, 0, -1], [0, 0, 1], [1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0]); let best = null;
    for (const d of cand) { let low = -Infinity, top = Infinity; for (const q of pts) { const s = q[0] * d[0] + q[1] * d[1] + q[2] * d[2]; if (s > low) low = s; if (s < top) top = s; } let base = 0, over = 0; for (let i = 0; i < N.length; i++) { const c = N[i][0] * d[0] + N[i][1] * d[1] + N[i][2] * d[2]; if (c < 0.7) continue; const s = pts[i * 3][0] * d[0] + pts[i * 3][1] * d[1] + pts[i * 3][2] * d[2]; if (c > 0.995 && low - s < 0.15) base += A[i]; else over += A[i] * (c - 0.6); } const hgt = low - top, score = over * 2.2 - base * 1.1 + hgt * hgt * 0.12 + (base * step < 25 ? 1e5 : 0); if (!best || score < best.score - 1e-6) best = { score, d }; }
    return View.lay(o, best.d);
  }
  // ---- Zeigen und Ziehen
  #hit(e) { const r = this.canvas.getBoundingClientRect(); this.ray.setFromCamera(new THREE.Vector2(((e.clientX - r.left) / r.width) * 2 - 1, -((e.clientY - r.top) / r.height) * 2 + 1), this.cam); return this.ray.intersectObjects([...this.objs.children, ...(this.tower ? [this.tower] : [])], false)[0]; }
  #ground(e) { this.#hit(e); const p = V(); return this.ray.ray.intersectPlane(new THREE.Plane(V(0, 0, 1), -(this.dragZ ?? 0)), p) ? p : null; }
  #events() {
    let down = null, drag = null; const c = this.canvas; const fingers = new Set();
    c.addEventListener('pointerdown', (e) => {
      fingers.add(e.pointerId); if (fingers.size > 1) { if (drag) { this.ctl.enabled = true; drag = null; } down = null; return; }
      if (e.button || this.mode !== 'edit') return; const hit = this.#hit(e); down = { x: e.clientX, y: e.clientY, hit };
      if (hit && !this.pickFace && (hit.object === this.tower || hit.object.userData.id === this.selected)) { this.dragZ = hit.point.z; const g = this.#ground(e); if (g) { drag = { id: hit.object === this.tower ? 'tower' : this.selected, g, from: hit.object.position.clone(), moved: false }; this.ctl.enabled = false; c.setPointerCapture(e.pointerId); } }
    }, true);
    c.addEventListener('pointermove', (e) => { if (!drag) return; const g = this.#ground(e); if (!g) return; if (!drag.moved && Math.hypot(e.clientX - down.x, e.clientY - down.y) < 5) return; if (!drag.moved) { drag.moved = true; if (drag.id !== 'tower') this.cb.dragStart(); } this.cb.drag(drag.id, drag.from.x + g.x - drag.g.x, drag.from.y + g.y - drag.g.y); });
    const up = (e) => { fingers.delete(e.pointerId); if (drag) { this.ctl.enabled = true; if (drag.moved) { this.cb.dragEnd(drag.id); drag = null; down = null; return; } drag = null; } if (!down || e.type === 'pointercancel') { down = null; return; } if (Math.hypot(e.clientX - down.x, e.clientY - down.y) < 7) { const hit = down.hit; if (this.pickFace && hit?.face && hit.object !== this.tower) { const n = hit.face.normal.clone().transformDirection(hit.object.matrixWorld); if (hit.object.matrixWorld.determinant() < 0) n.negate(); this.cb.face(hit.object.userData.id, n.toArray()); } else if (hit?.object !== this.tower) this.cb.pick(hit?.object.userData.id ?? null); } down = null; };
    c.addEventListener('pointerup', up); c.addEventListener('pointercancel', up);
  }
  setTower(t) {
    if (this.tower) { this.scene.remove(this.tower); this.tower.geometry.dispose(); this.tower = null; }
    if (t && this.mode === 'edit') { this.tower = new THREE.Mesh(new THREE.BoxGeometry(t.w, t.d, t.h), new THREE.MeshStandardMaterial({ color: 0x19e3ff, transparent: true, opacity: 0.35, depthWrite: false })); this.tower.position.set(t.x + t.w / 2, t.y + t.d / 2, t.h / 2); this.tower.updateMatrixWorld(); this.scene.add(this.tower); } this.draw();
  }
  // ---- Vorschau
  setMode(m) { this.mode = m; this.objs.visible = m === 'edit'; this.paths.visible = m === 'preview'; this.sel.visible = m === 'edit' && !!this.selected; if (this.tower) this.tower.visible = m === 'edit'; this.draw(); }
  clearPaths() { for (const c of [...this.paths.children]) { c.geometry.dispose(); c.material.dispose?.(); this.paths.remove(c); } this.tp = null; this.draw(); }
  setPaths(tp) {
    this.clearPaths(); this.tp = tp; const CH = 1 << 16, phone = isPhone();
    // Querschnitt einer Bahn: Raute, oben rund beleuchtet
    const prof = phone ? [[-1, -0.5], [0, 0], [1, -0.5]] : [[-1, -0.5], [0, 0], [1, -0.5], [0, -1]], P = [], I = []; for (const s of [0, 1]) for (const [a, b] of prof) P.push(s, a, b); const k = prof.length, faces = phone ? k - 1 : k; for (let i = 0; i < faces; i++) { const a = i, b = (i + 1) % k; I.push(a, a + k, b, b, a + k, b + k); }
    this.mat = new THREE.ShaderMaterial({ uniforms: { uFirst: { value: 0 }, uTop: { value: 0 }, uDim: { value: 1 }, uBase: { value: 0 } }, side: THREE.DoubleSide,
      vertexShader: 'in vec3 a; in vec3 b; in vec2 wh; in vec3 col; uniform float uFirst; uniform float uTop; uniform float uDim; out vec3 vC; out vec3 vN; void main(){ float id=float(gl_InstanceID); if(id<uFirst||col.r+col.g+col.b<0.004){ gl_Position=vec4(2.,2.,2.,1.); return; } vec3 d=b-a; float l=length(d.xy); vec3 t=l>1e-5?vec3(d.xy/l,0.):vec3(1.,0.,0.); vec3 s=vec3(t.y,-t.x,0.); float w=wh.x*2.55, h=wh.y*2.55; vec3 p=mix(a,b,position.x)+t*(position.x*2.-1.)*w*.32+s*position.y*w*.5; p.z+=position.z*h; vN=position.z>-.25?vec3(0.,0.,1.):(position.z<-.75?vec3(0.,0.,-1.):s*position.y); vC=id<uTop?mix(vec3(dot(col,vec3(.3,.5,.2)))*.55,col,.35)*uDim:col; gl_Position=projectionMatrix*viewMatrix*vec4(p,1.); }',
      fragmentShader: 'in vec3 vC; in vec3 vN; out vec4 o; void main(){ vec3 n=normalize(vN); float k=.5+.42*max(dot(n,normalize(vec3(-.45,-.75,1.1))),0.)+.16*max(dot(n,normalize(vec3(.9,.5,.3))),0.); o=vec4(pow(vC*k,vec3(.92)),1.); }', glslVersion: THREE.GLSL3 });
    this.colors = new Uint8Array(tp.count * 3); const wh = new Uint8Array(tp.count * 2); for (let i = 0; i < tp.count; i++) { wh[i * 2] = tp.width[i]; wh[i * 2 + 1] = tp.height[i]; }
    for (let s = 0; s < tp.count; s += CH) {
      const n = Math.min(CH, tp.count - s), g = new THREE.InstancedBufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(P, 3)); g.setIndex(I);
      const ib = new THREE.InstancedInterleavedBuffer(tp.positions.subarray(s * 6, (s + n) * 6), 6, 1); g.setAttribute('a', new THREE.InterleavedBufferAttribute(ib, 3, 0)); g.setAttribute('b', new THREE.InterleavedBufferAttribute(ib, 3, 3));
      g.setAttribute('wh', new THREE.InstancedBufferAttribute(wh.subarray(s * 2, (s + n) * 2), 2, true)); g.setAttribute('col', new THREE.InstancedBufferAttribute(this.colors.subarray(s * 3, (s + n) * 3), 3, true)); g.instanceCount = n;
      const m = new THREE.Mesh(g, this.mat.clone()); m.frustumCulled = false; m.raycast = () => {}; m.userData = { s, n }; this.paths.add(m);
    }
    const tg = new THREE.BufferGeometry().setAttribute('position', new THREE.BufferAttribute(tp.travels, 3)); this.trav = new THREE.LineSegments(tg, new THREE.LineBasicMaterial({ color: 0x5b7cff, transparent: true, opacity: 0.55 })); this.trav.visible = false; this.trav.frustumCulled = false; this.trav.raycast = () => {}; this.paths.add(this.trav);
    this.head = new THREE.Mesh(new THREE.ConeGeometry(2.2, 6, 20).rotateX(-Math.PI / 2).translate(0, 0, 3), new THREE.MeshStandardMaterial({ color: 0xffd23e, emissive: 0x553c00 })); this.head.raycast = () => {}; this.paths.add(this.head);
  }
  recolor(fn) { for (let i = 0; i < this.tp.count; i++) { const c = fn(i); this.colors[i * 3] = c >> 16; this.colors[i * 3 + 1] = (c >> 8) & 255; this.colors[i * 3 + 2] = c & 255; } for (const m of this.paths.children) if (m.userData.n) m.geometry.attributes.col.needsUpdate = true; this.draw(); }
  /** Schichten lo..hi zeigen; in der obersten Schicht nur den Anteil `part` (0..1). */
  range(lo, hi, part, travel) {
    const tp = this.tp; if (!tp) return; const s0 = tp.layerStart[lo], sT = tp.layerStart[hi], s1 = sT + Math.round((tp.layerStart[hi + 1] - sT) * part);
    for (const m of this.paths.children) { if (!m.userData.n) continue; const { s, n } = m.userData, e = Math.min(n, s1 - s); m.visible = e > 0 && s + n > s0; m.geometry.instanceCount = Math.max(0, e); m.material.uniforms.uFirst.value = s0 - s; m.material.uniforms.uTop.value = hi < tp.layerZ.length - 1 || part < 1 ? sT - s : -1; m.material.uniforms.uDim.value = 0.75; }
    this.trav.visible = travel; if (travel) { const a = tp.travStart[hi]; this.trav.geometry.setDrawRange(a * 2, Math.round((tp.travStart[hi + 1] - a) * part) * 2); }
    const li = s1 - 1; this.head.visible = part < 1 && li >= 0; if (this.head.visible) this.head.position.fromArray(tp.positions, li * 6 + 3); this.draw(); return li;
  }
  // ---- Bilder fuer die Druckdatei
  shot(size, kind, objects, colors) {
    const rt = new THREE.WebGLRenderTarget(size, size, { samples: kind === 'pick' ? 0 : 4 }), sc = new THREE.Scene(), box = new THREE.Box3(); rt.texture.colorSpace = THREE.SRGBColorSpace;
    if (kind === 'pick') sc.background = null; else { sc.add(new THREE.HemisphereLight(0xffffff, 0x556, kind === 'flat' ? 3 : 1.7)); if (kind !== 'flat') { const l = new THREE.DirectionalLight(0xffffff, 2); l.position.set(-1, -1.4, 2); sc.add(l); } }
    const pick = (id) => new THREE.Color().setRGB((id & 255) / 255, ((id >> 8) & 255) / 255, ((id >> 16) & 255) / 255, THREE.LinearSRGBColorSpace);
    objects.forEach((o) => { const src = this.items.get(o.id), m = new THREE.Mesh(src.geometry, kind === 'pick' ? new THREE.MeshBasicMaterial({ color: pick(o.labelId || 1), side: THREE.DoubleSide, toneMapped: false }) : new THREE.MeshStandardMaterial({ color: colors[o.filament], roughness: 0.6, side: THREE.DoubleSide })); m.position.copy(src.position); m.quaternion.copy(src.quaternion); m.scale.copy(src.scale); sc.add(m); box.union(this.box(o.id)); });
    const c = box.getCenter(V()), s = box.getSize(V()); let cam;
    if (kind === 'top' || kind === 'pick') { const [w, d] = this.bed; cam = new THREE.OrthographicCamera(-w / 2, w / 2, d / 2, -d / 2, 1, 2000); cam.position.set(w / 2, d / 2, 1000); cam.lookAt(w / 2, d / 2, 0); }
    else { const r = s.length() / 2; cam = new THREE.PerspectiveCamera(30, 1, 1, 6000); const dir = V(-0.45, -0.8, 0.62).normalize(); cam.up.set(0, 0, 1); cam.position.copy(c).addScaledVector(dir, (r / Math.sin((15 * Math.PI) / 180)) * 1.02); cam.lookAt(c); }
    if (kind === 'pick') rt.texture.colorSpace = THREE.LinearSRGBColorSpace;
    const col = this.r.getClearColor(new THREE.Color()), al = this.r.getClearAlpha(); this.r.setClearColor(0, 0); this.r.setRenderTarget(rt); this.r.clear(); this.r.render(sc, cam); const px = new Uint8Array(size * size * 4); this.r.readRenderTargetPixels(rt, 0, 0, size, size, px); this.r.setRenderTarget(null); this.r.setClearColor(col, al); rt.dispose(); this.draw();
    const cv = document.createElement('canvas'); cv.width = cv.height = size; const im = new ImageData(size, size); for (let y = 0; y < size; y++) im.data.set(px.subarray((size - 1 - y) * size * 4, (size - y) * size * 4), y * size * 4); cv.getContext('2d').putImageData(im, 0, 0); return cv;
  }
}
