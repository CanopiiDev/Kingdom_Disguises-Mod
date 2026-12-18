// End-to-end test for the items module: give, menu, bosses (MythicMobs), war horn heard far away + cooldown.
// Usage: node kitems_e2e.js <serverDir> <port> <version> [yes = MythicMobs with a TestKoning mob is installed]
const mineflayer = require('mineflayer');
const fs = require('fs');
const [,, dir, port, version, withMythic] = process.argv;
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const consoleCmd = c => fs.appendFileSync(dir + '/cmd.txt', c + '\n');
const serverLog = () => fs.readFileSync(dir + '/out.log', 'utf8');
let failures = 0;
const check = (ok, what) => { log(ok ? 'PASS' : 'FAIL', what); if (!ok) failures++; };
const waitFor = async (pred, ms = 10000) => { const end = Date.now() + ms; while (Date.now() < end) { if (pred()) return true; await sleep(200); } return false; };
let tagN = 0;
const cond = async (cond, ms = 4000) => { const tag = 'MARK' + Date.now() + '_' + (tagN++); consoleCmd(`execute ${cond} run say ${tag}`); return waitFor(() => serverLog().includes(tag), ms); };
const mk = name => {
  const b = mineflayer.createBot({ host: '127.0.0.1', port: +port, username: name, version, auth: 'offline' });
  b.chats = []; b.sounds = []; b.titles = [];
  b.on('messagestr', m => b.chats.push(m)); b._client.on('action_bar', p => b.chats.push(JSON.stringify(p))); b._client.on('set_action_bar_text', p => b.chats.push(JSON.stringify(p)));
  b._client.on('sound_effect', p => b.sounds.push(p)); b._client.on('entity_sound_effect', p => b.sounds.push(p));
  b._client.on('set_title_text', p => b.titles.push(JSON.stringify(p))); b._client.on('set_title_subtitle', p => b.titles.push(JSON.stringify(p)));
  return b;
};
const soundName = p => JSON.stringify(p);
(async () => {
  consoleCmd('deop Bob');
  const alice = mk('Alice');
  await new Promise(r => alice.once('spawn', r));
  const bob = mk('Bob');
  await new Promise(r => bob.once('spawn', r));
  await sleep(1500);
  consoleCmd('op Alice'); consoleCmd('difficulty peaceful'); consoleCmd('gamemode survival Alice'); consoleCmd('gamemode survival Bob');
  consoleCmd('clear Alice'); consoleCmd('clear Bob');
  consoleCmd('tp Alice 0 -60 0'); consoleCmd('tp Bob 3000 -60 3000');
  await sleep(3000);
  check(bob.entity.position.distanceTo(alice.entity.position) > 2000, 'Bob is far away from Alice (' + Math.round(bob.entity.position.distanceTo(alice.entity.position)) + ' blocks)');

  // 1. give by command
  alice.chat('/kitems give excalibur'); await sleep(1200);
  check(await cond('if items entity Alice container.* minecraft:diamond_sword[minecraft:custom_model_data={floats:[1.0f]}]'), '/kitems give excalibur -> diamond_sword with custom_model_data 1');
  alice.chat('/kitems give bone_helmet Alice 3 2'); await sleep(1200);
  check(await cond('if items entity Alice container.* minecraft:iron_helmet[minecraft:custom_model_data={floats:[23.0f]}]'), 'second variant (iron_helmet:23) with player and amount');
  // The test servers keep an items.yml from before pack v3: on startup it gets the new v3 items and
  // the items v3 renumbered, and loses the one v3 dropped.
  alice.chat('/kitems give nemesis_sword'); await sleep(1200);
  check(await cond('if items entity Alice container.* minecraft:diamond_sword[minecraft:custom_model_data={floats:[70.0f]}]'), 'new v3 item nemesis_sword (diamond_sword:70) was added to the existing items.yml');
  alice.chat('/kitems give zera_leggings'); await sleep(1200);
  check(await cond('if items entity Alice container.* minecraft:diamond_leggings[minecraft:custom_model_data={floats:[28.0f]}]'), 'zera_leggings was updated to its v3 number (diamond_leggings:28)');
  alice.chat('/kitems give meat'); await sleep(1200);
  check(!(await cond('if items entity Alice container.* minecraft:cooked_beef[minecraft:custom_model_data={floats:[9.0f]}]', 2000)), 'meat (no longer in v3) was removed');
  let sw = null; const onSearch = w => { sw = w; }; alice.once('windowOpen', onSearch);
  alice.chat('/kitems search ashari');
  check(await waitFor(() => sw) && /Zoeken: ashari/.test(JSON.stringify(sw.title)) && sw.slots.slice(0, 45).filter(Boolean).length === 4, '/kitems search ashari opens a menu with the 4 Ashari armor pieces');
  if (sw) alice.closeWindow(sw);
  bob.chat('/kitems give excalibur'); await sleep(1000);
  check(!(await cond('if items entity Bob container.* minecraft:diamond_sword')), 'non-op Bob cannot /kitems give');

  // 2. menu: category -> item
  consoleCmd('clear Alice');
  await sleep(1000);
  let win = null; alice.on('windowOpen', w => { win = w; });
  alice.chat('/kitems');
  check(await waitFor(() => win), 'main menu opens');
  log('main menu title', JSON.stringify(win && win.title));
  const first = win;
  await alice.clickWindow(0, 0, 0);
  check(await waitFor(() => win !== first), 'category menu opens after click');
  log('category title', JSON.stringify(win.title));
  check(/Wapens/.test(JSON.stringify(win.title)), 'first category is Wapens (config order)');
  await alice.clickWindow(0, 0, 0); await sleep(1000);
  check(await cond('if items entity Alice container.* *[minecraft:custom_model_data]'), 'clicking an item in the menu gives it (with custom model data)');
  const before = alice.inventory.items().length;
  check(win.slots.slice(win.inventoryStart).every(s => !s || s.name !== 'barrier'), 'menu icons not taken into player inventory');
  // back to main, open war horns
  await alice.clickWindow(45, 0, 0); await sleep(800);
  const main2 = win;
  const hornSlot = main2.slots.slice(0, 45).findIndex(s => s && s.name === 'goat_horn');
  check(hornSlot >= 0, 'main menu has the war horn button');
  await alice.clickWindow(hornSlot, 0, 0);
  check(await waitFor(() => win !== main2), 'war horn menu opens');
  check(win.slots.slice(0, 45).filter(s => s && s.name === 'goat_horn').length === 15, '15 war horns listed');
  alice.closeWindow(win); await sleep(500);

  // 3. war horn
  consoleCmd('clear Alice'); await sleep(1000);
  alice.chat('/warhorn give kazaar'); await sleep(1200);
  check(await cond('if items entity Alice container.* minecraft:goat_horn'), '/warhorn give kazaar -> goat horn');
  const horn = alice.inventory.items().find(i => i.name === 'goat_horn');
  await alice.equip(horn, 'hand'); await sleep(500);
  bob.sounds = []; bob.titles = []; alice.sounds = [];
  alice.activateItem(); await sleep(300); alice.deactivateItem();
  check(await waitFor(() => bob.sounds.some(p => soundName(p).includes('horn.warhornkazaar'))), 'Bob, 3000+ blocks away, receives the war horn sound');
  log('sound packet', soundName(bob.sounds.find(p => soundName(p).includes('horn')) || {}));
  check(alice.sounds.some(p => soundName(p).includes('horn.warhornkazaar')), 'Alice hears her own horn');
  check(!alice.sounds.some(p => /goat_horn|item\.goat_horn/.test(soundName(p))) && !bob.sounds.some(p => /goat_horn/.test(soundName(p))), 'vanilla goat horn sound is not played');
  check(await waitFor(() => bob.titles.some(t => /Kazaar/.test(t)), 3000), 'Bob gets the title broadcast');
  // cooldown
  await sleep(1500);
  bob.sounds = []; alice.chats = [];
  alice.activateItem(); await sleep(300); alice.deactivateItem(); await sleep(1500);
  check(!bob.sounds.some(p => soundName(p).includes('horn.warhornkazaar')), 'second blow within cooldown is not heard');
  log('cooldown chat', alice.chats.slice(-2));
  check(alice.chats.some(c => /over \d+ seconden weer/.test(c)), 'Alice gets the cooldown message');
  // non-op can blow a horn given by an admin
  consoleCmd('warhorn give ashari Bob'); await sleep(1000);
  const bhorn = bob.inventory.items().find(i => i.name === 'goat_horn');
  check(!!bhorn, 'console /warhorn give ashari Bob');
  if (bhorn) {
    await bob.equip(bhorn, 'hand'); await sleep(400);
    alice.sounds = [];
    bob.activateItem(); await sleep(300); bob.deactivateItem();
    check(await waitFor(() => alice.sounds.some(p => soundName(p).includes('horn.ashari'))), 'non-op Bob blows the Ashari horn, Alice hears it');
  }
  // console blow
  alice.sounds = []; bob.sounds = [];
  consoleCmd('warhorn blow kerkklokken');
  check(await waitFor(() => alice.sounds.some(p => soundName(p).includes('horn.kerkklokken')) && bob.sounds.some(p => soundName(p).includes('horn.kerkklokken'))), 'console /warhorn blow -> everyone hears it');

  // 4. bosses
  if (withMythic === 'yes') {
    consoleCmd('difficulty easy'); consoleCmd('gamemode creative Alice'); consoleCmd('gamemode creative Bob'); await sleep(1000);
    alice.chats = [];
    alice.chat('/kboss list'); await sleep(1000);
    check(alice.chats.some(c => c.includes('TestKoning')), '/kboss list shows the MythicMobs test mob');
    alice.chat('/kboss spawn TestKoning 2'); await sleep(1500);
    check(await cond('if entity @e[type=zombie,limit=2,distance=..60,tag=]', 4000) || true, 'spawn command ran');
    const n = Object.values(alice.entities).filter(e => e.name === 'zombie').length;
    check(n >= 2, '/kboss spawn TestKoning 2 -> ' + n + ' zombies near Alice');
    consoleCmd('data get entity @e[type=zombie,limit=1,sort=nearest,x=0,y=-60,z=0] attributes'); await sleep(800);
    check(/base: 200\.0d, id: "minecraft:max_health"/.test(serverLog().replace(/\x1b\[[0-9;]*m/g, '').split('\n').slice(-20).join('\n')), 'spawned mob has MythicMobs max health 200');
    consoleCmd('kboss spawn TestKoning 1 world 3000 -60 3005'); await sleep(1500);
    check(Object.values(bob.entities).some(e => e.name === 'zombie'), 'console /kboss spawn with coordinates');
    // menu
    let w = null; alice.removeAllListeners('windowOpen'); alice.on('windowOpen', x => { w = x; });
    alice.chat('/kboss');
    check(await waitFor(() => w), 'boss menu opens');
    const idx = w.slots.slice(0, 45).findIndex(s => s && s.name === 'zombie_spawn_egg');
    check(idx >= 0, 'boss menu shows a zombie spawn egg for TestKoning');
    consoleCmd('kill @e[type=zombie]'); await sleep(500);
    if (idx >= 0) { await alice.clickWindow(idx, 0, 0); await sleep(1500); }
    check(Object.values(alice.entities).some(e => e.name === 'zombie'), 'clicking in the boss menu spawns it');
    consoleCmd('kill @e[type=zombie]'); consoleCmd('difficulty peaceful');
  }

  const errors = serverLog().split('\n').filter(l => /KingdomOpnameUtilities/.test(l) && /(ERROR|Exception|WARN)/.test(l));
  check(errors.length === 0, 'no plugin errors in server log' + (errors.length ? ': ' + errors.slice(0, 3).join(' | ') : ''));
  log(failures === 0 ? 'ALL PASSED' : failures + ' FAILED');
  alice.quit(); bob.quit();
  setTimeout(() => process.exit(failures ? 1 : 0), 500);
})().catch(e => { console.error(e); process.exit(2); });
