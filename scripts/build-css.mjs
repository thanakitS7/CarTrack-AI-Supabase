// สร้าง app.css จาก class ที่ใช้จริงใน index.html แล้วคัดลอกหน้าเว็บไป web/ และ docs/
// รันทุกครั้งที่แก้ index.html หรือ styles/app.src.css:  node scripts/build-css.mjs
import { execSync } from 'node:child_process';
import { copyFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

process.chdir(fileURLToPath(new URL('..', import.meta.url)));
execSync('npx --yes tailwindcss@3.4.17 -i styles/app.src.css -o app.css --content index.html --minify', { stdio: 'inherit' });
for (const dir of ['web', 'docs']) {
  for (const file of ['index.html', 'app.css']) copyFileSync(file, `${dir}/${file}`);
}
