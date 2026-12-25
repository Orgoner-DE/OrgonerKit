'use strict';
// Bildfilter auf der Grafikkarte (WebGL2). Das Originalbild bleibt unberuehrt: Waechter, Aufnahme und TV nutzen es weiter.
class FX {
  static DEF = { on: false, bri: 0, con: 0, gam: 0, sat: 0, sha: 0, loc: 0, den: 0, auto: false, pal: 0 };
  constructor(cv) {
    this.cv = cv; const g = this.g = cv.getContext('webgl2', { alpha: false, antialias: false, depth: false, preserveDrawingBuffer: true, powerPreference: 'high-performance' }); if (!g) throw Error('Deine Grafikkarte unterstützt die Filter nicht');
    cv.addEventListener('webglcontextlost', e => { e.preventDefault(); this.lost = true; }); cv.addEventListener('webglcontextrestored', () => { this.lost = false; this.build(); }); this.build();
  }
  build() {
    const g = this.g; const ri = g.getExtension('WEBGL_debug_renderer_info'); FX.soft = this.soft = /swiftshader|basic render|llvmpipe|software/i.test(String(ri ? g.getParameter(ri.UNMASKED_RENDERER_WEBGL) : '')); this.w = 0; this.lo = 0; this.hi = 1; this.tick = 0; this.hf = !!g.getExtension('EXT_color_buffer_float') || !!g.getExtension('EXT_color_buffer_half_float');
    const V = `#version 300 es\nout vec2 u;void main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);u=p;gl_Position=vec4(p*2.-1.,0,1);}`, H = '#version 300 es\nprecision highp float;in vec2 u;out vec4 o;const vec3 Y=vec3(.299,.587,.114);';
    const mk = f => { const p = g.createProgram(); for (const [t, s] of [[g.VERTEX_SHADER, V], [g.FRAGMENT_SHADER, H + f]]) { const h = g.createShader(t); g.shaderSource(h, s); g.compileShader(h); if (!g.getShaderParameter(h, g.COMPILE_STATUS)) throw Error('Filter: ' + g.getShaderInfoLog(h)); g.attachShader(p, h); } g.linkProgram(p); return { p, l: n => (p['_' + n] ??= g.getUniformLocation(p, n)) }; };
    // 1: Rauschen ueber die Zeit mitteln, aber nur wo sich nichts bewegt
    this.pN = mk('uniform sampler2D c,h;uniform float k;uniform vec2 px;void main(){vec3 a=texture(c,u).rgb,b=texture(h,u).rgb;float d=0.;for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++){vec2 q=u+vec2(x,y)*px*2.;d+=dot(texture(c,q).rgb-texture(h,q).rgb,Y);}d=abs(d)/9.;o=vec4(mix(a,b,k*(1.-smoothstep(.016,.045,d))),1);}');
    this.pC = mk('uniform sampler2D c;void main(){o=vec4(texture(c,u).rgb,1);}');
    // langsamer Hintergrund fuer "Bewegung hervorheben"
    this.pB = mk('uniform sampler2D c,h;uniform float k;void main(){o=vec4(vec3(mix(texture(h,u).r,dot(textureLod(c,u,2.).rgb,Y),k)),1);}');
    this.pF = mk(`uniform sampler2D c,b;uniform vec2 px;uniform float bri,con,gam,sat,sha,loc,lo,hi;uniform int pal;
      vec3 iron(float t){return clamp(vec3(1.7*t-.05+.15*sin(t*6.),t*t*1.35-.12,.55*sin(t*3.6)+smoothstep(.82,1.,t)),0.,1.);}
      vec3 G(vec2 q){return textureLod(c,q,0.).rgb;}
      void main(){vec3 v=G(u);
        if(sha>0.){vec3 n=(G(u+vec2(px.x,0))+G(u-vec2(px.x,0))+G(u+vec2(0,px.y))+G(u-vec2(0,px.y)))*.25,d=v-n;d=sign(d)*max(abs(d)-.007,0.);v+=clamp(d*sha,-.2,.2);}
        float R=max(hi-lo,.04);v=(v-lo)/R;
        if(loc>0.){float m=(.5*(dot(textureLod(c,u,5.).rgb,Y)+dot(textureLod(c,u,6.).rgb,Y))-lo)/R,y=max(dot(v,Y),0.);float y2=y+(y-m)*loc*.7+(.45-m)*loc*.3*(1.-y);v*=clamp(max(y2,0.)/max(y,.02),0.,4.);}
        v=max(v+bri,0.);v=pow(v,vec3(gam));v=(v-.5)*con+.5;float y=dot(v,Y);v=mix(vec3(y),v,sat);y=clamp(y,0.,1.);
        if(pal==1)v=vec3(y);else if(pal==2)v=vec3(.12,1.,.3)*pow(y,.85)*(.93+.07*sin(u.y/px.y*3.14159));else if(pal==3)v=iron(y);else if(pal==4)v=1.-clamp(v,0.,1.);
        else if(pal==5){float s[9];int i=0;for(int a=-1;a<=1;a++)for(int d=-1;d<=1;d++)s[i++]=dot(textureLod(c,u+vec2(d,a)*px*1.3,0.).rgb,Y);float gx=s[2]+2.*s[5]+s[8]-s[0]-2.*s[3]-s[6],gy=s[6]+2.*s[7]+s[8]-s[0]-2.*s[1]-s[2];float e=smoothstep(.06,.5,length(vec2(gx,gy))/max(R,.12));v=vec3(y*.18)+vec3(.16,.88,.94)*e;}
        else if(pal==6){float d=abs(dot(textureLod(c,u,3.).rgb,Y)-textureLod(b,u,0.).r)/max(R,.15);v=vec3(y*.5)+vec3(1.,.24,.66)*smoothstep(.1,.3,d);}
        o=vec4(clamp(v,0.,1.),1);}`);
  }
  tex(w, h, fl, mip) { const g = this.g, t = g.createTexture(); g.bindTexture(g.TEXTURE_2D, t); if (w) fl ? g.texImage2D(g.TEXTURE_2D, 0, g.RGBA16F, w, h, 0, g.RGBA, g.HALF_FLOAT, null) : g.texImage2D(g.TEXTURE_2D, 0, g.RGBA8, w, h, 0, g.RGBA, g.UNSIGNED_BYTE, null); g.texParameteri(g.TEXTURE_2D, g.TEXTURE_MIN_FILTER, mip ? g.LINEAR_MIPMAP_LINEAR : g.LINEAR); g.texParameteri(g.TEXTURE_2D, g.TEXTURE_MAG_FILTER, g.LINEAR); g.texParameteri(g.TEXTURE_2D, g.TEXTURE_WRAP_S, g.CLAMP_TO_EDGE); g.texParameteri(g.TEXTURE_2D, g.TEXTURE_WRAP_T, g.CLAMP_TO_EDGE); return t; }
  rt(w, h, fl, mip) { const g = this.g, t = this.tex(w, h, fl, mip), f = g.createFramebuffer(); g.bindFramebuffer(g.FRAMEBUFFER, f); g.framebufferTexture2D(g.FRAMEBUFFER, g.COLOR_ATTACHMENT0, g.TEXTURE_2D, t, 0); g.clearColor(0, 0, 0, 1); g.clear(g.COLOR_BUFFER_BIT); return { t, f, w, h }; }
  size(w, h) { const g = this.g; for (const r of [this.src, this.sm, ...(this.H || []), ...(this.B || [])]) if (r) { g.deleteTexture(r.t || r); if (r.f) g.deleteFramebuffer(r.f); } this.w = w; this.h = h; this.cv.width = w; this.cv.height = h; this.src = this.tex(0, 0); this.H = [this.rt(w, h, 0, 1), this.rt(w, h, 0, 1)]; this.B = [0, 1].map(() => this.rt(w >> 2, h >> 2, this.hf)); this.sm = this.rt(64, 36); this.fresh = true; }
  pass(P, to, set, ...T) { const g = this.g; g.bindFramebuffer(g.FRAMEBUFFER, to ? to.f : null); g.viewport(0, 0, to ? to.w : this.w, to ? to.h : this.h); g.useProgram(P.p); T.forEach((t, i) => { g.activeTexture(g.TEXTURE0 + i); g.bindTexture(g.TEXTURE_2D, t); }); set(g, P.l); g.drawArrays(g.TRIANGLES, 0, 3); }
  draw(img, w, h, s) {
    const g = this.g; if (this.lost || g.isContextLost()) return; if (this.soft) { const k = Math.min(1, 854 / w); w = Math.round(w * k); h = Math.round(h * k); } /* ohne Grafiktreiber kleiner rechnen */ if (this.w !== w || this.h !== h) this.size(w, h);
    g.activeTexture(g.TEXTURE0); g.bindTexture(g.TEXTURE_2D, this.src); g.pixelStorei(g.UNPACK_FLIP_Y_WEBGL, true); g.texImage2D(g.TEXTURE_2D, 0, g.RGBA, g.RGBA, g.UNSIGNED_BYTE, img);
    const [a, b] = this.H, px = [1 / w, 1 / h]; if (s.den > 0 && !this.fresh) this.pass(this.pN, b, (g, l) => { g.uniform1i(l('c'), 0); g.uniform1i(l('h'), 1); g.uniform1f(l('k'), Math.min(.9, .45 + s.den / 200)); g.uniform2f(l('px'), ...px); }, this.src, a.t); else this.pass(this.pC, b, (g, l) => g.uniform1i(l('c'), 0), this.src); this.H = [b, a];
    const mip = s.loc > 0 || s.pal === 6 || s.auto; g.activeTexture(g.TEXTURE0); g.bindTexture(g.TEXTURE_2D, b.t); g.texParameteri(g.TEXTURE_2D, g.TEXTURE_MIN_FILTER, mip ? g.LINEAR_MIPMAP_LINEAR : g.LINEAR); if (mip) g.generateMipmap(g.TEXTURE_2D);
    if (s.pal === 6) { const [x, y] = this.B, k = this.fresh || !this.bgOn ? 1 : .03; this.pass(this.pB, y, (g, l) => { g.uniform1i(l('c'), 0); g.uniform1i(l('h'), 1); g.uniform1f(l('k'), k); }, b.t, x.t); this.B = [y, x]; } this.bgOn = s.pal === 6;
    if (s.auto) { if (this.tick++ % 8 === 0) this.levels(b.t, this.fresh || !this.autoOn); } else { this.lo = 0; this.hi = 1; this.tick = 0; } this.autoOn = s.auto; this.fresh = false;
    this.pass(this.pF, null, (g, l) => { g.uniform1i(l('c'), 0); g.uniform1i(l('b'), 1); g.uniform2f(l('px'), ...px); g.uniform1f(l('bri'), s.bri / 200); g.uniform1f(l('con'), s.con >= 0 ? 1 + s.con / 50 : 1 + s.con / 125); g.uniform1f(l('gam'), Math.pow(2, -s.gam / 55)); g.uniform1f(l('sat'), s.sat >= 0 ? 1 + s.sat / 50 : 1 + s.sat / 100); g.uniform1f(l('sha'), s.sha / 28); g.uniform1f(l('loc'), s.loc / 60); g.uniform1f(l('lo'), this.lo); g.uniform1f(l('hi'), this.hi); g.uniform1i(l('pal'), s.pal | 0); }, b.t, this.B[0].t);
  }
  // Schwarz- und Weisspunkt aus dem Bild ablesen
  levels(t, now) { const g = this.g, d = this.px ??= new Uint8Array(64 * 36 * 4); this.pass(this.pC, this.sm, (g, l) => g.uniform1i(l('c'), 0), t); g.readPixels(0, 0, 64, 36, g.RGBA, g.UNSIGNED_BYTE, d); const H = new Uint32Array(256); for (let i = 0; i < d.length; i += 4) H[(d[i] * 77 + d[i + 1] * 150 + d[i + 2] * 29) >> 8]++; const n = 64 * 36; let a = 0, lo = 0, hi = 255; for (; lo < 255 && (a += H[lo]) < n * .01;) lo++; a = 0; for (; hi > 0 && (a += H[hi]) < n * .01;) hi--; if (hi - lo < 14) { const m = (hi + lo) / 2; lo = m - 7; hi = m + 7; } const k = now ? 1 : .25; this.lo += (lo / 255 - this.lo) * k; this.hi += (hi / 255 - this.hi) * k; }
}
