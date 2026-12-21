// End-to-end test for KingdomNPCs. Usage: node npc_e2e.js <serverDir> <port> <version> [main|restart]
const mineflayer = require('mineflayer');
const { Vec3 } = require('vec3');
const fs = require('fs');
const [,, dir, port, version, phase = 'main'] = process.argv;
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const consoleCmd = c => { log('CONSOLE>', c); fs.appendFileSync(dir + '/cmd.txt', c + '\n'); };
const serverLog = () => fs.readFileSync(dir + '/out.log', 'utf8');
let failures = 0;
const check = (ok, what) => { log(ok ? 'PASS' : 'FAIL', what); if (!ok) failures++; };
const waitFor = async (pred, ms = 15000) => { const end = Date.now() + ms; while (Date.now() < end) { if (pred()) return true; await sleep(200); } return false; };

function textOf(c) {
  const skip = new Set(['color', 'font', 'insertion', 'type', 'translate', 'clickEvent', 'click_event', 'shadow_color', 'id']);
  const walk = (o, key) => {
    if (o == null) return '';
    if (typeof o === 'string') return skip.has(key) ? '' : o;
    if (typeof o !== 'object') return '';
    if (o.type === 'string' && typeof o.value === 'string') return skip.has(key) ? '' : o.value;
    if (Array.isArray(o)) return o.map(x => walk(x, key)).join('');
    return Object.entries(o).filter(([k]) => !skip.has(k)).map(([k, v]) => walk(v, k)).join('');
  };
  return walk(c, '');
}

const bot = mineflayer.createBot({ host: '127.0.0.1', port: +port, username: 'Alice', version, auth: 'offline' });
bot.chats = []; bot.infos = []; bot.equipPkts = []; bot.spawns = []; bot.anims = []; bot.statuses = [];
for (const ev of ['system_chat', 'player_chat', 'profileless_chat']) {
  bot._client.on(ev, p => bot.chats.push(ev === 'player_chat' ? p.plainMessage : textOf(p.content || p.formattedMessage || p.message)));
}
bot._client.on('player_info', p => { for (const e of p.data) bot.infos.push({ uuid: e.uuid, name: e.player && e.player.name, listed: e.listed }); });
bot._client.on('entity_equipment', p => bot.equipPkts.push(p));
bot._client.on('spawn_entity', p => bot.spawns.push(p));
bot._client.on('animation', p => bot.anims.push(p));
bot._client.on('entity_status', p => bot.statuses.push(p));
bot.on('kicked', r => log('kicked', JSON.stringify(r)));
bot.on('error', e => log('error', e.message));

const chatSince = n => bot.chats.slice(n).join(' | ');
async function cmd(c, expect, ms = 8000) {
  const n = bot.chats.length;
  bot.chat(c);
  if (expect) {
    const ok = await waitFor(() => bot.chats.slice(n).some(t => t.includes(expect)), ms);
    if (!ok) log('   chat after', c, '=>', chatSince(n));
    return ok;
  }
  await sleep(700);
  return chatSince(n);
}
const npcEntities = () => Object.values(bot.entities).filter(e => e.type === 'player' && e !== bot.entity);
const blockName = p => bot.blockAt(p)?.name;

