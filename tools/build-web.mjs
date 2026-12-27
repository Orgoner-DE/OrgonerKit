// Legt Schrift, QR-Code und Versionsnummer in www ab.
import fs from 'node:fs';
const v = JSON.parse(fs.readFileSync('package.json', 'utf8')).version; fs.mkdirSync('www/vendor', { recursive: true });
fs.copyFileSync('node_modules/@fontsource-variable/archivo/files/archivo-latin-wdth-normal.woff2', 'www/vendor/archivo.woff2');
fs.copyFileSync('node_modules/qrcode-generator/dist/qrcode.mjs', 'www/vendor/qrcode.js');
fs.writeFileSync('www/js/version.js', `export const VERSION = '${v}';\n`); console.log('www fertig, Version ' + v);
