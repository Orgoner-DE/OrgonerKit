// Build a robust offline single-file HTML.
// three.min.js contains a literal "</script" in its minified body, which would
// terminate an inline <script> block early. So we embed both scripts as base64
// (base64 can never contain "</script") inside type="text/plain" blocks and
// decode+execute them at runtime via TextDecoder (correct UTF-8 for äöü/emoji).
const fs=require("fs");
const path=require("path");
// Resolve the source folder relative to THIS script (build/inline.js -> ../src),
// so the build works in CI and on any machine, not just one fixed path.
const dir=path.join(__dirname,"..","src")+path.sep;
let html=fs.readFileSync(dir+"index.html","utf8");
const threeB64=fs.readFileSync(dir+"three.min.js").toString("base64");
const appB64  =fs.readFileSync(dir+"app.js").toString("base64");

const loader=`<script id="b64-three" type="text/plain">${threeB64}</script>
<script id="b64-app" type="text/plain">${appB64}</script>
<script>
(function(){
  function run(id){
    var b64=document.getElementById(id).textContent.trim();
    var bin=atob(b64), len=bin.length, bytes=new Uint8Array(len);
    for(var i=0;i<len;i++)bytes[i]=bin.charCodeAt(i);
    var src=new TextDecoder("utf-8").decode(bytes);
    var s=document.createElement("script"); s.textContent=src; document.head.appendChild(s);
  }
  run("b64-three"); run("b64-app");
})();
</script>`;

html=html.replace('<script src="./three.min.js"></script>\n<script src="./app.js"></script>', loader);
if(html.indexOf("b64-three")<0){ console.error("ERROR: script tags not replaced"); process.exit(1); }
const out=process.argv[2]||path.join(process.cwd(),"2H4Y-RC-TANDEM.html");
fs.writeFileSync(out,html);
console.log("written",out,(html.length/1024/1024).toFixed(2)+"MB");