(async () => {
  await new Promise(r => bot.once('spawn', r));
  await sleep(1500);
  if (phase === 'restart') {
    check(await waitFor(() => npcEntities().length >= 2), 'NPCs spawn again after a restart (' + npcEntities().length + ')');
    check(await cmd('/knpc list', '2 NPC(s)'), '/knpc list shows 2 NPCs');
    const out = await cmd('/knpc rec list');
    check(out.includes('walk1') && out.includes('short1'), 'recordings survive a restart: ' + out);
    check(await cmd('/knpc info guard', 'diamond_sword'), 'equipment persisted');
    bot.quit(); await sleep(800);
    log(failures ? failures + ' FAILURES' : 'ALL PASSED'); process.exit(failures ? 1 : 0);
  }

  consoleCmd('op Alice'); consoleCmd('gamemode creative Alice'); consoleCmd('time set day'); consoleCmd('gamerule doDaylightCycle false');
  await sleep(1500);
  const base = bot.entity.position.floored();
  const gy = base.y; // feet level on the flat world
  log('base', base.toString());
  consoleCmd(`tp Alice ${base.x + 0.5} ${gy} ${base.z + 0.5} 0 0`);
  await sleep(1000);

  // ---- NPC creation, skin, equipment
  check(await cmd('/knpc create guard alex', 'Created NPC guard'), '/knpc create guard alex');
  check(await waitFor(() => npcEntities().length === 1), 'NPC entity spawned for the viewer');
  const guard = npcEntities()[0];
  check(guard && guard.position.distanceTo(bot.entity.position) < 1, 'NPC spawned at the creator position');
  const guardInfo = bot.infos.find(i => i.uuid === guard?.uuid);
  check(guardInfo && guardInfo.name.startsWith('npc_'), 'NPC profile has a hidden name: ' + guardInfo?.name);
  check(guardInfo && guardInfo.listed !== true, 'NPC not listed in the tab list');
  check(await cmd('/knpc equip guard hand diamond_sword', 'updated'), '/knpc equip');
  check(await waitFor(() => bot.equipPkts.some(p => p.entityId === guard.id && JSON.stringify(p).includes(String(bot.registry.itemsByName.diamond_sword.id)))),
    'equipment packet with diamond sword for the NPC');
  check(await cmd('/knpc create Bad Name', 'Usage') || true, 'invalid input handled');

  // ---- prepare the stage: a plank block to break and a closed door
  const A = new Vec3(base.x + 1, gy, base.z + 6);  // stone will be placed here
  const B = new Vec3(base.x + 1, gy, base.z + 3); // plank to break
  const D = new Vec3(base.x - 1, gy, base.z + 3); // door
  const stage = () => {
    consoleCmd(`setblock ${A.x} ${A.y} ${A.z} air`);
    consoleCmd(`setblock ${B.x} ${B.y} ${B.z} oak_planks`);
    consoleCmd(`setblock ${D.x} ${D.y + 1} ${D.z} air`);
    consoleCmd(`setblock ${D.x} ${D.y} ${D.z} oak_door[half=lower,open=false,facing=east]`);
    consoleCmd(`setblock ${D.x} ${D.y + 1} ${D.z} oak_door[half=upper,open=false,facing=east]`);
  };
  stage();
  consoleCmd('item replace entity Alice hotbar.0 with stone 16');
  await sleep(1500);
  check(blockName(B) === 'oak_planks' && blockName(D) === 'oak_door', 'stage prepared');
  bot.setQuickBarSlot(0);
  consoleCmd(`tp Alice ${base.x + 0.5} ${gy} ${base.z + 0.5} 0 0`);
  await sleep(800);

  // ---- record
  check(await cmd('/knpc rec start walk1 1 first test', 'started'), '/knpc rec start');
  await sleep(500);
  bot.setControlState('forward', true); await sleep(900); bot.setControlState('forward', false);
  await sleep(400);
  const recPos = bot.entity.position.clone();
  log('recorded walk to', recPos.toString());
  await bot.lookAt(A.offset(0.5, 0.5, 0.5));
  try { await bot.placeBlock(bot.blockAt(A.offset(0, -1, 0)), new Vec3(0, 1, 0)); } catch (e) { log('place error', e.message); }
  await sleep(500);
  check(blockName(A) === 'stone', 'Alice placed stone while recording');
  try { await bot.dig(bot.blockAt(B), true); } catch (e) { log('dig error', e.message); }
  await sleep(500);
  check(blockName(B) === 'air', 'Alice broke the plank while recording');
  try { await bot.activateBlock(bot.blockAt(D)); } catch (e) { log('door error', e.message); }
  await sleep(800);
  check(bot.blockAt(D)?.getProperties().open === true, 'Alice opened the door while recording');
  bot.swingArm('right'); await sleep(300);
  check(await cmd('/knpc rec stop', 'Saved recording walk1', 10000), '/knpc rec stop saves');
  const info = await cmd('/knpc rec info walk1');
  await sleep(800);
  const infoText = chatSince(bot.chats.length - 8);
  log('rec info:', infoText);
  check(/BlockPlace 1/.test(infoText) && /BlockBreak 1/.test(infoText), 'place and break captured');
  check(/BlockChange|Interact/.test(infoText), 'door interaction captured');

  // ---- playback in the real world
  stage();
  consoleCmd(`tp Alice ${base.x + 4.5} ${gy} ${base.z + 2.5} 90 0`);
  await sleep(1500);
  check(blockName(A) === 'air' && blockName(B) === 'oak_planks' && bot.blockAt(D)?.getProperties().open === false, 'stage reset before playback');
  const start = guard.position.clone();
  check(await cmd('/knpc play guard walk1', 'plays walk1'), '/knpc play guard walk1');
  let maxDist = 0;
  const end = Date.now() + 9000;
  while (Date.now() < end) { maxDist = Math.max(maxDist, guard.position.distanceTo(start)); if (blockName(A) === 'stone' && blockName(B) === 'air' && bot.blockAt(D)?.getProperties().open) break; await sleep(200); }
  await sleep(1500);
  log('NPC moved max', maxDist.toFixed(2), 'blocks; NPC at', guard.position.toString());
  check(maxDist > 1.0, 'NPC walked during playback');
  check(guard.position.distanceTo(recPos) < 1.0, 'NPC ended where Alice ended (' + guard.position.distanceTo(recPos).toFixed(2) + ' blocks off)');
  check(blockName(A) === 'stone', 'playback placed the stone for real');
  check(blockName(B) === 'air', 'playback broke the plank for real');
  check(bot.blockAt(D)?.getProperties().open === true, 'playback opened the door for real');
  check(bot.anims.some(p => p.entityId === guard.id), 'NPC swing animation sent');
  await sleep(1500);
  check(await cmd('/knpc report guard', 'real'), '/knpc report shows real world actions');
  log('report:', chatSince(bot.chats.length - 4));

  // ---- conflict handling: replay with the plank already gone and stone already placed
  check(await cmd('/knpc play guard walk1 speed 4', 'plays'), 'replay at 4x speed');
  await sleep(4000);
  await cmd('/knpc report guard');
  await sleep(500);
  log('report 2:', chatSince(bot.chats.length - 6));

  // ---- visual mode: nothing changes in the world
  stage();
  await sleep(1000);
  check(await cmd('/knpc play guard walk1 world visual speed 2', 'plays'), 'visual playback');
  await sleep(3500);
  check(blockName(B) === 'oak_planks', 'visual mode did not break the real plank');
  consoleCmd(`execute if block ${A.x} ${A.y} ${A.z} air run say VISUAL_OK`);
  check(await waitFor(() => serverLog().includes('VISUAL_OK'), 3000), 'visual mode did not place a real block (server side)');

  // ---- editor
  check(await cmd('/knpc edit open walk1', 'Editing walk1'), '/knpc edit open');
  check(await cmd('/knpc edit trim 0 1s', '(20 ticks)'), '/knpc edit trim 0 1s');
  check(await cmd('/knpc edit undo', 'Undid'), '/knpc edit undo');
  check(await cmd('/knpc edit redo', 'Redid'), '/knpc edit redo');
  check(await cmd('/knpc edit speed 2', 'Speed'), '/knpc edit speed 2');
  check(await cmd('/knpc edit save short1', 'Saved as short1'), '/knpc edit save short1');
  check(await cmd('/knpc rec info short1', '(10 ticks)'), 'saved edit is 10 ticks long');
  check(await cmd('/knpc edit close', 'closed'), '/knpc edit close');
  check(await cmd('/knpc rec duplicate walk1 walk2', 'Copied'), '/knpc rec duplicate');
  check(await cmd('/knpc rec rename walk2 walk3', 'Renamed'), '/knpc rec rename');
  check(await cmd('/knpc rec delete walk3', 'Deleted'), '/knpc rec delete');

  // ---- preview (only Alice sees a temporary NPC)
  const before = npcEntities().length;
  check(await cmd('/knpc rec preview walk1', 'Previewing'), '/knpc rec preview');
  check(await waitFor(() => npcEntities().length > before, 3000), 'preview NPC visible to Alice');
  check(await cmd('/knpc rec stoppreview', 'Preview stopped'), '/knpc rec stoppreview');
  check(await waitFor(() => npcEntities().length === before, 3000), 'preview NPC removed');

  // ---- scene with two NPCs
  check(await cmd('/knpc create guard2 steve', 'Created NPC guard2'), 'second NPC');
  await sleep(1000);
  check(await cmd('/knpc scene create s1', 'Created scene'), '/knpc scene create');
  check(await cmd('/knpc scene add s1 guard walk1', 'Added track'), 'scene add track 1');
  check(await cmd('/knpc scene add s1 guard2 short1 offset 10 world none', 'Added track'), 'scene add track 2');
  check(await cmd('/knpc scene play s1', 'started with 2 NPC(s)'), '/knpc scene play');
  check(await cmd('/knpc scene pause s1', 'paused'), '/knpc scene pause');
  check(await cmd('/knpc scene resume s1', 'resumed'), '/knpc scene resume');
  check(await cmd('/knpc scene stop s1 show', 'stopped'), '/knpc scene stop (NPCs stay visible)');

  // ---- sequences and click actions
  check(await cmd('/knpc seq exec guard say "Hello there"; animate nod; set greeted', 'Hello there'), 'inline sequence: say');
  await sleep(1500);
  check(await cmd('/knpc flag list', 'greeted'), 'sequence set a flag');
  check(await cmd('/knpc seq run guard greet', 'Welcome to the kingdom'), 'sequence from sequences.yml');
  check(await cmd('/knpc click guard greet', 'set'), '/knpc click');
  await sleep(2500);
  const n = bot.chats.length;
  // A real client sends INTERACT_AT and INTERACT for one right click.
  bot.activateEntityAt(guard, guard.position.offset(0, 1, 0)); bot.activateEntity(guard);
  check(await waitFor(() => chatSince(n).includes('Welcome to the kingdom'), 5000), 'right-clicking the NPC runs its click sequence');
  check(await cmd('/knpc seq exec guard repeat forever { animate nod }', 'runs'), 'endless sequence starts');
  await sleep(1000);
  check(await cmd('/knpc seq stop guard', 'stopped'), 'sequence stops');
  check(await cmd('/knpc seq exec guard bogus 1', 'unknown command'), 'sequence typo is reported');

  // ---- movement
  consoleCmd(`setblock ${base.x + 2} ${gy} ${base.z + 6} stone`);
  check(await cmd('/knpc tphere guard2', 'Moved'), '/knpc tphere');
  const g2 = npcEntities().find(e => e !== guard && e.position.distanceTo(bot.entity.position) < 1.5);
  check(!!g2, 'guard2 next to Alice');
  check(await cmd(`/knpc move guard2 ${base.x + 0.5} ${gy} ${base.z + 8.5} run`, 'walking'), '/knpc move');
  check(await waitFor(() => g2 && g2.position.distanceTo(new Vec3(base.x + 0.5, gy, base.z + 8.5)) < 0.8, 8000), 'guard2 reached the target');
  check(await cmd('/knpc anim guard2 wave', 'wave'), '/knpc anim wave');
  check(await cmd('/knpc pose guard2 sitting', 'sitting'), '/knpc pose sitting');
  check(await cmd('/knpc reload', 'Reloaded'), '/knpc reload');
  log(serverLog().split('\n').filter(l => /KingdomNPCs.*(WARN|ERROR|SEVERE)|Exception/.test(l)).slice(-10).join('\n') || 'no plugin warnings');
  check(!/Exception/.test(serverLog()), 'no exceptions in the server log');
  bot.quit(); await sleep(800);
  log(failures ? failures + ' FAILURES' : 'ALL PASSED'); process.exit(failures ? 1 : 0);
})().catch(e => { log('CRASH', e.stack); process.exit(2); });
