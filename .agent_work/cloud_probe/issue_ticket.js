// 用「自定义登录私钥」签发一张 ticket。
// 凭据只通过环境变量传入，本文件不含任何秘密，可安全入库。
//
// 必需环境变量：
//   TCB_CUSTOM_LOGIN_KEY  私钥 JSON 的绝对路径（控制台下载的 tcb_custom_login.json）
//   TCB_CUSTOM_USER_ID    开发者自定义的用户唯一 id（4–32 位）
// 可选：
//   TCB_ENV               环境 ID，默认 mw-mb1-d0g66zqrs01c46114
//   TCB_REGION            地域，默认 ap-shanghai
// 运行：NODE_PATH=<node workspace>/node_modules node issue_ticket.js
const path = require('path');

const keyPath = process.env.TCB_CUSTOM_LOGIN_KEY;
const customUserId = process.env.TCB_CUSTOM_USER_ID;
const env = process.env.TCB_ENV || 'mw-mb1-d0g66zqrs01c46114';
const region = process.env.TCB_REGION || 'ap-shanghai';

if (!keyPath || !customUserId) {
  console.error('缺少 TCB_CUSTOM_LOGIN_KEY 或 TCB_CUSTOM_USER_ID');
  process.exit(2);
}

let tcb;
try {
  tcb = require('@cloudbase/node-sdk');
} catch (e) {
  console.error('未找到 @cloudbase/node-sdk，请设置 NODE_PATH 指向 node workspace 的 node_modules');
  console.error(String(e && e.message));
  process.exit(3);
}

let credentials;
try {
  credentials = require(path.resolve(keyPath));
} catch (e) {
  console.error('无法读取私钥文件：' + keyPath);
  console.error(String(e && e.message));
  process.exit(4);
}

const app = tcb.init({ env, region, credentials });
const ticket = app.auth().createTicket(customUserId);

if (!ticket) {
  console.error('createTicket 返回空');
  process.exit(5);
}
// 只把 ticket 打到 stdout 最后一行，便于被父进程取用
console.log(ticket);
