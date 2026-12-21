// End-to-end test for scenes: effects (TNT, explosion, fire), rollback, switching, hiding NPCs,
// crowds and, when WorldGuard is installed, protected areas.
// Usage: node scene_e2e.js <serverDir> <port> <version>
const mineflayer = require('mineflayer');
const { Vec3 } = require('vec3');
const fs = require('fs');
const [,, dir, port, version] = process.argv;
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const consoleCmd = c => { log('CONSOLE>', c); fs.appendFileSync(dir + '/cmd.txt', c + '\n'); };
const serverLog = () => fs.readFileSync(dir + '/out.log', 'utf8');
const hasWorldGuard = fs.readdirSync(dir + '/plugins').some(f => /^worldguard.*\.jar$/i.test(f));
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
bot.chats = [];
for (const ev of ['system_chat', 'player_chat', 'profileless_chat']) {
  bot._client.on(ev, p => bot.chats.push(ev === 'player_chat' ? p.plainMessage : textOf(p.content || p.formattedMessage || p.message)));
}
bot.on('kicked', r => log('kicked', JSON.stringify(r)));
bot.on('error', e => log('error', e.message));

const chatSince = n => bot.chats.slice(n).join(' | ');
// Waits until every expected text was in the chat (the parts of one message can arrive in any order).
async function cmd(c, expect, ms = 8000) {
  const n = bot.chats.length;
  bot.chat(c);
  const all = expect == null ? [] : Array.isArray(expect) ? expect : [expect];
  if (all.length) {
    const ok = await waitFor(() => all.every(e => bot.chats.slice(n).some(t => t.includes(e))), ms);
    if (!ok) log('   chat after', c, '=>', chatSince(n));
    return ok;
  }
  await sleep(700);
  return chatSince(n);
}
const npcEntities = () => Object.values(bot.entities).filter(e => e.type === 'player' && e !== bot.entity);
const items = () => Object.values(bot.entities).filter(e => e.name === 'item' || e.displayName === 'Item');
const blockName = p => bot.blockAt(p)?.name;

