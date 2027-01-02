/* ============================================================
   2H4Y RC TANDEM — Neubau
   2HARD4YOU // Mittelthüringen 777
   Single-file RC Drift & Tandem Simulation (Three.js)
   ============================================================ */
'use strict';
const VERSION = "8.2.1";
const BUILD_DATE = "2026-12-27";
const UPDATE_URL = "https://api.github.com/repos/Orgoner-DE/OrgonerKit/releases/tags/rc-tandem-latest";
const DOWNLOAD_PAGE = "https://github.com/Orgoner-DE/OrgonerKit/releases/tag/rc-tandem-latest";
const GH = "https://github.com/Orgoner-DE/OrgonerKit";

/* ---------- small helpers ---------- */
const $ = (id)=>document.getElementById(id);
const clamp=(v,a,b)=>v<a?a:v>b?b:v;
const lerp=(a,b,t)=>a+(b-a)*t;
const TAU=Math.PI*2;
const DEG=180/Math.PI;
function el(tag,cls,html){const e=document.createElement(tag);if(cls)e.className=cls;if(html!=null)e.innerHTML=html;return e;}
let toastT=null;
function toast(msg,ms=1900){const t=$("toast");t.innerHTML=msg;t.classList.add("on");clearTimeout(toastT);toastT=setTimeout(()=>t.classList.remove("on"),ms);}

/* ============================================================
   SAVE / STATE
   ============================================================ */
const DEFAULT_SETTINGS = {
  gfx:"hoch",            // niedrig|mittel|hoch
  shadows:true, smoke:true, skid:true, bloomy:true, gloss:true,
  audio:true, master:0.7, engineVol:0.8, tireVol:0.7,
  applause:false,
  camera:"chase",        // chase|near|top|hood
  gyroDefault:70,
  steerSpeed:1.0,
  vibration:true,
  keepAwake:true,
  touchInvertGas:false,
};
const DEFAULT_CTRL = {
  mode:"auto",           // auto|wheel|pad
  steerAxis:0, steerInvert:false, steerRange:1.0, deadzone:0.06,
  throttleAxis:-1, throttleInvert:false,   // -1 => use buttons/split
  brakeAxis:-1, brakeInvert:false,
  combinedAxis:-1,       // single stick up=gas down=brake (gamepad right stick Y)
  combinedInvert:true,
  btnHandbrake:0, btnReset:1, btnCam:3, btnPause:9, btnThrottle:7, btnBrake:6,
  ffb:true,
};
let S = load("rc_tandem_save", {
  settings:structuredClone(DEFAULT_SETTINGS),
  ctrl:structuredClone(DEFAULT_CTRL),
  credits:1500,
  car:"roninrs",
  loadout:{},            // per-car parts
  paint:{},              // per-car paint
  presets:[],
  career:{rank:0, wins:0},
  best:{}, firstRun:true,
});
// migrate missing keys
S.settings = Object.assign(structuredClone(DEFAULT_SETTINGS), S.settings||{});
S.ctrl = Object.assign(structuredClone(DEFAULT_CTRL), S.ctrl||{});
function load(k,def){try{const r=localStorage.getItem(k);return r?Object.assign(structuredClone(def),JSON.parse(r)):structuredClone(def);}catch(e){return structuredClone(def);}}
function save(){try{localStorage.setItem("rc_tandem_save",JSON.stringify(S));}catch(e){}}

/* ============================================================
   CARS & PARTS
   ============================================================ */
// Bodies: id, name, dims (L,W,H meters @1:10), style accent, roofColor, class
const BODIES = [
  {id:"roninrs", name:"RONIN RS",  L:.300,W:.185,H:.092, cab:.52, wing:"swan",  cls:"JDM Coupé",  sil:"coupe"},
  {id:"kazesr",  name:"KAZE SR",   L:.305,W:.188,H:.090, cab:.50, wing:"gt",    cls:"Fastback",   sil:"fastback"},
  {id:"tsubametx",name:"TSUBAME TX",L:.298,W:.186,H:.096, cab:.54, wing:"ducktail",cls:"Sedan Drift",sil:"sedan"},
  {id:"onir",    name:"ONI R",     L:.296,W:.190,H:.088, cab:.48, wing:"gt",    cls:"Widebody",   sil:"wide"},
  {id:"kitsunes",name:"KITSUNE S", L:.302,W:.184,H:.090, cab:.51, wing:"swan",  cls:"Silhouette", sil:"coupe"},
  {id:"raijingt",name:"RAIJIN GT", L:.308,W:.192,H:.094, cab:.49, wing:"bigwing",cls:"Time Attack",sil:"wide"},
  {id:"shogun",  name:"SHOGUN",    L:.310,W:.189,H:.100, cab:.55, wing:"ducktail",cls:"Cruiser",   sil:"cruiser"},
  {id:"sakura",  name:"SAKURA",    L:.295,W:.182,H:.088, cab:.50, wing:"lip",   cls:"Street",     sil:"coupe"},
  {id:"arashi",  name:"ARASHI",    L:.303,W:.187,H:.091, cab:.51, wing:"swan",  cls:"Pro Spec",   sil:"fastback"},
  {id:"kamotora",name:"KAMO TORA", L:.312,W:.194,H:.098, cab:.53, wing:"bigwing",cls:"Monster",   sil:"cruiser"},
];
// Per-body side-profile silhouettes (x,y as fractions of L,H). pts: front(+x)->roof->tail (bottom auto-closes).
// ws/rg: windshield & rear-glass segments. side: {cx,len,y} side-window. roofY: roofline top.
const SILHOUETTES={
  coupe:   {pts:[[0.50,0.05],[0.50,0.22],[0.33,0.30],[0.14,0.34],[0.02,0.66],[-0.08,0.98],[-0.24,0.98],[-0.33,0.62],[-0.44,0.48],[-0.50,0.42],[-0.50,0.08]],
            ws:[[0.12,0.40],[-0.06,0.95]], rg:[[-0.26,0.95],[-0.34,0.60]], side:{cx:-0.09,len:0.26,y:0.76}, roofY:0.98},
  fastback:{pts:[[0.50,0.05],[0.50,0.20],[0.34,0.27],[0.12,0.33],[0.00,0.60],[-0.10,0.95],[-0.20,0.95],[-0.42,0.50],[-0.50,0.38],[-0.50,0.08]],
            ws:[[0.10,0.38],[-0.08,0.92]], rg:[[-0.20,0.92],[-0.44,0.52]], side:{cx:-0.12,len:0.32,y:0.70}, roofY:0.95},
  sedan:   {pts:[[0.50,0.06],[0.50,0.23],[0.34,0.31],[0.16,0.37],[0.07,0.70],[-0.04,1.00],[-0.28,1.00],[-0.36,0.70],[-0.40,0.53],[-0.50,0.50],[-0.50,0.09]],
            ws:[[0.14,0.44],[-0.02,0.97]], rg:[[-0.28,0.97],[-0.37,0.70]], side:{cx:-0.12,len:0.30,y:0.80}, roofY:1.00},
  wide:    {pts:[[0.50,0.04],[0.50,0.18],[0.30,0.24],[0.10,0.28],[0.00,0.55],[-0.10,0.86],[-0.26,0.86],[-0.34,0.55],[-0.46,0.45],[-0.50,0.41],[-0.50,0.06]],
            ws:[[0.08,0.32],[-0.08,0.83]], rg:[[-0.26,0.83],[-0.34,0.55]], side:{cx:-0.09,len:0.26,y:0.66}, roofY:0.86},
  cruiser: {pts:[[0.50,0.07],[0.50,0.27],[0.33,0.35],[0.15,0.41],[0.07,0.72],[-0.03,1.02],[-0.31,1.02],[-0.38,0.72],[-0.44,0.57],[-0.50,0.55],[-0.50,0.10]],
            ws:[[0.15,0.46],[-0.01,0.99]], rg:[[-0.31,0.99],[-0.38,0.72]], side:{cx:-0.14,len:0.32,y:0.82}, roofY:1.02},
};
function bodyProfile(b){ return SILHOUETTES[b.sil]||SILHOUETTES.coupe; }
// Tunable parts. Each affects physics modifiers.
const PARTS = {
  motor:[
    {id:"m_stock", name:"13.5T Stock",  price:0,    power:1.00, top:1.00, punch:.9,  heat:1.0},
    {id:"m_105",   name:"10.5T Brushless",price:260, power:1.18, top:1.10, punch:1.05,heat:1.1},
    {id:"m_85",    name:"8.5T Mod",     price:420,  power:1.34, top:1.20, punch:1.15,heat:1.25},
    {id:"m_luxon", name:"LUXON AGILE",  price:720,  power:1.52, top:1.30, punch:1.3, heat:1.35},
  ],
  tire:[
    {id:"t_ptile", name:"P-Tile Spec",  price:0,    grip:1.00, slide:1.00, surf:"ptile"},
    {id:"t_carpet",name:"Carpet DS",    price:120,  grip:1.12, slide:.92,  surf:"carpet"},
    {id:"t_asph",  name:"Asphalt Hard", price:120,  grip:.88,  slide:1.14, surf:"asphalt"},
    {id:"t_revd",  name:"Reve-D HG",    price:300,  grip:1.05, slide:1.05, surf:"any"},
  ],
  gyro:[
    {id:"g_basic", name:"MGX Basic",    price:0,    gain:1.00, tau:1.00},
    {id:"g_302",   name:"DP-302 V4",    price:180,  gain:1.12, tau:.9},
    {id:"g_560",   name:"GYD560",       price:360,  gain:1.25, tau:.78},
  ],
  susp:[
    {id:"s_soft",  name:"Soft Setup",   price:0,    stiff:.85, droop:1.1},
    {id:"s_med",   name:"Medium",       price:90,   stiff:1.0, droop:1.0},
    {id:"s_pro",   name:"Pro Low",      price:220,  stiff:1.2, droop:.85},
  ],
  steer:[
    {id:"k_stock", name:"Stock Rack",   price:0,    lock:42, speed:1.0},
    {id:"k_slide", name:"Slide Rack",   price:200,  lock:58, speed:1.2},
    {id:"k_dual",  name:"Dual Slide",   price:380,  lock:66, speed:1.35},
  ],
  gearing:[
    {id:"fdr_hi",  name:"FDR Beschl.",  price:0,    fdr:1.12, topMul:.94},
    {id:"fdr_bal", name:"FDR Balance",  price:60,   fdr:1.0,  topMul:1.0},
    {id:"fdr_top", name:"FDR Topspeed", price:60,   fdr:.9,   topMul:1.1},
  ],
};
const PART_ORDER=["motor","tire","gyro","susp","steer","gearing"];
const PART_LABEL={motor:"MOTOR",tire:"REIFEN",gyro:"GYRO",susp:"FAHRWERK",steer:"LENK-KIT",gearing:"ÜBERSETZUNG"};

function defaultLoadout(){const o={};PART_ORDER.forEach(k=>o[k]=PARTS[k][0].id);return o;}
function carLoadout(carId){ if(!S.loadout[carId]) S.loadout[carId]=defaultLoadout();
  // ensure all keys
  PART_ORDER.forEach(k=>{if(!S.loadout[carId][k])S.loadout[carId][k]=PARTS[k][0].id;});
  return S.loadout[carId]; }
function partById(cat,id){return PARTS[cat].find(p=>p.id===id)||PARTS[cat][0];}
function carPaint(carId){ if(!S.paint[carId]) S.paint[carId]={body:"#ff2bd6",roof:"#0d0d16",rim:"#00f0ff"}; return S.paint[carId]; }
function bodyById(id){return BODIES.find(b=>b.id===id)||BODIES[0];}

/* build the derived physics config for current car+loadout */
function buildCarConfig(carId){
  const b=bodyById(carId), lo=carLoadout(carId);
  const m=partById("motor",lo.motor), t=partById("tire",lo.tire), g=partById("gyro",lo.gyro),
        s=partById("susp",lo.susp), k=partById("steer",lo.steer), fd=partById("gearing",lo.gearing);
  return {
    body:b, lo, paint:carPaint(carId),
    mass:1.55, Iz:0.030,
    wheelbase:b.L*0.78, trackW:b.W*0.92,
    // engine
    maxForce: 11.5*m.power*fd.fdr,
    topSpeed: 15.5*m.top*fd.topMul,
    punch: m.punch, heatRate:m.heat,
    // tires
    muBase: 1.5*t.grip, slideMul:t.slide, surfPref:t.surf,
    // steering
    maxSteer: k.lock/DEG, steerSpeed:k.speed*S.settings.steerSpeed,
    // gyro
    gyroGain:g.gain, gyroTau:g.tau,
    stiff:s.stiff, droop:s.droop,
  };
}

/* ============================================================
   TRACKS
   ============================================================ */
