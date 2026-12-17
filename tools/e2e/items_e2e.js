// KingdomNPCs: chest and item-drop capture + playback.
const mineflayer = require('mineflayer');
const { Vec3 } = require('vec3');
const fs = require('fs');
const [,, dir, port, version] = process.argv;
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const consoleCmd = c => fs.appendFileSync(dir + '/cmd.txt', c + '\n');
const serverLog = () => fs.readFileSync(dir + '/out.log', 'utf8');
let failures = 0;
const check = (ok, what) => { log(ok ? 'PASS' : 'FAIL', what); if (!ok) failures++; };
const waitFor = async (pred, ms = 10000) => { const end = Date.now() + ms; while (Date.now() < end) { if (pred()) return true; await sleep(200); } return false; };
const bot = mineflayer.createBot({ host: '127.0.0.1', port: +port, username: 'Alice', version, auth: 'offline' });
bot.chats = [];
bot.on('messagestr', m => bot.chats.push(m));
const said = s => bot.chats.some(c => c.includes(s));
const marker = async (cmd, tag) => { consoleCmd(cmd + ` run say ${tag}`); return waitFor(() => serverLog().includes(tag), 3000); };
(async () => {
  await new Promise(r => bot.once('spawn', r));
  await sleep(1500);
  consoleCmd('difficulty peaceful'); consoleCmd('gamemode survival Alice'); consoleCmd('clear Alice');
  consoleCmd('fill 40 -60 40 46 -57 46 air'); consoleCmd('tp Alice 40.5 -60 40.5'); await sleep(1500);
  const base = bot.entity.position.floored();
  const C = base.offset(2, 0, 0);
  consoleCmd(`setblock ${C.x} ${C.y} ${C.z} air`); await sleep(300);
  consoleCmd(`setblock ${C.x} ${C.y} ${C.z} chest`);
  consoleCmd('give Alice diamond 5'); consoleCmd('give Alice apple 3');
  await sleep(1500);
  bot.chat('/knpc rec delete chest1'); bot.chat('/knpc remove porter'); await sleep(800);
  bot.chat('/knpc create porter steve'); await sleep(1000);
  bot.chat('/knpc rec start chest1'); await sleep(600);
  const chest = await bot.openContainer(bot.blockAt(C));
  await sleep(400);
  await chest.deposit(bot.registry.itemsByName.diamond.id, null, 2);
  await sleep(400);
  chest.close(); await sleep(600);
  await bot.toss(bot.registry.itemsByName.apple.id, null, 1); await sleep(1500);
  bot.chat('/knpc rec stop'); await waitFor(() => said('Saved recording chest1'));
  bot.chat('/knpc rec info chest1'); await sleep(1200);
  const info = bot.chats.filter(c => c.includes('Actions:')).pop() || '';
  log('info', info);
  check(/ContainerOpen 1/.test(info) && /ContainerSlot/.test(info) && /ContainerClose 1/.test(info), 'chest open, slot change and close captured');
  check(/ItemDrop 1/.test(info), 'item drop captured');
  // reset: empty chest, remove dropped items
  consoleCmd(`data merge block ${C.x} ${C.y} ${C.z} {Items:[]}`); consoleCmd('kill @e[type=item]'); await sleep(800);
  check(await marker(`execute unless data block ${C.x} ${C.y} ${C.z} Items[0]`, 'CHEST_EMPTY_OK'), 'chest emptied before playback');
  const before = Object.values(bot.entities).filter(e => e.name === 'item').length;
  bot.chat('/knpc play porter chest1');
  check(await waitFor(() => Object.values(bot.entities).some(e => e.name === 'item'), 8000), 'NPC dropped an item entity during playback');
  await sleep(3000);
  check(await marker(`execute if items block ${C.x} ${C.y} ${C.z} container.* minecraft:diamond[]`, 'CHEST_DIAMOND_OK') ||
        await marker(`execute if data block ${C.x} ${C.y} ${C.z} Items[{id:"minecraft:diamond"}]`, 'CHEST_DIAMOND_OK2'), 'chest contains the diamonds after playback');
  bot.chat('/knpc report porter'); await sleep(1000);
  log('report', bot.chats.slice(-3).join(' | '));
  // the dropped item must not be picked up by a player
  const item = Object.values(bot.entities).find(e => e.name === 'item');
  if (item) { consoleCmd(`tp Alice ${item.position.x} ${item.position.y} ${item.position.z}`); await sleep(2500); }
  check(!bot.inventory.items().some(i => i.name === 'apple' && i.count > 2), 'player cannot pick up the playback item');
  check(!/Exception/.test(serverLog()), 'no exceptions');
  bot.chat('/knpc remove porter'); await sleep(500);
  bot.quit(); await sleep(500);
  log(failures ? failures + ' FAILURES' : 'ALL PASSED'); process.exit(failures ? 1 : 0);
})().catch(e => { log('CRASH', e.stack); process.exit(2); });
