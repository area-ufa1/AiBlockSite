// Keep the Windows permissions and code out of the standard Chrome install.
import { copyFileSync, mkdirSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../../', import.meta.url));
const dist = resolve(process.argv[2]);
const plain = join(dist, 'TabGuard');
const extension = join(dist, 'Roblox', 'extension');
const windows = join(dist, 'Roblox', 'windows');
for (const dir of ['src', 'content']) mkdirSync(join(extension, dir), {recursive: true});
if (process.argv[3] !== '--extension-only') {
  mkdirSync(windows, {recursive: true});
  for (const file of ['install.ps1','remove.ps1'])
    copyFileSync(join(root,'pc','windows',file), join(windows,file));
  for (const file of ['TabGuardRoblox.exe','Probe.exe'])
    copyFileSync(join(root,'.superpowers','rbx-build',file),join(windows,file));
}
for (const file of ['src/roblox.js','content/roblox.js'])
  renameSync(join(plain,file), join(extension,file));
for (const file of ['manifest.json','src/background.js'])
  copyFileSync(join(plain,file), join(extension,file));

const manifest = join(plain,'manifest.json');
const m = JSON.parse(readFileSync(manifest,'utf8'));
m.permissions = m.permissions.filter(p => p !== 'nativeMessaging');
m.content_scripts = m.content_scripts.filter(s => !s.js.includes('content/roblox.js'));
writeFileSync(manifest,JSON.stringify(m,null,2)+'\n');
const worker = join(plain,'src','background.js');
const base = readFileSync(worker,'utf8').split(/\r?\n/).filter(line => !line.endsWith(' // RobloxGuard'));
writeFileSync(worker,base.join('\n'));