// Each track: control points (Catmull-Rom) for centerline, width, surface, env
const TRACKS=[
  {id:"donut", name:"DONUT-PAD", env:"wald", surf:"ptile", width:5.2, loop:false, kind:"pad",
   desc:"Großes Oval zum Winkel halten", pts:[[0,0]]},
  {id:"arena", name:"ARENA 777", env:"halle", surf:"carpet", width:3.4, loop:true, kind:"circuit",
   desc:"Technische Indoor-Halle",
   pts:[[0,-10],[9,-9],[13,-2],[9,6],[1,8],[-7,7],[-12,1],[-9,-7],[-2,-11]]},
  {id:"lager", name:"LAGERHALLE", env:"halle", surf:"concrete", width:3.8, loop:true, kind:"circuit",
   desc:"Weite Beton-Lagerhalle",
   pts:[[-14,-6],[-4,-10],[8,-9],[15,-2],[13,6],[4,10],[-6,9],[-15,4]]},
  {id:"teppich", name:"TEPPICH-DOME", env:"halle", surf:"carpet", width:3.0, loop:true, kind:"circuit",
   desc:"Enger Teppich-Kurs, viel Grip",
   pts:[[0,-9],[7,-7],[8,0],[5,6],[-2,8],[-8,5],[-9,-2],[-5,-8]]},
  {id:"touge", name:"TOUGE PASS", env:"nacht", surf:"asphalt", width:3.6, loop:true, kind:"circuit",
   desc:"Nacht-Bergstrecke, lange Rutscher",
   pts:[[-16,-4],[-8,-8],[0,-6],[6,-10],[14,-7],[16,1],[9,5],[2,3],[-4,8],[-13,6]]},
  {id:"hafen", name:"HAFEN", env:"nacht", surf:"asphalt", width:4.0, loop:true, kind:"circuit",
   desc:"Hafen bei Nacht, breite Zonen",
   pts:[[-14,-8],[-2,-11],[10,-9],[16,0],[11,8],[0,11],[-11,9],[-16,1]]},
];
function trackById(id){return TRACKS.find(t=>t.id===id)||TRACKS[1];}

// Catmull-Rom sampling → centerline points + tangents
function sampleTrack(tk,samples=220){
  if(tk.kind==="pad"){ // generate an oval bean
    const pts=[]; const RX=6.5,RZ=4.2;
    for(let i=0;i<samples;i++){const a=i/samples*TAU;pts.push([Math.cos(a)*RX, Math.sin(a)*RZ]);}
    return closeCenter(pts,true);
  }
  const P=tk.pts, n=P.length, out=[];
  const CR=(p0,p1,p2,p3,t)=>{const t2=t*t,t3=t2*t;return [
    0.5*((2*p1[0])+(-p0[0]+p2[0])*t+(2*p0[0]-5*p1[0]+4*p2[0]-p3[0])*t2+(-p0[0]+3*p1[0]-3*p2[0]+p3[0])*t3),
    0.5*((2*p1[1])+(-p0[1]+p2[1])*t+(2*p0[1]-5*p1[1]+4*p2[1]-p3[1])*t2+(-p0[1]+3*p1[1]-3*p2[1]+p3[1])*t3)];};
  const seg=Math.max(2,Math.floor(samples/n));
  for(let i=0;i<n;i++){const p0=P[(i-1+n)%n],p1=P[i],p2=P[(i+1)%n],p3=P[(i+2)%n];
    for(let j=0;j<seg;j++)out.push(CR(p0,p1,p2,p3,j/seg));}
  return closeCenter(out,tk.loop);
}
function closeCenter(pts,loop){
  const res=[];for(let i=0;i<pts.length;i++){const a=pts[i],b=pts[(i+1)%pts.length];
    const dx=b[0]-a[0],dz=b[1]-a[1];const len=Math.hypot(dx,dz)||1;
    res.push({x:a[0],z:a[1],tx:dx/len,tz:dz/len});}
  return res;
}

/* ============================================================
   INPUT  (keyboard / touch / gamepad + wheel)
   ============================================================ */
const Input = {
  steer:0, throttle:0, brake:0, handbrake:0,
  kb:{}, touch:{steer:0,gas:0},
  gpIndex:-1, gpType:"none", gpId:"",
  calibrating:false, calAxes:[],
  lastActive:"Tastatur",
  rawAxes:[], rawButtons:[],
  init(){
    window.addEventListener("keydown",e=>{this.kb[e.code]=1; if(["ArrowUp","ArrowDown","ArrowLeft","ArrowRight","Space"].includes(e.code))e.preventDefault(); this.lastActive="Tastatur";},{passive:false});
    window.addEventListener("keyup",e=>{this.kb[e.code]=0;});
    window.addEventListener("gamepadconnected",e=>{this.scan();const gid=(e&&e.gamepad&&e.gamepad.id)?e.gamepad.id:(this.gpId||"Gerät");toast("🎮 "+gid.slice(0,34)+" verbunden");});
    window.addEventListener("gamepaddisconnected",e=>{this.scan();});
    this.scan();
  },
  scan(){
    const gps=navigator.getGamepads?navigator.getGamepads():[];
    let found=-1, id="";
    for(let i=0;i<gps.length;i++){ if(gps[i]&&gps[i].connected){found=i;id=gps[i].id;break;} }
    this.gpIndex=found; this.gpId=id;
    if(found<0){this.gpType="none";return;}
    const low=id.toLowerCase();
    const wheelHint=/wheel|g29|g920|g923|driving force|thrustmaster|t300|t150|tmx|fanatec|csl|momo|ferrari|gt force/.test(low);
    const g=gps[found]; const manyAxes=(g.axes&&g.axes.length>=4);
    this.gpType=(wheelHint)?"wheel":(S.ctrl.mode==="wheel"?"wheel":"pad");
    // auto pedals guess for wheels: axis0 steer, axis1/2 pedals vary by model
    updateInputStatus();
  },
  pollGamepad(){
    if(this.gpIndex<0)return false;
    const g=(navigator.getGamepads?navigator.getGamepads():[])[this.gpIndex];
    if(!g){return false;}
    this.rawAxes=g.axes.slice(); this.rawButtons=g.buttons.map(b=>b.value);
    const c=S.ctrl, dz=c.deadzone;
    const ax=(i)=> (i>=0 && i<g.axes.length)? g.axes[i] : 0;
    const btn=(i)=> (i>=0 && i<g.buttons.length)? g.buttons[i].pressed : false;
    const dead=(v)=> Math.abs(v)<dz?0:(v-Math.sign(v)*dz)/(1-dz);
    // steering
    let st = dead(ax(c.steerAxis))*(c.steerInvert?-1:1);
    st = clamp(st/clamp(c.steerRange,0.3,1),-1,1);
    // throttle / brake
    let th=0,br=0;
    if(c.combinedAxis>=0){
      let v=ax(c.combinedAxis)*(c.combinedInvert?-1:1); // up=+ => gas
      if(v>dz)th=dead(v); else if(v<-dz)br=-dead(v);
    } else {
      if(c.throttleAxis>=0){ let v=ax(c.throttleAxis); if(c.throttleInvert)v=-v; th=clamp((v+1)/2,0,1); if(th<0.03)th=0; }
      else th=btn(c.btnThrottle)?1:0;
      if(c.brakeAxis>=0){ let v=ax(c.brakeAxis); if(c.brakeInvert)v=-v; br=clamp((v+1)/2,0,1); if(br<0.03)br=0; }
      else br=btn(c.btnBrake)?1:0;
    }
    const hb=btn(c.btnHandbrake)?1:0;
    const anyMove=Math.abs(st)>.02||th>.02||br>.02||hb|| this.rawButtons.some(v=>v>.5);
    if(anyMove) this.lastActive=(this.gpType==="wheel"?"Lenkrad":"Gamepad");
    // edge actions
    this._edge(btn(c.btnReset),"reset",()=>Game.resetCar());
    this._edge(btn(c.btnCam),"cam",()=>Game.cycleCamera());
    this._edge(btn(c.btnPause),"pause",()=>Game.togglePause());
    this.gp={steer:st,throttle:th,brake:br,handbrake:hb};
    return true;
  },
  _edge(now,key,fn){ this._ed=this._ed||{}; if(now&&!this._ed[key])fn(); this._ed[key]=now; },
  update(){
    this.pollGamepad();
    // keyboard
    let kSteer=(this.kb["ArrowLeft"]||this.kb["KeyA"]?-1:0)+(this.kb["ArrowRight"]||this.kb["KeyD"]?1:0);
    let kGas=(this.kb["ArrowUp"]||this.kb["KeyW"])?1:0;
    let kBrake=(this.kb["ArrowDown"]||this.kb["KeyS"])?1:0;
    let kHB=(this.kb["Space"])?1:0;
    // touch
    let tSteer=this.touch.steer||0, tGas=0,tBrake=0;
    if(this.touch.gas>0)tGas=this.touch.gas; else if(this.touch.gas<0)tBrake=-this.touch.gas;
    const tHB=this.touch.hb?1:0;
    // gamepad / wheel
    const gp=this.gp||{steer:0,throttle:0,brake:0,handbrake:0};
    // ADDITIVE merge (keyboard + wheel + touch coexist), clamp afterwards
    let steer=clamp(gp.steer + kSteer + tSteer, -1, 1);
    let th=clamp(Math.max(gp.throttle, kGas, tGas), 0, 1);
    let br=clamp(Math.max(gp.brake, kBrake, tBrake), 0, 1);
    let hb=Math.max(gp.handbrake, kHB, tHB)?1:0;
    this.steer=steer; this.throttle=th; this.brake=br; this.handbrake=hb;
  },
  rumble(strong,weak,dur){
    if(!S.settings.vibration||this.gpIndex<0)return;
    const g=(navigator.getGamepads?navigator.getGamepads():[])[this.gpIndex];
    if(g&&g.vibrationActuator){ try{g.vibrationActuator.playEffect("dual-rumble",{duration:dur,strongMagnitude:strong,weakMagnitude:weak});}catch(e){} }
    else if(navigator.vibrate){ try{navigator.vibrate(dur);}catch(e){} }
  }
};
function updateInputStatus(){
  const s=$("inputstatus"); if(!s)return;
  let txt="EINGABE: Tastatur";
  if(Input.gpIndex>=0) txt="EINGABE: "+(Input.gpType==="wheel"?"🎮 Lenkrad":"🎮 Gamepad")+" — "+Input.gpId.slice(0,26);
  s.textContent=txt;
}

/* ============================================================
   AUDIO (engine synth + tire scrub)
   ============================================================ */
const Audio2={
  ctx:null, master:null, eng:null, engGain:null, sub:null, subGain:null, tire:null, tireGain:null, started:false,
  init(){
    if(this.started||!S.settings.audio)return;
    try{
      const C=window.AudioContext||window.webkitAudioContext; this.ctx=new C();
      this.master=this.ctx.createGain(); this.master.gain.value=S.settings.master; this.master.connect(this.ctx.destination);
      // engine: sawtooth through lowpass
      this.eng=this.ctx.createOscillator(); this.eng.type="sawtooth"; this.eng.frequency.value=70;
      this.engGain=this.ctx.createGain(); this.engGain.gain.value=0;
      const lp=this.ctx.createBiquadFilter(); lp.type="lowpass"; lp.frequency.value=1400;
      this.eng.connect(lp); lp.connect(this.engGain); this.engGain.connect(this.master); this.eng.start();
      this.sub=this.ctx.createOscillator(); this.sub.type="square"; this.sub.frequency.value=48;
      this.subGain=this.ctx.createGain(); this.subGain.gain.value=0; this.sub.connect(this.subGain); this.subGain.connect(this.master); this.sub.start();
      // tire noise
      const buf=this.ctx.createBuffer(1,this.ctx.sampleRate*1.5,this.ctx.sampleRate);
      const d=buf.getChannelData(0); for(let i=0;i<d.length;i++)d[i]=Math.random()*2-1;
      this.tire=this.ctx.createBufferSource(); this.tire.buffer=buf; this.tire.loop=true;
      const bp=this.ctx.createBiquadFilter(); bp.type="bandpass"; bp.frequency.value=1200; bp.Q.value=0.8;
      this.tireGain=this.ctx.createGain(); this.tireGain.gain.value=0;
      this.tire.connect(bp); bp.connect(this.tireGain); this.tireGain.connect(this.master); this.tire.start();
      this.started=true;
    }catch(e){}
  },
  resume(){ if(this.ctx&&this.ctx.state==="suspended")this.ctx.resume(); },
  update(rpm,load,slip,speed){
    if(!this.started)return;
    const t=this.ctx.currentTime;
    const f=70+rpm*560;
    this.eng.frequency.setTargetAtTime(f,t,0.04);
    this.sub.frequency.setTargetAtTime(f*0.5,t,0.05);
    const eg=(0.04+load*0.5)*S.settings.engineVol;
    this.engGain.gain.setTargetAtTime(eg,t,0.05);
    this.subGain.gain.setTargetAtTime((0.02+load*0.14)*S.settings.engineVol,t,0.06);
    const tg=clamp(slip*0.9,0,1)*S.settings.tireVol*0.5*(speed>1?1:speed);
    this.tireGain.gain.setTargetAtTime(tg,t,0.04);
    this.master.gain.setTargetAtTime(S.settings.master,t,0.1);
  },
  silence(){ if(!this.started)return; const t=this.ctx.currentTime; this.engGain.gain.setTargetAtTime(0,t,0.1); this.subGain.gain.setTargetAtTime(0,t,0.1); this.tireGain.gain.setTargetAtTime(0,t,0.1); }
};

/* ============================================================
   VEHICLE PHYSICS  (planar bicycle + combined-slip tires + gyro)
   ============================================================ */
