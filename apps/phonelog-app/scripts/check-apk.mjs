/**
 * Comprueba que un APK de publicación cumple lo que PHONELOG promete.
 *
 *   node scripts/check-apk.mjs android/app/build/outputs/apk/release/app-release.apk
 *
 * Lee el manifiesto **ya fusionado** del APK, no el del código: una dependencia puede añadir
 * permisos sin que nadie los escriba.
 */
import { execFileSync } from 'node:child_process';
import { existsSync, readdirSync, statSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

const ALLOWED = [
  'android.permission.PACKAGE_USAGE_STATS',
  'android.permission.POST_NOTIFICATIONS',
  // Las cuatro siguientes las añade WorkManager.
  'android.permission.WAKE_LOCK',
  'android.permission.ACCESS_NETWORK_STATE',
  'android.permission.RECEIVE_BOOT_COMPLETED',
  'android.permission.FOREGROUND_SERVICE',
  'com.phonelogapp.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
];
const MAX_BYTES_PER_ABI = 25 * 1024 * 1024;

const apk = process.argv[2];
if (!apk || !existsSync(apk)) {
  console.error('Uso: node scripts/check-apk.mjs <archivo.apk>');
  process.exit(2);
}

const sdk =
  process.env.ANDROID_HOME ??
  process.env.ANDROID_SDK_ROOT ??
  (process.platform === 'win32'
    ? join(process.env.LOCALAPPDATA ?? '', 'Android/Sdk')
    : join(homedir(), 'Android/Sdk'));
const tools = join(sdk, 'build-tools');
const version = readdirSync(tools).sort((a, b) => a.localeCompare(b, 'en', { numeric: true })).pop();
const aapt = join(tools, version, process.platform === 'win32' ? 'aapt2.exe' : 'aapt2');
const dump = (...args) => execFileSync(aapt, ['dump', ...args, apk], { encoding: 'utf8', maxBuffer: 64 << 20 });

const problems = [];
const badging = dump('badging');
const manifest = dump('xmltree', '--file', 'AndroidManifest.xml');

const permissions = [...badging.matchAll(/uses-permission: name='([^']+)'/g)].map(match => match[1]);
for (const name of permissions) {
  if (!ALLOWED.includes(name)) {
    problems.push(`permiso no previsto: ${name}`);
  }
}
if (/application-debuggable/.test(badging)) {
  problems.push('el APK es depurable');
}
if (!/allowBackup[^\n]*=false/.test(manifest)) {
  problems.push('allowBackup no está en false');
}
if (/usesCleartextTraffic[^\n]*=true/.test(manifest)) {
  problems.push('admite tráfico sin cifrar');
}
const abis = [...(badging.match(/native-code: (.*)/)?.[1].matchAll(/'([^']+)'/g) ?? [])].map(match => match[1]);
const bytes = statSync(apk).size;
if (bytes > MAX_BYTES_PER_ABI * Math.max(1, abis.length)) {
  problems.push(`pesa ${(bytes / 1048576).toFixed(1)} MB para ${abis.length} ABI`);
}

console.log(`${apk}\n  ${(bytes / 1048576).toFixed(1)} MB · ${abis.join(', ')}\n  permisos: ${permissions.join(', ')}`);
if (problems.length > 0) {
  problems.forEach(problem => console.error(`✗ ${problem}`));
  process.exit(1);
}
console.log('✓ cumple');
