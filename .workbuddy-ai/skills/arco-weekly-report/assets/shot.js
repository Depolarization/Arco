// 用法: node shot.js <html绝对路径> <png输出绝对路径>
// 注意: 本机 ms-playwright 没有 chromium，必须显式传系统 Chrome 的 executablePath。
const { chromium } = require('playwright-core');

(async () => {
  const [, , htmlPath, pngPath] = process.argv;
  if (!htmlPath || !pngPath) {
    console.error('用法: node shot.js <html> <png>');
    process.exit(2);
  }
  const b = await chromium.launch({
    executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    args: ['--force-device-scale-factor=1'],
  });
  const p = await b.newPage({ viewport: { width: 1080, height: 1620 } });
  const url = 'file:///' + htmlPath.split(String.fromCharCode(92)).join('/');
  await p.goto(url);
  await p.waitForTimeout(1200);
  await p.screenshot({ path: pngPath, fullPage: true });
  await b.close();
  console.log('png:', pngPath);
})();