class Vehicle{
  constructor(cfg,isAI=false){
    this.cfg=cfg; this.isAI=isAI;
    this.x=0; this.z=0; this.yaw=0;
    this.vx=0; this.vz=0;       // world velocity
    this.r=0;                   // yaw rate
    this.steer=0; this.steerCmd=0;
    this.throttle=0; this.brake=0; this.handbrake=0;
    this.rpm=0; this.heat=0; this.gyroGainCur=S.settings.gyroDefault/100;
    this.slipRear=0; this.slipFront=0; this.beta=0; // body slip angle
    this.wheelSpin=[0,0,0,0];
    this.surf="carpet";
  }
  reset(x,z,yaw){ this.x=x;this.z=z;this.yaw=yaw;this.vx=0;this.vz=0;this.r=0;this.steer=0;this.slipRear=0;this.slipFront=0;this.beta=0;this.rpm=0;this.heat=0;}
  // surface mu multiplier
  surfaceMu(surf){
    const c=this.cfg; let m=1;
    const pref=c.surfPref;
    const table={ptile:1.0,carpet:1.15,asphalt:0.82,concrete:0.9};
    m=table[surf]||1;
    if(pref&&pref!=="any"){ if(pref===surf)m*=1.08; else m*=0.94; }
    return m;
  }
  step(dt,input,surf){
    const c=this.cfg; this.surf=surf;
    // steering command slew
    const sMax=c.maxSteer;
    this.steerCmd=input.steer*sMax;
    const slew=(6+6*c.steerSpeed)*dt;
    this.steer += clamp(this.steerCmd-this.steer,-slew,slew);
    this.throttle=input.throttle; this.brake=input.brake; this.handbrake=input.handbrake;

    // body-frame velocity
    const cs=Math.cos(this.yaw), sn=Math.sin(this.yaw);
    let vlong = this.vx*cs + this.vz*sn;     // forward
    let vlat  = -this.vx*sn + this.vz*cs;    // left
    const speed=Math.hypot(this.vx,this.vz);

    const a=c.wheelbase*0.5, b=c.wheelbase*0.5;
    const m=c.mass, Iz=c.Iz, g=9.81;
    // vertical loads with longitudinal transfer
    const accelLong=this._lastAx||0;
    const h=0.03;
    let Fzf=m*g*(b/(a+b)) - m*accelLong*h/(a+b);
    let Fzr=m*g*(a/(a+b)) + m*accelLong*h/(a+b);
    Fzf=Math.max(1,Fzf); Fzr=Math.max(1,Fzr);

    // slip angles
    const vxs=Math.max(Math.abs(vlong),0.6);
    let afF = Math.atan2(vlat + a*this.r, vxs) - this.steer;
    let afR = Math.atan2(vlat - b*this.r, vxs);
    this.slipFront=afF; this.slipRear=afR;
    this.beta=Math.atan2(vlat,Math.max(0.4,Math.abs(vlong)));

    // tire mu
    const mu=c.muBase*this.surfaceMu(surf);
    // Pacejka-ish lateral
    const B=7.0, C=1.45;
    const latForce=(af,Fz,gripMul)=>{ const D=mu*Fz*gripMul; return -D*Math.sin(C*Math.atan(B*af)); };
    let FyF=latForce(afF,Fzf,1.0);
    let FyR=latForce(afR,Fzr,1.0);

    // longitudinal (drive on rear, brakes both)
    this.rpm=clamp(Math.abs(vlong)/c.topSpeed,0,1);
    let drive = this.throttle*c.maxForce*(0.5+0.5*c.punch)*(1-0.35*this.rpm);
    if(this.throttle>0&&vlong<0) drive*=2; // reverse-to-forward snap
    // reverse
    if(this.throttle<0.02 && this.brake>0 && vlong< -0.1){ drive += this.brake*c.maxForce*0.4; }
    let brakeF = this.brake*c.maxForce*1.4;
    let Fxr = drive - Math.sign(vlong)*brakeF*0.5;
    let Fxf = -Math.sign(vlong)*brakeF*0.5;

    // handbrake locks rear → kills rear lateral grip, adds slide
    if(this.handbrake>0){ FyR*=0.28; Fxr-=Math.sign(vlong)*c.maxForce*0.5*this.handbrake; }

    // friction circle clamp on rear (combined slip)
    const maxR=mu*Fzr*c.slideMul;
    const magR=Math.hypot(Fxr,FyR); if(magR>maxR){ const s=maxR/magR; Fxr*=s; FyR*=s; }
    const maxF=mu*Fzf;
    const magF=Math.hypot(Fxf,FyF); if(magF>maxF){ const s=maxF/magF; Fxf*=s; FyF*=s; }

    // sum (body frame). Front lateral rotates with steer (small angle → approx)
    const FxB = Fxr + Fxf*Math.cos(this.steer) - FyF*Math.sin(this.steer);
    const FyB = FyR + Fxf*Math.sin(this.steer) + FyF*Math.cos(this.steer);
    // drag + rolling
    const drag=0.9, roll=0.6;
    const ax=(FxB)/m - drag*vlong*Math.abs(vlong)/m*0.04 - roll*vlong/m*0.02;
    const ay=(FyB)/m;
    const rr=(a*(Fxf*Math.sin(this.steer)+FyF*Math.cos(this.steer)) - b*FyR)/Iz;

    this._lastAx=ax;
    // integrate body velocity
    vlong+=ax*dt; vlat+=ay*dt; this.r+=rr*dt;

    // GYRO assist: counter-steer by applying yaw damping + steer bias toward velocity
    const gyroOn=this.gyroGainCur;
    if(gyroOn>0){
      const tau=c.gyroTau;
      const counter = -this.r*gyroOn*c.gyroGain*0.9*tau;
      this.r += counter*dt*5.0;
    }
    // light yaw damping for stability
    this.r -= this.r*0.6*dt;

    // back to world
    this.vx = vlong*cs - vlat*sn;
    this.vz = vlong*sn + vlat*cs;
    this.x += this.vx*dt; this.z += this.vz*dt;
    this.yaw += this.r*dt;

    // heat
    const slipMag=Math.min(1,(Math.abs(afR)+Math.abs(this.r)*0.1));
    this.heat=clamp(this.heat+(slipMag*this.throttle*c.heatRate-0.4)*dt*0.3,0,1);

    this.speed=Math.hypot(this.vx,this.vz);
    this.scaleSpeed=this.speed*3.6*1.85; // display km/h (scale feel)
  }
  driftAngleDeg(){ return Math.abs(this.beta)*DEG; }
}

/* ============================================================
   RENDERER  (Three.js scene, car mesh, env, smoke, skidmarks)
   ============================================================ */
