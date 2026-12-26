// Inline three.min.js + app.js into one standalone offline HTML
const fs=require("fs");
const dir="/home/claude/tandem/src/";
let html=fs.readFileSync(dir+"index.html","utf8");
const three=fs.readFileSync(dir+"three.min.js","utf8");
const app=fs.readFileSync(dir+"app.js","utf8");
html=html.replace('<script src="./three.min.js"></script>', '<script>\n/*! three.js r160 (UMD) */\n'+three+'\n</script>');
html=html.replace('<script src="./app.js"></script>', '<script>\n'+app+'\n</script>');
const out=process.argv[2]||"/home/claude/tandem/out/2H4Y-RC-TANDEM.html";
fs.writeFileSync(out,html);
console.log("written",out,(html.length/1024/1024).toFixed(2)+"MB");
