#!/usr/bin/env node
// A player to ask things of the agents: a Mineflayer client (the bot of ~/fun/gtnh-mineflayer) that joins a test
// server under a name, says lines in chat, and prints what it hears and what comes into its inventory. The
// stand-in for the person at the keyboard when the brain (brain/agentd.py) is tried from end to end.
//   node tests/player.js --port 25573 --name Phil --at 36,69,-54 --say "Ada, get me 16 oak logs" --for 900
//   --look x,y,z      look at that block while speaking ("put it in this chest")
//   --until "regex"   leave when a line heard matches (after everything is said); --got "regex": when such a thing comes in
const { execFileSync } = require('child_process');
const MF = process.env.MINEFLAYER || `${process.env.HOME}/fun/gtnh-mineflayer`;
const { createBot } = require(`${MF}/bot`);
const arg = (k, d) => { const i = process.argv.indexOf(`--${k}`); return i < 0 ? d : process.argv[i + 1]; };
const all = k => process.argv.map((a, i) => (a === `--${k}` ? process.argv[i + 1] : null)).filter(Boolean);
const port = +arg('port', 25571), name = arg('name', 'Phil'), secs = +arg('for', 600), until = arg('until', null), got = arg('got', null);
const SERVER = arg('server', port === 25573 ? `${process.env.HOME}/fun/gtnh-minetest` : `${process.env.HOME}/fun/gtnh-testserver29`);
const rcon = cmd => { try { return execFileSync(`${SERVER}/rcon.py`, [cmd]).toString().trim(); } catch (e) { return String(e.message); } };
const sleep = ms => new Promise(r => setTimeout(r, ms));
const t0 = Date.now();
const stamp = () => `${String(Math.floor((Date.now() - t0) / 1000)).padStart(4)}s`;

const words = j => {            // (the server sends chat as a translation: the words are its arguments)
  if (j == null) return '';
  if (typeof j === 'string') return j;
  if (Array.isArray(j)) return j.map(words).join('');
  return (j.text || '') + words(j.with) + words(j.extra);
};

(async () => {
  const bot = createBot({ host: '127.0.0.1', port, username: name });
  bot.on('error', e => { if (!/Read error/.test(e.message)) console.log('error', e.message); });
  await new Promise(res => bot.once('spawn', res));
  await bot.waitForTicks(20);
  if (arg('at')) { rcon(`tp ${name} ${arg('at').split(',').join(' ')}`); await bot.waitForTicks(20); }
  rcon(`gamemode ${arg('gamemode', '1')} ${name}`);
  console.log(`${stamp()} ${name} is in at ${bot.entity.position.floored()}`);
  let done = false;
  bot.on('message', m => {
    const line = words(m.json || m).trim();
    if (!line || new RegExp(`^<?${name}>?`).test(line)) return;
    console.log(`${stamp()} heard: ${line}`);
    if (until && said && new RegExp(until, 'i').test(line)) done = true;
  });
  const count = () => { const c = {}; for (const i of bot.inventory.items()) c[`${i.name}@${i.metadata}`] = (c[`${i.name}@${i.metadata}`] || 0) + i.count; return c; };
  let had = count();
  setInterval(() => {
    const now = count();
    for (const k of Object.keys(now)) if ((now[k] || 0) > (had[k] || 0)) {
      console.log(`${stamp()} got: ${now[k] - (had[k] || 0)} ${k} (now ${now[k]})`);
      if (got && new RegExp(got, 'i').test(k)) setTimeout(() => { done = true; }, 4000);
    }
    had = now;
  }, 1000);
  // --look x,y,z: the block the player's eye rests on while speaking ("this chest").
  if (arg('look')) {
    const [lx, ly, lz] = arg('look').split(',').map(Number);
    await bot.lookAt(new (require(`${MF}/node_modules/vec3`).Vec3)(lx + 0.5, ly + 0.5, lz + 0.5), true);
    await bot.waitForTicks(10);
  }
  let said = false;
  for (const line of all('say')) {
    const m = /^@(\d+)\s+(.*)$/.exec(line);        // "@120 Ada, stop": said so many seconds in
    if (m) await sleep(Math.max(0, +m[1] * 1000 - (Date.now() - t0)));
    console.log(`${stamp()} says: ${m ? m[2] : line}`);
    bot.chat(m ? m[2] : line);
    await sleep(1500);
  }
  said = true;
  while (!done && Date.now() - t0 < secs * 1000) await sleep(500);
  await sleep(1500);
  console.log(`${stamp()} ${name} leaves; carrying ${JSON.stringify(count())}`);
  bot.quit();
  setTimeout(() => process.exit(0), 500);
})();