const R={
  scene:null,camera:null,renderer:null,clock:null,
  carMesh:null, aiMesh:null, trackMesh:null, groundMat:null,
  smoke:[], smokePool:[], skidCanvas:null, skidCtx:null, skidTex:null,
  camPos:new THREE.Vector3(), camLook:new THREE.Vector3(),
  init(){
    const cv=$("gl");
    this.renderer=new THREE.WebGLRenderer({canvas:cv,antialias:S.settings.gfx!=="niedrig",powerPreference:"high-performance"});
    this.renderer.setPixelRatio(Math.min(devicePixelRatio, S.settings.gfx==="hoch"?2:1.4));
    this.renderer.shadowMap.enabled=S.settings.shadows&&S.settings.gfx!=="niedrig";
    this.renderer.shadowMap.type=THREE.PCFSoftShadowMap;
    this.renderer.toneMapping=THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure=0.92;
    this.scene=new THREE.Scene();
    this.camera=new THREE.PerspectiveCamera(56,innerWidth/innerHeight,0.04,300);
    this.clock=new THREE.Clock();
    this.resize();
    window.addEventListener("resize",()=>this.resize());
    this._buildLights();
    this._buildEnvMap();
    this._buildSkid();
    this._buildSmokePool();
  },
  _buildEnvMap(){
    try{
      const pmrem=new THREE.PMREMGenerator(this.renderer); pmrem.compileEquirectangularShader();
      const tex=this._equirectGradient();
      this.envMap=pmrem.fromEquirectangular(tex).texture;
      this.scene.environment=this.envMap;
      tex.dispose(); pmrem.dispose();
    }catch(e){ console.warn("env map:",e.message); }
  },
  _equirectGradient(){
    const c=document.createElement("canvas"); c.width=512; c.height=256; const g=c.getContext("2d");
    const grd=g.createLinearGradient(0,0,0,256);
    grd.addColorStop(0,"#070a16"); grd.addColorStop(.42,"#1a2342"); grd.addColorStop(.5,"#44557a");
    grd.addColorStop(.58,"#12141d"); grd.addColorStop(1,"#04050a");
    g.fillStyle=grd; g.fillRect(0,0,512,256);
    // neon horizon streaks -> colored reflections on paint/rims
    g.globalAlpha=.55; g.fillStyle="#ff2bd6"; g.fillRect(0,118,512,4);
    g.fillStyle="#00f0ff"; g.fillRect(0,131,512,3);
    g.globalAlpha=.25; for(let i=0;i<22;i++){ g.fillStyle=i%2?"#00f0ff":"#ff2bd6"; g.fillRect(i*24,100,3,22); }
    g.globalAlpha=1;
    const t=new THREE.CanvasTexture(c); t.mapping=THREE.EquirectangularReflectionMapping; t.colorSpace=THREE.SRGBColorSpace; return t;
  },
  resize(){ this.renderer.setSize(innerWidth,innerHeight,false); this.camera.aspect=innerWidth/innerHeight; this.camera.updateProjectionMatrix(); },
  _buildLights(){
    this.amb=new THREE.AmbientLight(0xaab6cc,0.45); this.scene.add(this.amb);
    this.hemi=new THREE.HemisphereLight(0x8899cc,0x0b0f18,0.85); this.scene.add(this.hemi);
    this.sun=new THREE.DirectionalLight(0xfff4e6,1.25); this.sun.position.set(8,16,6);
    if(this.renderer.shadowMap.enabled){ this.sun.castShadow=true;
      const ms=S.settings.gfx==="hoch"?2048:1024; this.sun.shadow.mapSize.set(ms,ms);
      this.sun.shadow.bias=-0.0004; this.sun.shadow.normalBias=0.02; this.sun.shadow.radius=4;
      const d=20; const c=this.sun.shadow.camera; c.left=-d;c.right=d;c.top=d;c.bottom=-d;c.near=1;c.far=60; }
    this.scene.add(this.sun);
    // rim / back light for depth & edge separation
    this.rim=new THREE.DirectionalLight(0x6fd8ff,0.0); this.rim.position.set(-9,7,-10); this.scene.add(this.rim);
    this.magL=new THREE.PointLight(0xff2bd6,0.0,42,1.6); this.magL.position.set(-10,5,-10); this.scene.add(this.magL);
    this.cyaL=new THREE.PointLight(0x00f0ff,0.0,42,1.6); this.cyaL.position.set(10,5,10); this.scene.add(this.cyaL);
  },
  setEnv(env){
    const presets={
      wald:{bg:0x0e1a14, fog:[0x0e1a14,24,82], hemi:0xaabbcc,hemiI:1.0, amb:0.62, sun:0.85, rim:0.45, neon:0.4, grid:0x1d4028},
      halle:{bg:0x12121c, fog:[0x12121c,24,78], hemi:0x8a92b8,hemiI:1.05, amb:0.66, sun:0.72, rim:0.8, neon:1.15, grid:0x262640},
      nacht:{bg:0x0a0c18, fog:[0x0a0c18,22,68], hemi:0x4a5890,hemiI:0.85, amb:0.5, sun:0.5, rim:1.2, neon:1.7, grid:0x182350},
    };
    const p=presets[env]||presets.halle;
    this.scene.background=new THREE.Color(p.bg);
    this.scene.fog=new THREE.Fog(p.fog[0],p.fog[1],p.fog[2]);
    this.hemi.color.setHex(p.hemi); this.hemi.intensity=p.hemiI; this.amb.intensity=p.amb; this.sun.intensity=p.sun;
    if(this.rim)this.rim.intensity=p.rim;
    this.magL.intensity=p.neon; this.cyaL.intensity=p.neon*0.85;
    this._gridColor=p.grid; this._envName=env;
  },
  _buildSkid(){
    const sz=1024; const cv=document.createElement("canvas"); cv.width=cv.height=sz;
    this.skidCanvas=cv; this.skidCtx=cv.getContext("2d");
    this.skidCtx.clearRect(0,0,sz,sz);
    this.skidTex=new THREE.CanvasTexture(cv); this.skidTex.needsUpdate=true;
    this.skidWorld=44; // meters mapped across texture
  },
  addSkid(x,z,intensity){
    if(!S.settings.skid)return;
    const sz=1024, half=this.skidWorld/2;
    const px=(x+half)/this.skidWorld*sz, pz=(z+half)/this.skidWorld*sz;
    if(px<0||px>sz||pz<0||pz>sz)return;
    const ctx=this.skidCtx; ctx.globalAlpha=clamp(intensity*0.5,0,0.5);
    ctx.fillStyle="#05050a"; ctx.beginPath(); ctx.arc(px,pz,2.4,0,TAU); ctx.fill();
    this._skidDirty=true;
  },
  _buildSmokePool(){
    const tex=this._smokeTex();
    const mat=new THREE.SpriteMaterial({map:tex,transparent:true,opacity:0.5,depthWrite:false,color:0xcfd8e0,blending:THREE.NormalBlending});
    for(let i=0;i<60;i++){ const s=new THREE.Sprite(mat.clone()); s.visible=false; s.scale.set(0.4,0.4,0.4); this.scene.add(s); this.smokePool.push({sp:s,life:0,max:1,vy:0}); }
  },
  _smokeTex(){
    const c=document.createElement("canvas"); c.width=c.height=64; const g=c.getContext("2d");
    const grd=g.createRadialGradient(32,32,2,32,32,30); grd.addColorStop(0,"rgba(255,255,255,.9)"); grd.addColorStop(.5,"rgba(220,225,235,.45)"); grd.addColorStop(1,"rgba(200,210,220,0)");
    g.fillStyle=grd; g.fillRect(0,0,64,64); return new THREE.CanvasTexture(c);
  },
  spawnSmoke(x,z,amount){
    if(!S.settings.smoke)return;
    for(const p of this.smokePool){ if(!p.sp.visible){ if(Math.random()>amount)return;
      p.sp.visible=true; p.sp.position.set(x+(Math.random()-.5)*0.2,0.05,z+(Math.random()-.5)*0.2);
      p.life=0; p.max=0.5+Math.random()*0.5; p.vy=0.25+Math.random()*0.3;
      const tint=Math.random()<0.15?0xff2bd6:0xcfd8e0; p.sp.material.color.setHex(tint);
      p.sp.material.opacity=0.5; p.sp.scale.setScalar(0.18); return; } }
  },
  updateSmoke(dt){
    for(const p of this.smokePool){ if(!p.sp.visible)continue; p.life+=dt;
      if(p.life>=p.max){p.sp.visible=false;continue;}
      const t=p.life/p.max; p.sp.position.y+=p.vy*dt; p.sp.material.opacity=0.5*(1-t);
      p.sp.scale.setScalar(0.18+t*0.7); }
  },
  buildTrack(tk){
    if(this.trackMesh){this.scene.remove(this.trackMesh);this.trackMesh.traverse(o=>{if(o.geometry)o.geometry.dispose();});}
    const grp=new THREE.Group();
    const center=sampleTrack(tk);
    this.center=center; this.trackInfo=tk;
    // ground plane with grid + skid
    const gsize=50;
    const gGeo=new THREE.PlaneGeometry(gsize,gsize,1,1); gGeo.rotateX(-Math.PI/2);
    const gridTex=this._gridTex(this._gridColor||0x1a1a2e);
    this.groundMat=new THREE.MeshStandardMaterial({color:0x0a0a12,roughness:0.55,metalness:0.1,map:gridTex,envMapIntensity:0.5});
    const ground=new THREE.Mesh(gGeo,this.groundMat); ground.receiveShadow=true; grp.add(ground);
    // skid overlay plane
    const skGeo=new THREE.PlaneGeometry(this.skidWorld,this.skidWorld); skGeo.rotateX(-Math.PI/2);
    const skMat=new THREE.MeshBasicMaterial({map:this.skidTex,transparent:true,depthWrite:false});
    const sk=new THREE.Mesh(skGeo,skMat); sk.position.y=0.011; grp.add(sk);
    this.skidCtx.clearRect(0,0,1024,1024); this.skidTex.needsUpdate=true;
    // track surface ribbon
    const w=tk.width/2;
    const posL=[],posR=[],verts=[],idx=[];
    for(let i=0;i<center.length;i++){ const c=center[i]; const nx=-c.tz, nz=c.tx;
      verts.push(c.x+nx*w,0.014,c.z+nz*w); verts.push(c.x-nx*w,0.014,c.z-nz*w); }
    for(let i=0;i<center.length-1;i++){ const a=i*2; idx.push(a,a+1,a+2, a+1,a+3,a+2); }
    if(tk.loop){ const n=center.length; const a=(n-1)*2; idx.push(a,a+1,0, a+1,1,0); }
    const ribGeo=new THREE.BufferGeometry(); ribGeo.setAttribute("position",new THREE.Float32BufferAttribute(verts,3)); ribGeo.setIndex(idx); ribGeo.computeVertexNormals();
    const surfCol={ptile:0x14141c,carpet:0x201830,asphalt:0x15151a,concrete:0x24242c}[tk.surf]||0x18181f;
    const ribMat=new THREE.MeshStandardMaterial({color:surfCol,roughness:0.68,metalness:0.06,envMapIntensity:0.4});
    const rib=new THREE.Mesh(ribGeo,ribMat); rib.receiveShadow=true; rib.position.y=0.002; grp.add(rib);
    // edge lines (neon)
    this._edge(grp,center,w,0x00f0ff); this._edge(grp,center,-w,0xff2bd6);
    // clipping markers + zones for circuits
    this.clips=[]; this.zones=[];
    if(tk.kind==="circuit"){
      const n=center.length;
      for(let i=0;i<n;i+=Math.floor(n/6)){ const c=center[i]; const nx=-c.tz,nz=c.tx;
        const cx=c.x+nx*(w-0.3), cz=c.z+nz*(w-0.3);
        const m=new THREE.Mesh(new THREE.CylinderGeometry(0.12,0.12,0.02,16),new THREE.MeshStandardMaterial({color:0xb6ff3a,emissive:0x2a4000}));
        m.position.set(cx,0.02,cz); grp.add(m); this.clips.push({x:cx,z:cz});
        const ox=c.x-nx*(w-0.3), oz=c.z-nz*(w-0.3); this.zones.push({x:ox,z:oz});
      }
    }
    // environment props
    this._buildEnvProps(grp,tk);
    this.scene.add(grp); this.trackMesh=grp;
    // start pose
    const s0=center[0]; this.startPose={x:s0.x,z:s0.z,yaw:Math.atan2(s0.tz,s0.tx)};
    const s5=center[Math.min(6,center.length-1)]; this.aiStartPose={x:s5.x,z:s5.z,yaw:Math.atan2(s5.tz,s5.tx)};
  },
  _edge(grp,center,off,color){
    const pts=[]; for(const c of center){const nx=-c.tz,nz=c.tx;pts.push(new THREE.Vector3(c.x+nx*off,0.03,c.z+nz*off));}
    if(this.trackInfo.loop)pts.push(pts[0].clone());
    const geo=new THREE.BufferGeometry().setFromPoints(pts);
    const line=new THREE.Line(geo,new THREE.LineBasicMaterial({color})); grp.add(line);
  },
  _buildEnvProps(grp,tk){
    if(tk.env==="halle"||tk.env==="nacht"){
      // walls
      const wallMat=new THREE.MeshStandardMaterial({color:tk.env==="nacht"?0x0a0c16:0x14141f,roughness:1,side:THREE.BackSide});
      const room=new THREE.Mesh(new THREE.BoxGeometry(48,10,48),wallMat); room.position.y=5; grp.add(room);
      // neon strips
      for(let i=0;i<6;i++){ const c=i%2?0x00f0ff:0xff2bd6; const a=i/6*TAU;
        const strip=new THREE.Mesh(new THREE.BoxGeometry(10,0.1,0.1),new THREE.MeshBasicMaterial({color:c}));
        strip.position.set(Math.cos(a)*18,3.5+Math.sin(i)*1.5,Math.sin(a)*18); strip.rotation.y=-a; grp.add(strip);}
    } else {
      // trees (wald)
      const trunkMat=new THREE.MeshStandardMaterial({color:0x2a1d12,roughness:1});
      const leafMat=new THREE.MeshStandardMaterial({color:0x14301c,roughness:1});
      for(let i=0;i<30;i++){ const a=Math.random()*TAU, d=14+Math.random()*9;
        const tx=Math.cos(a)*d, tz=Math.sin(a)*d;
        const tr=new THREE.Mesh(new THREE.CylinderGeometry(0.1,0.14,1.2,6),trunkMat); tr.position.set(tx,0.6,tz);
        const lf=new THREE.Mesh(new THREE.ConeGeometry(0.7,1.6,7),leafMat); lf.position.set(tx,1.6,tz);
        if(this.renderer.shadowMap.enabled){tr.castShadow=true;lf.castShadow=true;} grp.add(tr);grp.add(lf);}
    }
  },
  _gridTex(color){
    const c=document.createElement("canvas"); c.width=c.height=256; const g=c.getContext("2d");
    g.fillStyle="#07070c"; g.fillRect(0,0,256,256);
    g.strokeStyle="#"+(color.toString(16).padStart(6,"0")); g.lineWidth=2;
    for(let i=0;i<=256;i+=32){g.beginPath();g.moveTo(i,0);g.lineTo(i,256);g.stroke();g.beginPath();g.moveTo(0,i);g.lineTo(256,i);g.stroke();}
    const t=new THREE.CanvasTexture(c); t.wrapS=t.wrapT=THREE.RepeatWrapping; t.repeat.set(12,12); return t;
  },
  _edgesFor(mesh,color,thr){
    try{ const eg=new THREE.EdgesGeometry(mesh.geometry, thr||24);
      const ln=new THREE.LineSegments(eg,new THREE.LineBasicMaterial({color:color||0x05060a,transparent:true,opacity:0.5}));
      ln.position.copy(mesh.position); ln.rotation.copy(mesh.rotation); ln.scale.copy(mesh.scale); return ln;
    }catch(e){return null;}
  },
  _wheel(rad,ww,rimColor){
    const g=new THREE.Group();
    const tireMat=new THREE.MeshStandardMaterial({color:0x0c0c10,roughness:0.92,metalness:0.0,flatShading:true,envMapIntensity:0.4});
    const sideMat=new THREE.MeshStandardMaterial({color:0x08080b,roughness:0.85});
    const rimMat=new THREE.MeshStandardMaterial({color:rimColor,roughness:0.22,metalness:0.92,flatShading:true,envMapIntensity:1.4});
    const hubMat=new THREE.MeshStandardMaterial({color:0x15151c,roughness:0.5,metalness:0.8});
    const tire=new THREE.Mesh(new THREE.CylinderGeometry(rad,rad,ww,20),tireMat); tire.rotation.x=Math.PI/2; tire.castShadow=true; g.add(tire);
    // dish barrel
    const barrel=new THREE.Mesh(new THREE.CylinderGeometry(rad*0.74,rad*0.70,ww*0.96,20),sideMat); barrel.rotation.x=Math.PI/2; g.add(barrel);
    // outer lip ring
    const lip=new THREE.Mesh(new THREE.TorusGeometry(rad*0.72,rad*0.055,8,22),rimMat); lip.position.z=ww*0.5; g.add(lip);
    // hub
    const hub=new THREE.Mesh(new THREE.CylinderGeometry(rad*0.2,rad*0.2,ww*1.02,12),hubMat); hub.rotation.x=Math.PI/2; g.add(hub);
    // spokes (multi-spoke)
    const N=6;
    for(let i=0;i<N;i++){ const sp=new THREE.Mesh(new THREE.BoxGeometry(rad*0.62,0.004,ww*0.5),rimMat);
      sp.position.set(0,0,ww*0.22); sp.rotation.z=i/N*TAU; sp.position.x=Math.cos(i/N*TAU)*rad*0.34; sp.position.y=Math.sin(i/N*TAU)*rad*0.34; g.add(sp); }
    return g;
  },
  buildCar(cfg,isAI){
    const b=cfg.body, paint=isAI?{body:"#00f0ff",roof:"#0a0f14",rim:"#ff2bd6"}:cfg.paint;
    const grp=new THREE.Group(); const edges=new THREE.Group(); grp.add(edges);
    const L=b.L, W=b.W, H=b.H, y0=0.030;
    const shadowOn=this.renderer.shadowMap.enabled;
    const paintMat=(c,rough,met)=>{
      if(S.settings.gloss) return new THREE.MeshPhysicalMaterial({color:c,roughness:rough==null?0.42:rough,metalness:met==null?0.28:met,flatShading:true,envMapIntensity:0.6,clearcoat:0.6,clearcoatRoughness:0.32});
      return new THREE.MeshStandardMaterial({color:c,roughness:rough==null?0.46:rough,metalness:met==null?0.3:met,flatShading:true,envMapIntensity:0.6});
    };
    const bodyMat=paintMat(paint.body); const roofMat=paintMat(paint.body,0.4,0.4);
    const trimMat=new THREE.MeshStandardMaterial({color:0x0c0d12,roughness:0.55,metalness:0.4,flatShading:true});
    const carbMat=new THREE.MeshStandardMaterial({color:0x101016,roughness:0.42,metalness:0.5,flatShading:true,envMapIntensity:0.9});
    const glassMat=new THREE.MeshStandardMaterial({color:0x0a1420,roughness:0.08,metalness:0.1,transparent:true,opacity:0.6,envMapIntensity:1.6});
    const add=(mesh,edge,ecol)=>{ grp.add(mesh); if(edge!==false){const e=this._edgesFor(mesh,ecol);if(e)edges.add(e);} return mesh; };

    // chassis
    const chassis=new THREE.Mesh(new THREE.BoxGeometry(L*0.9,0.016,W*0.7),carbMat); chassis.position.y=y0; grp.add(chassis);
    // ---- body from per-model extruded side profile (crisp low-poly silhouette) ----
    const prof=bodyProfile(b), PP=prof.pts;
    const shape=new THREE.Shape(); shape.moveTo(PP[0][0]*L,PP[0][1]*H);
    for(let i=1;i<PP.length;i++)shape.lineTo(PP[i][0]*L,PP[i][1]*H); shape.closePath();
    const bodyW=W*0.9;
    const exGeo=new THREE.ExtrudeGeometry(shape,{depth:bodyW,bevelEnabled:true,bevelThickness:0.005,bevelSize:0.005,bevelSegments:1,steps:1});
    exGeo.translate(0,0,-bodyW/2);
    const body=new THREE.Mesh(exGeo,bodyMat); body.position.y=y0; body.castShadow=shadowOn; grp.add(body);
    { const be=this._edgesFor(body,0x05060a,32); if(be){be.position.y=y0; edges.add(be);} }
    // roof accent strip
    const cl=new THREE.Mesh(new THREE.BoxGeometry(L*0.16,0.006,bodyW*0.5),roofMat); cl.position.set(-L*0.16,y0+H*prof.roofY*0.995,0); grp.add(cl);
    // front splitter
    const splitter=new THREE.Mesh(new THREE.BoxGeometry(L*0.12,0.012,W*1.0),carbMat); splitter.position.set(L*0.47,y0+0.006,0); grp.add(splitter);
    // rear diffuser (finned)
    for(let i=-2;i<=2;i++){ const fin=new THREE.Mesh(new THREE.BoxGeometry(L*0.08,0.03,0.012),carbMat); fin.position.set(-L*0.49,y0+0.02,i*W*0.14); grp.add(fin); }
    // ---- glass panels from profile (proud of body surface) ----
    const glassW=bodyW*0.82;
    const panel=(seg,w,proud)=>{ const ax=seg[0][0]*L,ay=seg[0][1]*H,bx=seg[1][0]*L,by=seg[1][1]*H;
      const dx=bx-ax,dy=by-ay,len=Math.hypot(dx,dy),ang=Math.atan2(dy,dx),nx=-dy/len,ny=dx/len;
      const m=new THREE.Mesh(new THREE.BoxGeometry(len*0.95,0.005,w),glassMat);
      m.position.set((ax+bx)/2+nx*proud, y0+(ay+by)/2+ny*proud, 0); m.rotation.z=ang; grp.add(m); return m; };
    panel(prof.ws,glassW,0.008); panel(prof.rg,glassW,0.008);
    for(const s of[-1,1]){ const sw=new THREE.Mesh(new THREE.BoxGeometry(L*prof.side.len,H*0.2,0.004),glassMat); sw.position.set(L*prof.side.cx,y0+H*prof.side.y,s*bodyW*0.5); grp.add(sw); }
    // ---- subtle wheel-arch lips + side skirts ----
    { const wbh=cfg.wheelbase/2, twh=cfg.trackW/2;
      for(const sx of[1,-1]) for(const sz of[1,-1]){
        const fl=new THREE.Mesh(new THREE.BoxGeometry(L*0.17,H*0.1,0.016),trimMat);
        fl.position.set(sx*wbh,y0+H*0.24,sz*(twh+0.003)); grp.add(fl); } }
    for(const s of[-1,1]){ const skirt=new THREE.Mesh(new THREE.BoxGeometry(L*0.52,H*0.07,0.012),carbMat); skirt.position.set(0,y0+H*0.05,s*W*0.44); grp.add(skirt); }
    // mirrors
    for(const s of[-1,1]){ const stalk=new THREE.Mesh(new THREE.BoxGeometry(0.012,0.012,0.03),trimMat); stalk.position.set(L*0.08,y0+H*0.6,s*W*0.4); grp.add(stalk);
      const mir=new THREE.Mesh(new THREE.BoxGeometry(0.03,0.02,0.015),bodyMat); mir.position.set(L*0.08,y0+H*0.62,s*W*0.46); grp.add(mir); }
    // ---- lights ----
    const hl=new THREE.MeshStandardMaterial({color:0xbfe0ff,emissive:0xa9d6ff,emissiveIntensity:0.7});
    const tl=new THREE.MeshStandardMaterial({color:0xff2a44,emissive:0xff1830,emissiveIntensity:1.1});
    for(const s of[-1,1]){
      const f=new THREE.Mesh(new THREE.BoxGeometry(0.016,0.022,0.034),hl); f.position.set(L*0.5,y0+H*0.28,s*W*0.33); grp.add(f);
      const r=new THREE.Mesh(new THREE.BoxGeometry(0.018,0.03,0.055),tl); r.position.set(-L*0.51,y0+H*0.38,s*W*0.3); grp.add(r);
    }
    const rbar=new THREE.Mesh(new THREE.BoxGeometry(0.014,0.016,W*0.46),tl); rbar.position.set(-L*0.51,y0+H*0.44,0); grp.add(rbar);
    // ---- wing ----
    this._wing(grp,cfg,carbMat,L,W,H,y0);
    // ---- wheels ----
    grp.userData.wheels=[];
    const wb=cfg.wheelbase/2, tw=cfg.trackW/2, rad=0.034, ww=0.026;
    const wpos=[[wb,tw],[wb,-tw],[-wb,tw],[-wb,-tw]];
    for(let i=0;i<4;i++){ const wheel=this._wheel(rad,ww,paint.rim);
      wheel.position.set(wpos[i][0],rad,wpos[i][1]); grp.add(wheel);
      grp.userData.wheels.push({grp:wheel,front:i<2}); }
    // body post clips (RC detail)
    for(const p of[[L*0.34,W*0.3],[L*0.34,-W*0.3],[-L*0.36,W*0.3],[-L*0.36,-W*0.3]]){
      const clip=new THREE.Mesh(new THREE.CylinderGeometry(0.005,0.005,0.03,6),new THREE.MeshStandardMaterial({color:0xb6ff3a,emissive:0x121800})); clip.position.set(p[0],y0+H*0.56,p[1]); grp.add(clip); }
    // ---- contact shadow (fake AO blob under car) ----
    if(S.settings.smoke||S.settings.shadows){ const cs=new THREE.Mesh(new THREE.PlaneGeometry(L*1.25,W*1.5),
        new THREE.MeshBasicMaterial({map:this._contactTex(),transparent:true,opacity:0.5,depthWrite:false}));
      cs.rotation.x=-Math.PI/2; cs.position.y=0.006; grp.add(cs); grp.userData.contact=cs; }
    grp.userData.H=H;
    return grp;
  },
  _contactTex(){
    if(this._ctex)return this._ctex;
    const c=document.createElement("canvas"); c.width=c.height=128; const g=c.getContext("2d");
    const grd=g.createRadialGradient(64,64,6,64,64,62); grd.addColorStop(0,"rgba(0,0,0,.85)"); grd.addColorStop(.55,"rgba(0,0,0,.4)"); grd.addColorStop(1,"rgba(0,0,0,0)");
    g.fillStyle=grd; g.fillRect(0,0,128,128); this._ctex=new THREE.CanvasTexture(c); return this._ctex;
  },
  _wing(grp,cfg,mat,L,W,H,y0){
    const wmat=new THREE.MeshStandardMaterial({color:0x101016,roughness:0.4,metalness:0.6,flatShading:true,envMapIntensity:0.9});
    const style=cfg.body.wing;
    if(style==="lip"){ const w=new THREE.Mesh(new THREE.BoxGeometry(L*0.09,0.012,W*0.92),wmat); w.position.set(-L*0.48,y0+H*0.42,0); w.rotation.z=0.08; grp.add(w); return; }
    if(style==="ducktail"){ const w=new THREE.Mesh(new THREE.BoxGeometry(L*0.14,0.05,W*0.86),wmat); w.position.set(-L*0.4,y0+H*0.56,0); w.rotation.z=0.22; grp.add(w); return; }
    const chord=style==="bigwing"?0.06:0.045, span=W*1.02, hgt=style==="swan"?H*1.2:H*1.02;
    const plane=new THREE.Mesh(new THREE.BoxGeometry(chord,0.012,span),wmat); plane.position.set(-L*0.48,y0+hgt,0); plane.rotation.z=0.2; grp.add(plane);
    // endplates
    for(const s of[-1,1]){ const ep=new THREE.Mesh(new THREE.BoxGeometry(chord*1.3,0.05,0.01),wmat); ep.position.set(-L*0.48,y0+hgt,s*span*0.5); grp.add(ep); }
    // swan-neck struts (from below, up behind trailing edge)
    for(const s of[-1,1]){ const strut=new THREE.Mesh(new THREE.BoxGeometry(0.012,hgt-H*0.46,0.012),wmat);
      strut.position.set(-L*(style==="swan"?0.44:0.48),y0+(hgt+H*0.46)/2,s*W*0.32); grp.add(strut); }
  },
  setCarVisual(mesh,veh){
    mesh.position.set(veh.x,0,veh.z); mesh.rotation.y=-veh.yaw;
    // roll/pitch feel
    const roll=clamp(-veh.r*veh.speed*0.02,-0.12,0.12);
    const pitch=clamp(veh._lastAx*0.01,-0.06,0.06);
    mesh.rotation.z=roll; mesh.rotation.x=pitch;
    // wheels: steer front + spin
    for(const w of mesh.userData.wheels){ if(w.front)w.grp.rotation.y=veh.steer;
      w.grp.children[0].rotation.y+=veh.speed*0.4; }
  },
  updateCamera(veh,dt){
    const mode=S.settings.camera; const cs=Math.cos(veh.yaw),sn=Math.sin(veh.yaw);
    let desired=new THREE.Vector3(), look=new THREE.Vector3(veh.x,0.1,veh.z);
    if(mode==="top"){ desired.set(veh.x,9,veh.z+0.01); look.set(veh.x,0,veh.z); }
    else if(mode==="hood"){ desired.set(veh.x+cs*0.12,0.14,veh.z+sn*0.12); look.set(veh.x+cs*3,0.1,veh.z+sn*3); }
    else { const dist=mode==="near"?0.65:1.15, hgt=mode==="near"?0.28:0.42;
      // trail behind velocity-ish / heading
      const bx=veh.x-cs*dist, bz=veh.z-sn*dist;
      desired.set(bx,hgt,bz); look.set(veh.x+cs*0.8,0.08,veh.z+sn*0.8); }
    const k=mode==="top"?12:7;
    this.camPos.lerp(desired,clamp(k*dt,0,1)); this.camLook.lerp(look,clamp(k*dt,0,1));
    this.camera.position.copy(this.camPos); this.camera.lookAt(this.camLook);
  },
  render(){ if(this._skidDirty){this.skidTex.needsUpdate=true;this._skidDirty=false;} this.renderer.render(this.scene,this.camera); }
};

