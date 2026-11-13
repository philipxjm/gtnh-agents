#!/usr/bin/env node
// What a real client sees of an agent: a Mineflayer client (the bot of ~/fun/gtnh-mineflayer, which speaks the
// pack's protocol) stands by the agent on the test server and watches it walk, hold, dig and talk. Then the two
// ways an agent leaves that are not its own: a kick, and an account of its name logging in.
//   node tests/seen.js      (after tests/spike.py, which builds the ground and leaves the agent there)
const { execFileSync } = require('child_process');
const MF = process.env.MINEFLAYER || `${process.env.HOME}/fun/gtnh-mineflayer`;
const { createBot } = require(`${MF}/bot`);
const SERVER = `${process.env.HOME}/fun/gtnh-testserver29`;
const NAME = 'Ada';
const rcon = cmd => execFileSync(`${SERVER}/rcon.py`, [cmd]).toString().trim();
const agent = (path, body = {}) => fetch(`http://127.0.0.1:25620/${path}`, { method: 'POST', body: JSON.stringify({ name: NAME, ...body }) }).then(r => r.json());
const sleep = ms => new Promise(r => setTimeout(r, ms));
let failed = 0;
const check = (name, ok, note) => { if (!ok) failed++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${name.padEnd(8)} ${note}`); };

function join (username) {
  const bot = createBot({ host: '127.0.0.1', port: 25571, username });
  bot.on('error', e => { if (!/Read error/.test(e.message)) console.log('error', e.message); });
  return new Promise(res => bot.once('spawn', async () => { await bot.waitForTicks(20); res(bot); }));
}

(async () => {
  if (!(await agent('agents')).agents.some(a => a.name === NAME)) await agent('spawn');
  rcon(`gamemode 0 ${NAME}`); rcon(`tp ${NAME} 208.5 4 -1172.5`);
  await agent('stop'); await agent('close');
  const bot = await join('Watcher');
  rcon('tp Watcher 208.5 4 -1176.5'); await bot.waitForTicks(30);

  const seen = () => bot.players[NAME] && bot.players[NAME].entity;
  check('listed', !!bot.players[NAME], `in the client's tab list: ${Object.keys(bot.players).join(', ')}`);
  let e = seen();
  check('entity', !!e && e.type === 'player', e ? `a ${e.type} entity "${e.username}" at ${e.position.floored()}` : 'no entity');
  if (!e) process.exit(1);

  const x0 = e.position.x;
  await agent('walk', { to: [212.5, -1172.5], range: 0.1 }); await bot.waitForTicks(10);
  check('moves', Math.abs(e.position.x - 212.5) < 0.3, `walked 4 blocks: the client saw x ${x0.toFixed(2)} -> ${e.position.x.toFixed(2)}`);

  rcon(`clear ${NAME}`); await sleep(300); rcon(`give ${NAME} minecraft:shears 1 0`); await bot.waitForTicks(15);
  await agent('select', { slot: 0 }); await bot.waitForTicks(10);
  const held = e.heldItem || (e.equipment && e.equipment[0]);
  check('holds', !!held && /shears/.test(held.name || ''), `in its hand the client sees: ${held ? held.name : 'nothing'}`);

  let swings = 0; bot.on('entitySwingArm', en => { if (en === e) swings++; });
  rcon('setblock 213 4 -1171 minecraft:wool'); await bot.waitForTicks(10);
  const spot = bot.entity.position.clone(); spot.set(213, 4, -1171);
  const before = bot.blockAt(spot);
  const d = await agent('dig', { at: [213, 4, -1171] }); await bot.waitForTicks(10);
  const after = bot.blockAt(spot);
  check('digs', d.broken && before && before.name === 'wool' && after.name === 'air' && swings > 0, `${before && before.name} -> ${after && after.name} in the client's world, ${swings} arm swings seen`);

  const heard = []; bot.on('message', m => heard.push(JSON.stringify(m.json || m)));   // (ServerUtilities sends a translation: the words are its arguments)
  await agent('chat', { text: 'hello from an agent' }); await bot.waitForTicks(10);
  check('speaks', heard.some(l => /Ada/.test(l) && /hello from an agent/.test(l)), `the client heard: ${(heard.slice(-1)[0] || '').slice(0, 160)}`);
  bot.chat('hello back'); await bot.waitForTicks(10);
  const s = await agent('state');
  check('hears', s.heard.some(l => /Watcher/.test(l) && /hello back/.test(l)), `the agent heard: ${JSON.stringify(s.heard.slice(-1)[0])}`);

  rcon(`kick ${NAME} off you go`); await bot.waitForTicks(20);
  let names = (await agent('agents')).agents.map(a => a.name);
  check('kicked', !names.includes(NAME) && !bot.players[NAME], `after /kick: agents ${JSON.stringify(names)}, the client's list ${Object.keys(bot.players).join(', ')}`);

  await agent('spawn'); await bot.waitForTicks(20);
  const real = await join(NAME);
  await bot.waitForTicks(20);
  names = (await agent('agents')).agents.map(a => a.name);
  check('account', !names.includes(NAME) && /Ada/.test(rcon('list')), `an account named ${NAME} logged in: agents ${JSON.stringify(names)}; players: ${rcon('list').split(':').pop()}`);
  const again = await agent('spawn');
  check('taken', !again.ok, `spawning the agent while the account is on: ${again.error}`);
  real.quit(); bot.quit(); await sleep(1500);
  const back = await agent('spawn'); rcon(`gamemode 0 ${NAME}`);
  check('back', back.ok, `the agent again once the account left, at ${JSON.stringify(back.pos)}`);
  process.exit(failed ? 1 : 0);
})().catch(e => { console.log('FAIL', e); process.exit(1); });