(async () => {
  await new Promise(r => bot.once('spawn', r));
  await sleep(1500);
  consoleCmd('op Alice'); consoleCmd('gamemode creative Alice'); consoleCmd('time set day'); consoleCmd('gamerule doDaylightCycle false');
  consoleCmd('gamerule doFireTick false');
  consoleCmd('kill @e[type=item]');
  await sleep(1500);
  // Leftovers from an earlier run of this suite.
  for (const c of ['scene crowd remove mob mobc', 'scene delete mob', 'scene delete boom', 'scene delete boom2', 'scene delete wgs',
    'remove actor', 'rec delete sc_walk', 'rec delete wg_walk']) await cmd('/knpc ' + c);
  consoleCmd('tp Alice 0 -60 0');
  if (hasWorldGuard) for (const f of ['build', 'tnt', 'other-explosion']) consoleCmd('rg flag __global__ -w world ' + f);
  await sleep(1500);
  const base = bot.entity.position.floored();
  const others = npcEntities().length; // NPCs left by other suites
  const gy = base.y;
  log('base', base.toString(), 'WorldGuard', hasWorldGuard);
  const tp = (x, y, z, yaw = 0) => consoleCmd(`tp Alice ${x + 0.5} ${y} ${z + 0.5} ${yaw} 0`);

  // ---- the NPC part of the scene: walk, place stone at A, break the plank at B
  const A = new Vec3(base.x + 1, gy, base.z + 6);
  const B = new Vec3(base.x + 1, gy, base.z + 3);
  const stage = () => { consoleCmd(`setblock ${A.x} ${A.y} ${A.z} air`); consoleCmd(`setblock ${B.x} ${B.y} ${B.z} oak_planks`); };
  // Two piles for the TNT (E) and the explosion (F); the ground under them must come back too.
  const E = new Vec3(base.x + 14, gy, base.z);
  const F = new Vec3(base.x + 14, gy, base.z + 12);
  const pile = c => consoleCmd(`fill ${c.x - 1} ${c.y} ${c.z - 1} ${c.x + 1} ${c.y + 1} ${c.z + 1} oak_planks`);
  const ground = c => blockName(c.offset(0, -1, 0));
  const top = c => blockName(c.offset(0, 1, 0));
  const G = new Vec3(base.x - 4, gy, base.z - 4); // fire
  const clearFire = () => consoleCmd(`fill ${G.x} ${G.y} ${G.z} ${G.x} ${G.y + 1} ${G.z} air`);
  stage(); pile(E); pile(F); clearFire();
  consoleCmd('item replace entity Alice hotbar.0 with stone 16');
  await sleep(1500);
  const groundE = ground(E), groundF = ground(F);
  check(blockName(B) === 'oak_planks' && blockName(E) === 'oak_planks' && blockName(F) === 'oak_planks', 'stage prepared (ground ' + groundE + ')');
  bot.setQuickBarSlot(0);
  tp(base.x, gy, base.z);
  await sleep(800);

  check(await cmd('/knpc rec start sc_walk 1 scene test', 'started'), 'record sc_walk');
  await sleep(500);
  bot.setControlState('forward', true); await sleep(900); bot.setControlState('forward', false);
  await sleep(400);
  await bot.lookAt(A.offset(0.5, 0.5, 0.5));
  try { await bot.placeBlock(bot.blockAt(A.offset(0, -1, 0)), new Vec3(0, 1, 0)); } catch (e) { log('place error', e.message); }
  await sleep(400);
  try { await bot.dig(bot.blockAt(B), true); } catch (e) { log('dig error', e.message); }
  await sleep(500);
  check(await cmd('/knpc rec stop', 'Saved recording sc_walk', 10000), 'recording saved');
  stage();
  await sleep(800);

  // ---- scene with an NPC and three effects
  check(await cmd('/knpc create actor steve', 'Created NPC actor'), 'NPC actor created');
  check(await cmd('/knpc scene create boom', 'Created scene'), 'scene create boom');
  check(await cmd('/knpc scene add boom actor sc_walk', 'Added track'), 'scene add track');
  tp(E.x, gy + 2, E.z); await sleep(800);
  check(await cmd('/knpc scene effect add boom tnt fuse 20 power 4', 'Added effect 1'), 'effect: TNT');
  tp(F.x, gy + 2, F.z); await sleep(800);
  check(await cmd('/knpc scene effect add boom explosion at 15 power 4', 'Added effect 2'), 'effect: explosion');
  tp(G.x, gy, G.z); await sleep(800);
  check(await cmd('/knpc scene effect add boom fire at 5', 'Added effect 3'), 'effect: fire');
  check(await cmd('/knpc scene effect list boom', '3 effect(s)'), 'effect list');
  check(await cmd('/knpc scene info boom', 'rollback on'), 'scene info shows rollback on');

  tp(base.x + 6, gy, base.z - 6, -45); await sleep(1500);
  check(await cmd('/knpc scene play boom', ['started with 1 NPC(s)', '3 effect(s)']), 'scene play boom');
  check(await waitFor(() => top(E) === 'air' && top(F) === 'air', 8000), 'TNT and explosion destroyed the piles (' + top(E) + ', ' + top(F) + ')');
  check(await waitFor(() => blockName(A) === 'stone' && blockName(B) === 'air', 8000), 'NPC placed and broke blocks');
  check(blockName(G) === 'fire', 'fire effect lit a fire (' + blockName(G) + ')');
  log('ground after the blast:', ground(E), ground(F));
  await sleep(1500);
  check(items().length === 0, 'explosions dropped no items (' + items().map(i => i.position.floored().toString()).join(' ') + ')');
  check(await cmd('/knpc scene list', 'boom'), 'scene list');

  check(await cmd('/knpc scene stop boom', ['stopped', 'rolled back', 'NPC(s) hidden']), 'scene stop rolls back and hides');
  check(await waitFor(() => top(E) === 'oak_planks' && top(F) === 'oak_planks' && blockName(E) === 'oak_planks', 5000), 'piles restored');
  check(ground(E) === groundE && ground(F) === groundF, 'ground restored (' + ground(E) + ', ' + ground(F) + ')');
  check(blockName(A) === 'air' && blockName(B) === 'oak_planks', 'NPC changes rolled back');
  check(blockName(G) === 'air', 'fire removed');
  check(await waitFor(() => items().length === 0, 3000), 'no items left after the rollback');
  check(await waitFor(() => npcEntities().length === others, 5000), 'NPC hidden after stop (' + npcEntities().length + ')');
  check(await cmd('/knpc list', 'hidden'), '/knpc list marks the NPC hidden');
  check(await cmd('/knpc show scene:boom', 'Showed 1 NPC(s)'), '/knpc show scene:boom');
  check(await waitFor(() => npcEntities().length === others + 1, 5000), 'NPC visible again');
  check(await cmd('/knpc hide actor', 'Hid 1 NPC(s)'), '/knpc hide actor');
  check(await waitFor(() => npcEntities().length === others, 5000), 'NPC hidden by /knpc hide');

  // ---- switching scenes: the first is rolled back, the second plays
  check(await cmd('/knpc scene copy boom boom2', 'Copied to scene boom2'), 'scene copy');
  check(await cmd('/knpc scene play boom', 'started'), 'play boom again');
  check(await waitFor(() => npcEntities().length === others + 1, 5000), 'playing unhides the NPC');
  check(await waitFor(() => top(E) === 'air', 6000), 'boom destroyed pile E');
  check(await cmd('/knpc scene switch boom2', ['Scene boom stopped', 'rolled back', 'Switched to scene boom2']), 'scene switch boom2');
  check(await waitFor(() => top(E) === 'air' && top(F) === 'air', 8000), 'boom2 blew up the restored piles');
  await sleep(1500);
  check(await cmd('/knpc scene stop boom2 keep show', ['stopped', 'world changes kept']), 'stop boom2 keep show');
  await sleep(800);
  check(top(E) === 'air' && npcEntities().length === others + 1, 'changes kept and NPC still visible');
  pile(E); pile(F); stage(); clearFire();
  consoleCmd(`fill ${E.x - 3} ${gy - 3} ${E.z - 3} ${E.x + 3} ${gy - 1} ${E.z + 3} ${groundE} replace air`);
  consoleCmd(`fill ${F.x - 3} ${gy - 3} ${F.z - 3} ${F.x + 3} ${gy - 1} ${F.z + 3} ${groundF} replace air`);
  check(await cmd('/knpc scene rollback boom2 off', 'off'), 'scene rollback off');
  check(await cmd('/knpc scene info boom2', 'rollback off'), 'rollback setting saved');

  // ---- a crowd of 100 NPCs from one recording
  const before = npcEntities().length;
  check(await cmd('/knpc scene create mob', 'Created scene'), 'scene create mob');
  check(await cmd('/knpc scene crowd add mob sc_walk 100 spacing 1.5 name mobc', 'Added crowd mobc to mob: 100 NPC(s)', 20000), 'crowd of 100');
  check(await cmd('/knpc scene crowd list mob', 'mobc: 100 NPC(s)'), 'crowd list');
  check(await cmd('/knpc scene play mob', 'started with 100 NPC(s)'), 'crowd scene plays');
  check(await waitFor(() => npcEntities().length >= before + 100, 10000), 'all 100 crowd NPCs visible (' + npcEntities().length + ')');
  await sleep(2500);
  check(blockName(A) === 'air' && blockName(B) === 'oak_planks', 'crowd (world none) did not change the world');
  check(await cmd('/knpc scene stop mob', '100 NPC(s) hidden'), 'crowd hidden on stop');
  check(await waitFor(() => npcEntities().length === before, 8000), 'crowd NPCs gone (' + npcEntities().length + ')');
  check(await cmd('/knpc show scene:mob', 'Showed 100 NPC(s)'), 'show the crowd');
  check(await waitFor(() => npcEntities().length >= before + 100, 8000), 'crowd visible again');
  check(await cmd('/knpc scene crowd remove mob mobc', '100 NPC(s) deleted'), 'crowd remove deletes its NPCs');
  check(await waitFor(() => npcEntities().length === before, 8000), 'crowd NPCs removed');

  // ---- WorldGuard: recording in a protected area and scene explosions despite tnt deny
  if (hasWorldGuard) {
    for (const f of ['build deny', 'tnt deny', 'other-explosion deny']) consoleCmd('rg flag __global__ -w world ' + f);
    await sleep(1500);
    stage();
    tp(base.x, gy, base.z); await sleep(1000);
    check(await cmd('/knpc rec start wg_walk 1 protected', 'started'), 'record in a protected area');
    consoleCmd('deop Alice'); await sleep(800);
    const n = bot.chats.length;
    await bot.lookAt(B.offset(0.5, 0.5, 0.5));
    try { await bot.dig(bot.blockAt(B), true); } catch (e) { log('dig error', e.message); }
    await sleep(1200);
    check(blockName(B) === 'oak_planks', 'WorldGuard kept the plank');
    check(chatSince(n).includes('This area is protected'), 'player told the block is still recorded');
    consoleCmd('op Alice'); await sleep(800);
    check(await cmd('/knpc rec stop', 'Saved recording wg_walk', 10000), 'protected recording saved');
    await cmd('/knpc rec info wg_walk'); await sleep(800);
    check(/BlockBreak 1/.test(chatSince(bot.chats.length - 10)), 'blocked break was recorded');

    check(await cmd('/knpc scene create wgs', 'Created scene'), 'scene create wgs');
    check(await cmd('/knpc scene add wgs actor wg_walk', 'Added track'), 'wgs track');
    tp(E.x, gy + 2, E.z); await sleep(800);
    check(await cmd('/knpc scene effect add wgs tnt fuse 10', 'Added effect'), 'wgs TNT');
    tp(base.x + 6, gy, base.z - 6, -45); await sleep(1200);
    check(await cmd('/knpc scene play wgs', 'started'), 'protected scene plays');
    check(await waitFor(() => blockName(B) === 'air', 8000), 'NPC broke the plank in the protected area');
    check(await waitFor(() => top(E) === 'air', 8000), 'scene TNT works with tnt deny');
    await sleep(1500);
    check(await cmd('/knpc scene stop wgs', 'rolled back'), 'protected scene stops');
    check(await waitFor(() => top(E) === 'oak_planks' && blockName(B) === 'oak_planks', 5000), 'protected area restored');
    check(ground(E) === groundE, 'protected ground restored');
    for (const f of ['build', 'tnt', 'other-explosion']) consoleCmd('rg flag __global__ -w world ' + f);
    await sleep(1000);
  } else {
    log('WorldGuard not installed: skipping the protected-area part');
  }

  check(await cmd('/knpc scene delete boom2', 'Deleted scene'), 'scene delete');
  log(serverLog().split('\n').filter(l => /KingdomNPCs.*(WARN|ERROR|SEVERE)|Exception/.test(l)).slice(-10).join('\n') || 'no plugin warnings');
  check(!/Exception/.test(serverLog()), 'no exceptions in the server log');
  bot.quit(); await sleep(800);
  log(failures ? failures + ' FAILURES' : 'ALL PASSED'); process.exit(failures ? 1 : 0);
})().catch(e => { log('CRASH', e.stack); process.exit(2); });