/* ============================================================
   TANDEM AI + JUDGING
   ============================================================ */
const AI={
  veh:null, target:0, mode:"chase",
  reset(cfg){ this.veh=new Vehicle(cfg,true); this.veh.gyroGainCur=0.8; this.target=0; },
  drive(dt,center,player){
    const v=this.veh; if(!center)return {steer:0,throttle:0,brake:0,handbrake:0};
    // find nearest + lookahead
    let best=0,bd=1e9; for(let i=0;i<center.length;i++){const c=center[i];const d=(c.x-v.x)**2+(c.z-v.z)**2;if(d<bd){bd=d;best=i;}}
    const look=center[(best+6)%center.length];
    const ang=Math.atan2(look.z-v.z,look.x-v.x);
    let da=ang-v.yaw; while(da>Math.PI)da-=TAU; while(da<-Math.PI)da+=TAU;
    let steer=clamp(da*1.4,-1,1);
    let throttle=clamp(0.55+0.4*(1-Math.abs(da)),0,1);
    let handbrake=0;
    if(Math.abs(da)>0.5&&v.speed>4){handbrake=1;throttle=0.6;}
    // chase: keep gap to player
    if(this.mode==="chase"&&player){ const gap=Math.hypot(player.x-v.x,player.z-v.z);
      if(gap>2.5)throttle=1; else if(gap<1.0)throttle*=0.6; }
    return {steer,throttle,brake:0,handbrake};
  }
};
const Judge={
  score:0, combo:1, driftTime:0, lastAngle:0, proximity:0, line:0,
  reset(){this.score=0;this.combo=1;this.driftTime=0;this.proximity=0;this.line=0;},
  update(dt,player,center,aiVeh,tandem){
    const ang=player.driftAngleDeg(); const spd=player.speed;
    const drifting = ang>12 && spd>2.5 && player.handbrake<1;
    if(drifting){ this.driftTime+=dt;
      const anglePts = clamp(ang/45,0,1); // best around 40°
      const speedPts = clamp(spd/12,0,1);
      let add=(anglePts*0.6+speedPts*0.4)*120*dt*this.combo;
      // line bonus: near clips
      let near=1e9; for(const c of (R.clips||[])){const d=Math.hypot(c.x-player.x,c.z-player.z);if(d<near)near=d;}
      if(near<0.8){ add*=1.5; this.line=1; } else this.line=0;
      // tandem proximity
      if(tandem&&aiVeh){ const gap=Math.hypot(aiVeh.x-player.x,aiVeh.z-player.z);
        this.proximity=clamp(1.5/(gap+0.3),0,1); if(gap<1.6)add*=(1+this.proximity*0.8); }
      this.score+=add;
      this.combo=clamp(this.combo+dt*0.4,1,6);
    } else {
      if(this.driftTime>0.4){} this.driftTime=0; this.combo=lerp(this.combo,1,clamp(dt*2,0,1));
    }
    this.lastAngle=ang;
  }
};

/* ============================================================
   GAME CONTROLLER
   ============================================================ */
