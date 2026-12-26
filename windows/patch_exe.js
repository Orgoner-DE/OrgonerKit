const fs=require('fs'); const ResEdit=require('resedit');
const exePath='dist/win-unpacked/SIGNALNOISE.exe';
const buf=fs.readFileSync(exePath);
const exe=ResEdit.NtExecutable.from(buf);
const res=ResEdit.NtExecutableResource.from(exe);
// icon
const ico=ResEdit.Data.IconFile.from(fs.readFileSync('build/icon.ico'));
ResEdit.Resource.IconGroupEntry.replaceIconsForResource(res.entries,1,1033,ico.icons.map(i=>i.data));
// version info
let list=ResEdit.Resource.VersionInfo.fromEntries(res.entries);
let vi=(list&&list[0])||ResEdit.Resource.VersionInfo.createEmpty();
vi.setFileVersion(1,0,0,0,1033);
vi.setProductVersion(1,0,0,0,1033);
vi.setStringValues({lang:1033,codepage:1200},{
  ProductName:'SIGNAL//NOISE',
  FileDescription:'SIGNAL//NOISE – Cyber-Stealth-Strategiespiel',
  CompanyName:'2HARD4YOU // Mittelthueringen 777',
  LegalCopyright:'© 2026 2HARD4YOU',
  OriginalFilename:'SIGNALNOISE.exe',
  InternalName:'SIGNALNOISE',
  FileVersion:'1.0.0',
  ProductVersion:'1.0.0'
});
vi.outputToResourceEntries(res.entries);
res.outputResource(exe);
fs.writeFileSync(exePath, Buffer.from(exe.generate()));
console.log('patched exe icon+version OK');