const Game={
  state:"menu", mode:"free", track:null, cfg:null, veh:null,
  running:false, paused:false, tandem:false, timeLeft:0, raceTime:0,
  acc:0, lastT:0,
  startRun(mode,trackId){
    this.mode=mode; this.track=trackById(trackId);
    this.cfg=buildCarConfig(S.car);
    R.setEnv(this.track.env); R.buildTrack(this.track);
    this.veh=new Vehicle(this.cfg); this.veh.gyroGainCur=S.settings.gyroDefault/100;
    this.veh.reset(R.startPose.x,R.startPose.z,R.startPose.yaw);
    if(R.carMesh){R.scene.remove(R.carMesh);} R.carMesh=R.buildCar(this.cfg,false); R.scene.add(R.carMesh);
    this.tandem=(mode==="tandem"||mode==="career");
    if(R.aiMesh){R.scene.remove(R.aiMesh);R.aiMesh=null;}
    if(this.tandem){ const aiCfg=buildCarConfig(S.car); AI.reset(aiCfg); AI.mode=(mode==="career")?"chase":"chase";
      AI.veh.reset(R.aiStartPose.x,R.aiStartPose.z,R.aiStartPose.yaw);
      R.aiMesh=R.buildCar(aiCfg,true); R.scene.add(R.aiMesh); }
    Judge.reset();
    R.camPos.set(R.startPose.x-1,0.5,R.startPose.z); R.camLook.set(R.startPose.x,0,R.startPose.z);
    this.timeLeft=(mode==="tandem")?60:(mode==="career")?75:0; this.raceTime=0;
    this.paused=false; this.running=true; this.state="play";
    showScreen(null); $("hud").classList.add("on");
    $("hchase").classList.toggle("hidden",!this.tandem);
    Audio2.init(); Audio2.resume();
    this.countdown(3);
    if(S.settings.keepAwake)requestWake();
  },
  countdown(n){ this._cdLock=true; const msg=$("hmsg"),big=$("hmsgbig"),small=$("hmsgsmall");
    msg.classList.remove("hidden"); small.textContent=this.mode==="tandem"?"TANDEM BATTLE":"";
    const tick=(k)=>{ if(k>0){big.textContent=k;big.style.color="#fff";Input.rumble(0.2,0.2,80);setTimeout(()=>tick(k-1),700);}
      else{big.textContent="LOS!";big.style.color="var(--lime)";Input.rumble(0.5,0.5,180);setTimeout(()=>{msg.classList.add("hidden");this._cdLock=false;},600);} };
    tick(n);
  },
  resetCar(){ if(!this.veh)return; // put back on nearest centerline
    let best=0,bd=1e9; const c=R.center; for(let i=0;i<c.length;i++){const d=(c[i].x-this.veh.x)**2+(c[i].z-this.veh.z)**2;if(d<bd){bd=d;best=i;}}
    const p=c[best]; this.veh.reset(p.x,p.z,Math.atan2(p.tz,p.tx)); toast("Auto zurückgesetzt");
  },
  cycleCamera(){ const modes=["chase","near","top","hood"]; let i=modes.indexOf(S.settings.camera); S.settings.camera=modes[(i+1)%modes.length]; save(); toast("Kamera: "+S.settings.camera.toUpperCase()); },
  togglePause(){ if(this.state!=="play"&&this.state!=="paused")return;
    this.paused=!this.paused;
    if(this.paused){this.state="paused";showScreen("pause");$("pauseinfo").innerHTML="v"+VERSION+"<br>"+this.track.name;Audio2.silence();}
    else{this.state="play";showScreen(null);$("hud").classList.add("on");Audio2.resume();}
  },
  endRun(){ this.running=false; this.state="result"; $("hud").classList.remove("on"); Audio2.silence(); releaseWake();
    const sc=Math.round(Judge.score); const best=S.best[this.track.id]||0; const isPB=sc>best;
    if(isPB){S.best[this.track.id]=sc;}
    const reward=Math.round(sc/10); S.credits+=reward;
    if(this.mode==="career"){ S.career.rank++; S.career.wins++; }
    save();
    showScreen("result");
    $("resTitle").textContent=this.mode==="tandem"?"BATTLE VORBEI":"LAUF VORBEI";
    $("resBody").innerHTML=
      `<div class="set"><div class="lab"><b>Punkte</b></div><div class="val mono">${sc}</div></div>`+
      `<div class="set"><div class="lab"><b>Bestwert ${this.track.name}</b></div><div class="val mono">${Math.max(sc,best)} ${isPB?'🏆':''}</div></div>`+
      `<div class="set"><div class="lab"><b>Max Winkel</b></div><div class="val mono">${Math.round(Judge.lastAngle)}°</div></div>`+
      `<div class="set"><div class="lab"><b>Credits +</b></div><div class="val mono">${reward}</div></div>`;
  },
  loop(now){
    requestAnimationFrame((t)=>Game.loop(t));
    const dt0=Math.min(0.05,(now-(this.lastT||now))/1000); this.lastT=now;
    Input.update();
    if(this.running&&!this.paused&&!this._cdLock){
      // fixed-step physics
      this.acc+=dt0; const h=1/180; let steps=0;
      const inp={steer:Input.steer,throttle:Input.throttle,brake:Input.brake,handbrake:Input.handbrake};
      while(this.acc>=h&&steps<8){ this.veh.gyroGainCur=S.settings.gyroDefault/100;
        this.veh.step(h,inp,this.track.surf);
        if(this.tandem&&AI.veh){ const ai=AI.drive(h,R.center,this.veh); AI.veh.step(h,ai,this.track.surf); }
        this.acc-=h; steps++; }
      this.raceTime+=dt0;
      if(this.timeLeft>0){ this.timeLeft-=dt0; if(this.timeLeft<=0){this.timeLeft=0;this.endRun();} }
      Judge.update(dt0,this.veh,R.center,this.tandem?AI.veh:null,this.tandem);
      // effects
      const rearDrift=Math.abs(this.veh.slipRear);
      if(rearDrift>0.3&&this.veh.speed>2){ const cs=Math.cos(this.veh.yaw),sn=Math.sin(this.veh.yaw);
        const rx=this.veh.x-cs*this.cfg.wheelbase*0.5, rz=this.veh.z-sn*this.cfg.wheelbase*0.5;
        R.addSkid(rx+ (this.cfg.trackW*0.5)*-sn, rz+(this.cfg.trackW*0.5)*cs, rearDrift);
        R.addSkid(rx- (this.cfg.trackW*0.5)*-sn, rz-(this.cfg.trackW*0.5)*cs, rearDrift);
        R.spawnSmoke(rx,rz,clamp(rearDrift*0.6,0,0.8));
        if(rearDrift>0.6)Input.rumble(clamp(rearDrift*0.4,0,0.6),0.2,40);
      }
      Audio2.update(this.veh.rpm*0.6+this.veh.throttle*0.4,this.veh.throttle*0.7+this.veh.rpm*0.3,clamp(rearDrift,0,1),this.veh.speed);
      updateHUD();
    }
    // visuals
    if(R.carMesh&&this.veh)R.setCarVisual(R.carMesh,this.veh);
    if(R.aiMesh&&AI.veh)R.setCarVisual(R.aiMesh,AI.veh);
    if(this.veh && (this.state==="play"||this.state==="paused"))R.updateCamera(this.veh,dt0);
    R.updateSmoke(dt0);
    R.render();
  }
};

/* HUD */
function updateHUD(){
  const v=Game.veh; if(!v)return;
  $("hscore").textContent=Math.round(Judge.score);
  $("hspd").textContent=Math.round(v.scaleSpeed);
  const ang=v.driftAngleDeg();
  const bar=$("hangle"); const pct=clamp(ang/60,0,1)*50; const side=v.beta<0?-1:1;
  bar.style.left=side<0?(50-pct)+"%":"50%"; bar.style.width=pct+"%";
  bar.style.background=ang>12?"linear-gradient(90deg,var(--cya),var(--lime))":"#39414f";
  $("hgyro").textContent=Math.round(S.settings.gyroDefault);
  const combo=$("hcombo"); combo.textContent=Judge.combo>1.1?("COMBO x"+Judge.combo.toFixed(1)):"";
  if(Game.tandem){ const gap=AI.veh?Math.hypot(AI.veh.x-v.x,AI.veh.z-v.z):0;
    $("hchase").textContent=(Game.timeLeft>0?Math.ceil(Game.timeLeft)+"s · ":"")+"GAP "+gap.toFixed(1)+"m"; }
  else if(Game.timeLeft>0){ $("hchase").classList.remove("hidden"); $("hchase").textContent=Math.ceil(Game.timeLeft)+"s"; }
}

/* ============================================================
   WAKE LOCK
   ============================================================ */
let wakeLock=null;
async function requestWake(){ try{ if("wakeLock" in navigator){wakeLock=await navigator.wakeLock.request("screen");} }catch(e){} }
function releaseWake(){ try{ if(wakeLock){wakeLock.release();wakeLock=null;} }catch(e){} }

/* ============================================================
   UPDATE CHECK
   ============================================================ */
async function checkUpdate(manual){
  try{
    const r=await fetch(UPDATE_URL,{cache:"no-store"});
    if(!r.ok)throw 0; const j=await r.json();
    const latest=(/\d+\.\d+\.\d+/.exec(j.name||"")||[""])[0];
    if(latest&&cmpVer(latest,VERSION)>0){
      toast(`🆕 Update verfügbar: v${latest}`,4000);
      // Android bekommt direkt die APK, das Windows-Programm das Setup, der Browser die Release-Seite
      const art=window.AndroidBridge?/\.apk$/i:(location.hostname==="127.0.0.1"||location.hostname==="localhost")?/\.exe$/i:null;
      const datei=art&&(j.assets||[]).find(a=>art.test(a.name));
      showUpdateBanner(latest,datei?datei.browser_download_url:DOWNLOAD_PAGE,"");
    } else if(manual){ toast("✓ Aktuell (v"+VERSION+")"); }
  }catch(e){ if(manual)toast("Kein Update-Server erreichbar"); }
}
function cmpVer(a,b){const pa=a.split(".").map(Number),pb=b.split(".").map(Number);for(let i=0;i<3;i++){if((pa[i]||0)>(pb[i]||0))return 1;if((pa[i]||0)<(pb[i]||0))return -1;}return 0;}
function showUpdateBanner(ver,url,notes){
  const m=$("mainmenu"); if($("updbanner"))return;
  const b=el("button","mbtn primary","<span class='k'>🆕 UPDATE v"+ver+"</span><span class='d'>"+(notes||"Jetzt herunterladen")+"</span>");
  b.id="updbanner"; b.onclick=()=>{ if(window.AndroidBridge&&AndroidBridge.openUrl)AndroidBridge.openUrl(url); else window.open(url,"_blank"); };
  m.prepend(b);
}

/* ============================================================
   SCREENS / NAVIGATION
   ============================================================ */
const SCREENS=["menu","select","garage","settings","controls","help","pause","result"];
function showScreen(id){
  SCREENS.forEach(s=>{const e=$(s);if(e)e.classList.toggle("hidden",s!==id);});
  if(id==="menu"){$("hud").classList.remove("on");Game.state="menu";}
}
let selMode="free", selTrack="arena";
function openSelect(mode){
  selMode=mode; Game.state="select";
  $("seltitle").textContent=mode==="tandem"?"TANDEM BATTLE":mode==="career"?"PRO-SERIE":"FAHREN";
  const tg=$("trackgrid"); tg.innerHTML="";
  const tracks=mode==="free"?TRACKS:TRACKS.filter(t=>t.kind==="circuit");
  if(mode==="free"&&!tracks.find(t=>t.id===selTrack))selTrack="donut";
  tracks.forEach(t=>{ const tile=el("div","tile"+(t.id===selTrack?" on":""),`<div class="t">${t.name}</div><div class="s">${t.desc}</div>`);
    tile.onclick=()=>{selTrack=t.id;openSelect(mode);}; tg.appendChild(tile); });
  const mc=$("modecard"), mg=$("modegrid");
  if(mode==="free"){ mc.classList.remove("hidden"); mg.innerHTML="";
    [["free","FREEFAHRT","Ohne Zeit, frei üben"],["time","ZEIT-ATTACK","60s Punkte sammeln"]].forEach(([k,n,d])=>{
      const tile=el("div","tile"+(selSub===k?" on":""),`<div class="t">${n}</div><div class="s">${d}</div>`);
      tile.onclick=()=>{selSub=k;openSelect(mode);}; mg.appendChild(tile); });
  } else mc.classList.add("hidden");
  showScreen("select");
}
let selSub="free";

/* ---- GARAGE ---- */
let garageTab="car";
function openGarage(){ Game.state="garage"; renderGarage(); showScreen("garage"); $("creditlabel").textContent=S.credits; }
function renderGarage(){
  const tabs=$("garagetabs"); tabs.innerHTML="";
  const T=[["car","AUTO"],["paint","LACK"],...PART_ORDER.map(k=>[k,PART_LABEL[k]])];
  T.forEach(([k,n])=>{const b=el("button","ptab"+(garageTab===k?" on":""),n);b.onclick=()=>{garageTab=k;renderGarage();};tabs.appendChild(b);});
  const body=$("garagebody"); body.innerHTML="";
  if(garageTab==="car"){
    const card=el("div","card"); card.innerHTML="<h3>KAROSSERIE</h3>"; const g=el("div","grid");
    BODIES.forEach(b=>{ const on=S.car===b.id; const tile=el("div","tile"+(on?" on":""),`<div class="t">${b.name}</div><div class="s">${b.cls}</div>`);
      tile.onclick=()=>{S.car=b.id;save();renderGarage();rebuildPreviewCar();}; g.appendChild(tile); });
    card.appendChild(g); body.appendChild(card);
  } else if(garageTab==="paint"){
    const p=carPaint(S.car); const card=el("div","card"); card.innerHTML="<h3>LACKIERUNG</h3>";
    [["body","Karosserie"],["roof","Dach"],["rim","Felgen"]].forEach(([k,lab])=>{
      const row=el("div","set"); row.innerHTML=`<div class="lab"><b>${lab}</b></div>`;
      const inp=el("input"); inp.type="color"; inp.value=p[k]; inp.style.cssText="width:48px;height:32px;border:none;background:none";
      inp.oninput=()=>{p[k]=inp.value;save();rebuildPreviewCar();}; row.appendChild(inp); card.appendChild(row); });
    const presets=el("div","row"); presets.style.marginTop="8px";
    [["#ff2bd6","#0d0d16","#00f0ff"],["#00f0ff","#07070c","#b6ff3a"],["#b6ff3a","#101010","#ff2bd6"],["#ffffff","#222","#ff3344"]].forEach(c=>{
      const b=el("button","ghost","●"); b.style.color=c[0]; b.onclick=()=>{p.body=c[0];p.roof=c[1];p.rim=c[2];save();renderGarage();rebuildPreviewCar();}; presets.appendChild(b);});
    card.appendChild(presets); body.appendChild(card);
  } else {
    const cat=garageTab; const lo=carLoadout(S.car);
    const card=el("div","card"); card.innerHTML="<h3>"+PART_LABEL[cat]+"</h3>"; const g=el("div","grid");
    PARTS[cat].forEach(p=>{ const owned=p.price===0||(S.ownedParts&&S.ownedParts[p.id]); const on=lo[cat]===p.id;
      const tile=el("div","tile"+(on?" on":""),`<div class="t">${p.name}</div><div class="s">${p.price===0?"Standard":(owned?"Im Besitz":p.price+" Cr")}</div>`);
      tile.onclick=()=>{ if(owned){lo[cat]=p.id;save();renderGarage();rebuildPreviewCar();}
        else if(S.credits>=p.price){S.credits-=p.price;S.ownedParts=S.ownedParts||{};S.ownedParts[p.id]=1;lo[cat]=p.id;save();renderGarage();$("creditlabel").textContent=S.credits;toast("Gekauft: "+p.name);rebuildPreviewCar();}
        else toast("Nicht genug Credits ("+p.price+")"); };
      g.appendChild(tile); });
    card.appendChild(g); body.appendChild(card);
    // stat preview
    const cfg=buildCarConfig(S.car); const sc=el("div","card");
    sc.innerHTML=`<h3>WERTE</h3>
      ${statRow("Topspeed",cfg.topSpeed/22)}
      ${statRow("Antrieb",cfg.maxForce/20)}
      ${statRow("Grip",cfg.muBase/2.2)}
      ${statRow("Lenkwinkel",cfg.maxSteer*DEG/70)}
      ${statRow("Gyro",cfg.gyroGain/1.3)}`;
    body.appendChild(sc);
  }
}
function statRow(lab,v){ v=clamp(v,0,1); return `<div class="set"><div class="lab"><b>${lab}</b></div><div class="axbar" style="max-width:150px"><u style="position:absolute;left:0;top:0;bottom:0;background:linear-gradient(90deg,var(--mag),var(--cya));width:${Math.round(v*100)}%"></u></div></div>`; }
function rebuildPreviewCar(){ if(Game.state==="play")return; }

/* ---- SETTINGS ---- */
let setTab="grafik";
function openSettings(){ Game.state="settings"; renderSettings(); showScreen("settings"); }
function renderSettings(){
  const tabs=$("settabs"); tabs.innerHTML="";
  [["grafik","GRAFIK"],["audio","AUDIO"],["steuerung","FAHRHILFEN"],["system","SYSTEM"]].forEach(([k,n])=>{
    const b=el("button","ptab"+(setTab===k?" on":""),n);b.onclick=()=>{setTab=k;renderSettings();};tabs.appendChild(b);});
  const body=$("setbody"); body.innerHTML=""; const st=S.settings;
  const card=el("div","card"); body.appendChild(card);
  const seg=(label,opts,cur,fn)=>{ const row=el("div","set"); row.innerHTML=`<div class="lab"><b>${label}</b></div>`;
    const s=el("div","seg"); opts.forEach(([v,n])=>{const b=el("button",cur===v?"on":"",n);b.onclick=()=>{fn(v);save();renderSettings();applyGfx();};s.appendChild(b);}); row.appendChild(s); return row; };
  const sw=(label,sub,cur,fn)=>{ const row=el("div","set"); row.innerHTML=`<div class="lab"><b>${label}</b>${sub?`<small>${sub}</small>`:""}</div>`;
    const s=el("div","sw"+(cur?" on":"")); s.onclick=()=>{fn(!cur);save();renderSettings();applyGfx();}; row.appendChild(s); return row; };
  const sl=(label,min,max,step,cur,unit,fn)=>{ const row=el("div","set"); row.innerHTML=`<div class="lab"><b>${label}</b></div>`;
    const i=el("input");i.type="range";i.min=min;i.max=max;i.step=step;i.value=cur; const val=el("div","val mono",fmt(cur,unit));
    i.oninput=()=>{fn(parseFloat(i.value));val.textContent=fmt(parseFloat(i.value),unit);save();}; row.appendChild(i);row.appendChild(val); return row; };
  const fmt=(v,u)=>u==="%"?Math.round(v*100)+"%":u==="°"?Math.round(v)+"°":(u?v+u:v);
  if(setTab==="grafik"){
    card.innerHTML="<h3>GRAFIK</h3>";
    card.appendChild(seg("Qualität",[["niedrig","Niedrig"],["mittel","Mittel"],["hoch","Hoch"]],st.gfx,v=>st.gfx=v));
    card.appendChild(sw("Schatten","",st.shadows,v=>st.shadows=v));
    card.appendChild(sw("Reifenrauch","",st.smoke,v=>st.smoke=v));
    card.appendChild(sw("Driftspuren","",st.skid,v=>st.skid=v));
    card.appendChild(sw("Lack-Glanz","Clearcoat-Reflexion",st.gloss,v=>st.gloss=v));
    card.appendChild(seg("Kamera",[["chase","Chase"],["near","Nah"],["top","Top"],["hood","Haube"]],st.camera,v=>st.camera=v));
  } else if(setTab==="audio"){
    card.innerHTML="<h3>AUDIO</h3>";
    card.appendChild(sw("Ton an","",st.audio,v=>{st.audio=v;if(v)Audio2.init();}));
    card.appendChild(sl("Master",0,1,0.05,st.master,"%",v=>st.master=v));
    card.appendChild(sl("Motor",0,1,0.05,st.engineVol,"%",v=>st.engineVol=v));
    card.appendChild(sl("Reifen",0,1,0.05,st.tireVol,"%",v=>st.tireVol=v));
    card.appendChild(sw("Applaus","Standard aus",st.applause,v=>st.applause=v));
  } else if(setTab==="steuerung"){
    card.innerHTML="<h3>FAHRHILFEN</h3>";
    card.appendChild(sl("Gyro-Gain",0,100,1,st.gyroDefault,"%",v=>st.gyroDefault=v));
    card.appendChild(sl("Lenkgeschwindigkeit",0.4,1.6,0.05,st.steerSpeed,"",v=>st.steerSpeed=v));
    card.appendChild(sw("Vibration / FFB","",st.vibration,v=>st.vibration=v));
    card.appendChild(sw("Touch: Gas invertieren","",st.touchInvertGas,v=>st.touchInvertGas=v));
    const hint=el("div","card"); hint.innerHTML='<small class="hint">Lenkrad & Pedale kalibrierst du im Menü unter <b>STEUERUNG</b>.</small>'; body.appendChild(hint);
  } else {
    card.innerHTML="<h3>SYSTEM</h3>";
    card.appendChild(sw("Display anlassen","Wake Lock",st.keepAwake,v=>st.keepAwake=v));
    const info=el("div","card"); info.innerHTML=`<h3>VERSION</h3>
      <table class="tableK"><tr><td>Version</td><td>v${VERSION}</td></tr><tr><td>Build</td><td>${BUILD_DATE}</td></tr>
      <tr><td>Update-Quelle</td><td style="word-break:break-all">${UPDATE_URL}</td></tr></table>`;
    const b=el("button","ghost","⟳ NACH UPDATE SUCHEN"); b.style.marginTop="8px"; b.onclick=()=>checkUpdate(true); info.appendChild(b); body.appendChild(info);
  }
}
function applyGfx(){
  if(!R.renderer)return;
  R.renderer.shadowMap.enabled=S.settings.shadows&&S.settings.gfx!=="niedrig";
  R.renderer.setPixelRatio(Math.min(devicePixelRatio,S.settings.gfx==="hoch"?2:1.4));
}

/* ---- CONTROLS / WHEEL CALIBRATION ---- */
function openControls(){ Game.state="controls"; renderControls(); showScreen("controls"); if(!Game._ctrlRAF)ctrlViz(); }
function renderControls(){
  const b=$("ctrlbody"); b.innerHTML="";
  Input.scan();
  // status
  const st=el("div","card");
  st.innerHTML=`<h3>GERÄT</h3>`+
    (Input.gpIndex<0
      ? `<p style="color:var(--dim);font-size:13px">Kein Gamepad/Lenkrad erkannt. Verbinde dein Gerät und bewege es einmal (Browser erkennt es erst nach Eingabe).</p>`
      : `<table class="tableK"><tr><td>Erkannt</td><td>${Input.gpId}</td></tr><tr><td>Typ</td><td><span class="pill">${Input.gpType==="wheel"?"LENKRAD":"GAMEPAD"}</span></td></tr></table>`);
  b.appendChild(st);
  // keyboard legend
  const kb=el("div","card");
  kb.innerHTML=`<h3>TASTATUR</h3><table class="tableK">
    <tr><td>Lenken</td><td><span class="kbd">A</span><span class="kbd">D</span> / <span class="kbd">←</span><span class="kbd">→</span></td></tr>
    <tr><td>Gas</td><td><span class="kbd">W</span> / <span class="kbd">↑</span></td></tr>
    <tr><td>Bremse</td><td><span class="kbd">S</span> / <span class="kbd">↓</span></td></tr>
    <tr><td>Handbremse</td><td><span class="kbd">Leertaste</span></td></tr></table>`;
  b.appendChild(kb);
  if(Input.gpIndex>=0){
    // live viz
    const viz=el("div","card"); viz.innerHTML="<h3>LIVE</h3>";
    const wrap=el("div","wheelviz");
    const wheel=el("div","steerwheel"); wheel.id="vizwheel"; wheel.innerHTML='<div class="hub"></div>';
    const grp=el("div","axgroup"); grp.id="vizaxes";
    wrap.appendChild(wheel); wrap.appendChild(grp); viz.appendChild(wrap); b.appendChild(viz);
    // mapping
    const map=el("div","card"); map.innerHTML="<h3>ZUORDNUNG</h3>";
    const c=S.ctrl;
    const line=(lab,val)=>`<tr><td>${lab}</td><td class="bind">${val}</td></tr>`;
    map.innerHTML+=`<table class="tableK">
      ${line("Lenk-Achse","Achse "+c.steerAxis+(c.steerInvert?" (inv)":""))}
      ${line("Gas",c.combinedAxis>=0?("Stick-Achse "+c.combinedAxis):c.throttleAxis>=0?("Achse "+c.throttleAxis):("Taste "+c.btnThrottle))}
      ${line("Bremse",c.combinedAxis>=0?("Stick-Achse "+c.combinedAxis):c.brakeAxis>=0?("Achse "+c.brakeAxis):("Taste "+c.btnBrake))}
      ${line("Handbremse","Taste "+c.btnHandbrake)}
      ${line("Reset","Taste "+c.btnReset)}</table>`;
    const row=el("div","row"); row.style.marginTop="10px";
    const calBtn=el("button","mbtn primary","<span class='k'>🎯 KALIBRIEREN</span>"); calBtn.style.flex="1"; calBtn.onclick=startCalibration; row.appendChild(calBtn);
    const dz=el("div","set"); dz.innerHTML=`<div class="lab"><b>Deadzone</b></div>`; const di=el("input");di.type="range";di.min=0;di.max=.3;di.step=.01;di.value=c.deadzone;const dv=el("div","val mono",Math.round(c.deadzone*100)+"%");di.oninput=()=>{c.deadzone=parseFloat(di.value);dv.textContent=Math.round(c.deadzone*100)+"%";save();};dz.appendChild(di);dz.appendChild(dv);
    const rng=el("div","set"); rng.innerHTML=`<div class="lab"><b>Lenkbereich</b><small>voll = 100%</small></div>`;const ri=el("input");ri.type="range";ri.min=.4;ri.max=1;ri.step=.02;ri.value=c.steerRange;const rv=el("div","val mono",Math.round(c.steerRange*100)+"%");ri.oninput=()=>{c.steerRange=parseFloat(ri.value);rv.textContent=Math.round(c.steerRange*100)+"%";save();};rng.appendChild(ri);rng.appendChild(rv);
    const inv=el("div","set"); inv.innerHTML=`<div class="lab"><b>Lenkung invertieren</b></div>`;const si=el("div","sw"+(c.steerInvert?" on":""));si.onclick=()=>{c.steerInvert=!c.steerInvert;save();renderControls();};inv.appendChild(si);
    map.appendChild(row); map.appendChild(dz); map.appendChild(rng); map.appendChild(inv);
    const hint=el("div"); hint.innerHTML='<small class="hint">Echtes Force-Feedback-Lenkrad: Achsen/Pedale/Knöpfe funktionieren voll. Kraftrückmeldung (FFB) ist im Browser eingeschränkt — Rumble/Vibration wird genutzt, wo vorhanden.</small>'; map.appendChild(hint);
    b.appendChild(map);
  }
}
function ctrlViz(){
  if(Game.state!=="controls"){Game._ctrlRAF=null;return;}
  Game._ctrlRAF=requestAnimationFrame(ctrlViz);
  Input.pollGamepad();
  const wheel=$("vizwheel"), axes=$("vizaxes");
  if(wheel){ const st=Input.gp?Input.gp.steer:0; wheel.style.transform="rotate("+(st*120)+"deg)"; }
  if(axes&&Input.rawAxes){ let h="";
    Input.rawAxes.forEach((v,i)=>{ h+=`<div class="axrow"><span class="n">Achse ${i}</span><div class="axbar"><i style="left:${50+v*50}%"></i></div></div>`; });
    Input.rawButtons.forEach((v,i)=>{ if(v>0.5)h+=`<div class="axrow"><span class="n">Taste ${i}</span><span class="bind">●</span></div>`; });
    axes.innerHTML=h; }
}
const calSteps=[
  {key:"steer+", txt:"Lenke VOLL nach RECHTS und halte", type:"axis"},
  {key:"steer-", txt:"Lenke VOLL nach LINKS und halte", type:"axis"},
  {key:"gas", txt:"Gib VOLLGAS (Pedal/Trigger/Stick hoch)", type:"axis"},
  {key:"brake", txt:"BREMSE voll (Pedal/Trigger/Stick runter)", type:"axis"},
  {key:"hb", txt:"Drücke die HANDBREMSE-Taste", type:"btn"},
  {key:"reset", txt:"Drücke die RESET-Taste", type:"btn"},
];
function startCalibration(){
  if(Input.gpIndex<0){toast("Kein Gerät");return;}
  const base=(navigator.getGamepads()[Input.gpIndex]).axes.slice();
  let step=0; const result={};
  const overlay=el("div","card"); overlay.style.cssText="position:fixed;left:50%;top:50%;transform:translate(-50%,-50%);z-index:90;width:min(90vw,420px);text-align:center";
  const txt=el("div",null,""); txt.style.cssText="font-size:16px;margin:12px 0;color:#fff";
  const sub=el("div",null,"Reagiert auf größte Bewegung"); sub.style.cssText="font-size:11px;color:var(--dim)";
  const skip=el("button","ghost","ÜBERSPRINGEN"); skip.style.marginTop="12px";
  overlay.appendChild(el("h3",null,"KALIBRIERUNG")); overlay.appendChild(txt); overlay.appendChild(sub); overlay.appendChild(skip);
  document.body.appendChild(overlay);
  function next(){ if(step>=calSteps.length){ finish(); return; } txt.textContent=calSteps[step].txt; }
  function finish(){ overlay.remove(); const c=S.ctrl;
    if(result["steer+"]!=null){c.steerAxis=result["steer+"].axis;c.steerInvert=(result["steer+"].dir<0);}
    if(result.gas){ if(result.gas.isStick){c.combinedAxis=result.gas.axis;c.combinedInvert=(result.gas.dir<0);c.throttleAxis=-1;c.brakeAxis=-1;}
      else {c.throttleAxis=result.gas.axis;c.throttleInvert=(result.gas.dir<0);c.combinedAxis=-1;} }
    if(result.brake&&!result.gas?.isStick){c.brakeAxis=result.brake.axis;c.brakeInvert=(result.brake.dir<0);}
    if(result.hb!=null)c.btnHandbrake=result.hb;
    if(result.reset!=null)c.btnReset=result.reset;
    save(); toast("✓ Kalibriert"); renderControls();
  }
  skip.onclick=()=>{step++;next();};
  next();
  const t0=performance.now();
  function poll(){ if(!document.body.contains(overlay))return; requestAnimationFrame(poll);
    const g=navigator.getGamepads()[Input.gpIndex]; if(!g)return; const s=calSteps[step]; if(!s)return;
    if(s.type==="axis"){ let bi=-1,bd=0; for(let i=0;i<g.axes.length;i++){const d=g.axes[i]-(base[i]||0); if(Math.abs(d)>Math.abs(bd)&&Math.abs(d)>0.5){bd=d;bi=i;}}
      if(bi>=0){ const isStick=(s.key==="gas"||s.key==="brake"); result[s.key]={axis:bi,dir:Math.sign(bd),isStick:isStick&&Math.abs(bd)<1.6};
        step++; next(); for(let i=0;i<g.axes.length;i++)base[i]=g.axes[i]; }
    } else { for(let i=0;i<g.buttons.length;i++){ if(g.buttons[i].pressed){result[s.key]=i;step++;next();break;} } }
  }
  poll();
}

/* ---- HELP ---- */
function openHelp(){ Game.state="help";
  $("helpbody").innerHTML=`
  <div class="card"><h3>SO DRIFTEST DU</h3>
    <table class="tableK">
      <tr><td>1</td><td>Anbremsen & einlenken — Gewicht wandert nach vorn</td></tr>
      <tr><td>2</td><td>Handbremse kurz oder Gasstoß — das Heck kommt</td></tr>
      <tr><td>3</td><td>Gas halten, Winkel mit Gas steuern — der Gyro lenkt gegen</td></tr>
      <tr><td>4</td><td>Clipping-Punkte (grün) innen anvisieren, Außenzone mit dem Heck</td></tr>
    </table></div>
  <div class="card"><h3>TANDEM</h3><p style="font-size:13px;color:var(--dim)">Als CHASE bleibst du nah am Lead-Car (kleiner GAP = mehr Punkte). Winkel, Tempo und Nähe geben Score.</p></div>
  <div class="card"><h3>GYRO</h3><p style="font-size:13px;color:var(--dim)">Höher = das Auto lenkt mehr selbst gegen (stabiler). Für den Anfang 65–75%. In Einstellungen anpassbar.</p></div>
  <div class="card"><h3>LENKRAD</h3><p style="font-size:13px;color:var(--dim)">Schließe ein Lenkrad (Logitech G29/G923, Thrustmaster, Fanatec) oder Gamepad an, bewege es einmal, dann unter STEUERUNG kalibrieren.</p></div>
  <div class="card"><h3>2HARD4YOU</h3><p style="font-size:11px;color:var(--dim)">Mittelthüringen 777 · v${VERSION} · ${BUILD_DATE}</p></div>`;
  showScreen("help");
}

/* ============================================================
   PRESETS
   ============================================================ */
function savePreset(){ const name=prompt("Preset-Name:","Setup "+(S.presets.length+1)); if(!name)return;
  S.presets.push({name,car:S.car,loadout:structuredClone(carLoadout(S.car)),paint:structuredClone(carPaint(S.car)),settings:{gyroDefault:S.settings.gyroDefault,steerSpeed:S.settings.steerSpeed,camera:S.settings.camera}});
  save(); toast("Preset gespeichert: "+name); }
function loadPreset(){ if(!S.presets.length){toast("Keine Presets");return;}
  const names=S.presets.map((p,i)=>i+": "+p.name).join("\n"); const i=parseInt(prompt("Preset-Nr:\n"+names,"0"));
  const p=S.presets[i]; if(!p)return; S.car=p.car; S.loadout[p.car]=structuredClone(p.loadout); S.paint[p.car]=structuredClone(p.paint);
  Object.assign(S.settings,p.settings||{}); save(); renderGarage(); toast("Preset geladen: "+p.name); }

/* ============================================================
   MENU WIRING
   ============================================================ */
function wire(){
  document.body.addEventListener("click",(e)=>{
    const t=e.target.closest("[data-act]"); if(!t)return; const a=t.dataset.act;
    Audio2.init(); Audio2.resume();
    switch(a){
      case "play": openSelect("free"); break;
      case "tandem": openSelect("tandem"); break;
      case "career": openSelect("career"); break;
      case "garage": openGarage(); break;
      case "settings": openSettings(); break;
      case "controls": openControls(); break;
      case "help": openHelp(); break;
      case "update": checkUpdate(true); break;
      case "back": backNav(); break;
      case "start": Game.startRun(selMode==="free"?(selSub==="time"?"time":"free"):selMode, selTrack); break;
      case "resume": Game.togglePause(); break;
      case "restart": showScreen(null); Game.startRun(Game.mode,Game.track.id); break;
      case "to-garage": openGarage(); break;
      case "to-settings": openSettings(); break;
      case "to-menu": Game.running=false; Game.state="menu"; $("hud").classList.remove("on"); showScreen("menu"); break;
      case "preset-save": savePreset(); break;
      case "preset-load": loadPreset(); break;
      case "reset-settings": S.settings=structuredClone(DEFAULT_SETTINGS); save(); renderSettings(); applyGfx(); toast("Standard wiederhergestellt"); break;
    }
  });
  function backNav(){ if(Game.state==="paused")return Game.togglePause(); showScreen("menu"); Game.state="menu"; }
  // touch pads
  bindPad("padL","nubL",(dx,dy)=>{Input.touch.steer=clamp(dx/55,-1,1);},()=>Input.touch.steer=0);
  bindPad("padR","nubR",(dx,dy)=>{ let g=clamp(-dy/55,-1,1); if(S.settings.touchInvertGas)g=-g; Input.touch.gas=g;},()=>Input.touch.gas=0);
  bindBtn("btnHB",()=>Input.touch.hb=1,()=>Input.touch.hb=0);
  $("btnCam").onclick=()=>Game.cycleCamera();
  $("btnPause").onclick=()=>Game.togglePause();
}
function bindPad(padId,nubId,move,end){
  const pad=$(padId),nub=$(nubId); let id=null,cx=0,cy=0;
  const start=(x,y)=>{const r=pad.getBoundingClientRect();cx=r.left+r.width/2;cy=r.top+r.height/2;upd(x,y);};
  const upd=(x,y)=>{let dx=x-cx,dy=y-cy;const d=Math.hypot(dx,dy),max=55;if(d>max){dx*=max/d;dy*=max/d;}nub.style.transform=`translate(${dx}px,${dy}px)`;move(dx,dy);};
  const stop=()=>{nub.style.transform="";end();id=null;};
  pad.addEventListener("touchstart",e=>{e.preventDefault();const t=e.changedTouches[0];id=t.identifier;start(t.clientX,t.clientY);},{passive:false});
  pad.addEventListener("touchmove",e=>{e.preventDefault();for(const t of e.changedTouches)if(t.identifier===id)upd(t.clientX,t.clientY);},{passive:false});
  pad.addEventListener("touchend",e=>{for(const t of e.changedTouches)if(t.identifier===id)stop();},{passive:false});
  // mouse fallback
  pad.addEventListener("mousedown",e=>{start(e.clientX,e.clientY);const mm=ev=>upd(ev.clientX,ev.clientY);const mu=()=>{stop();removeEventListener("mousemove",mm);removeEventListener("mouseup",mu);};addEventListener("mousemove",mm);addEventListener("mouseup",mu);});
}
function bindBtn(id,down,up){ const b=$(id);
  b.addEventListener("touchstart",e=>{e.preventDefault();down();},{passive:false});
  b.addEventListener("touchend",e=>{e.preventDefault();up();},{passive:false});
  b.addEventListener("mousedown",down); b.addEventListener("mouseup",up); b.addEventListener("mouseleave",up);
}

/* ============================================================
   BOOT
   ============================================================ */
function boot(){
  const bar=$("bootbar"),st=$("bootst");
  const steps=[["Engine…",10],["Physik…",30],["Strecken…",55],["Fahrzeuge…",75],["Eingaben…",90],["Bereit",100]];
  let i=0;
  function go(){ if(i<steps.length){bar.style.width=steps[i][1]+"%";st.textContent=steps[i][0].toUpperCase();i++;setTimeout(go,120);} else finish(); }
  function finish(){
    try{
      R.init(); Input.init(); wire();
      $("verlabel").textContent="v"+VERSION;
      // preview scene in menu
      R.setEnv("halle"); R.buildTrack(trackById("arena"));
      const cfg=buildCarConfig(S.car); const m=R.buildCar(cfg,false); R.scene.add(m); R.carMesh=m; Game.veh=new Vehicle(cfg); Game.veh.reset(R.startPose.x,R.startPose.z,R.startPose.yaw);
      R.camPos.set(R.startPose.x-1.2,0.6,R.startPose.z+0.4); R.camLook.set(R.startPose.x,0.1,R.startPose.z);
      updateInputStatus();
      $("boot").classList.add("hidden");
      showScreen("menu");
      requestAnimationFrame((t)=>Game.loop(t));
      setTimeout(()=>checkUpdate(false),1500);
      if(S.firstRun){S.firstRun=false;save();setTimeout(()=>toast("Willkommen! Unter HILFE lernst du das Driften.",3500),800);}
    }catch(e){ st.textContent="FEHLER: "+e.message; console.error(e); }
  }
  go();
}
// idle camera orbit for menu
const _menuOrbit=()=>{ requestAnimationFrame(_menuOrbit);
  if(Game.state==="menu"&&R.carMesh&&!Game.running){ const t=performance.now()*0.0002;
    R.camPos.set(Math.cos(t)*1.6,0.55,Math.sin(t)*1.6); R.camLook.set(0,0.08,0);
    R.camera.position.copy(R.camPos); R.camera.lookAt(R.camLook); R.updateSmoke(0.016); R.render(); } };
window.addEventListener("load",()=>{ boot(); _menuOrbit(); });

// expose for Android bridge / debugging
window.H2=Game; window.H2S=S;
